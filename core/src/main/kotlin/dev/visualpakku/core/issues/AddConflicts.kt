package dev.visualpakku.core.issues

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.net.HttpJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Something that speaks against adding a project to the pack. */
data class AddConflict(
    val kind: Kind,
    val title: String,
    val detail: String,
    /** Pack entries it's about (to show or remove them). */
    val entryIds: List<String> = emptyList(),
) {
    enum class Kind { INCOMPATIBLE, ALREADY_IN_PACK, NO_VERSION }
    /** Adding would very likely break the pack (versus: worth a look). */
    val blocking: Boolean get() = kind != Kind.ALREADY_IN_PACK
}

/**
 * Conflicts of a search result with the pack, before it's added:
 * - [quick], from what's already known (no network): a mod in the pack declares it incompatible,
 *   or the same mod is already in the pack from another source (e.g. a local jar);
 * - [full], with the version that would be added (Modrinth): what it declares incompatible, and
 *   whether there is a version for the pack's Minecraft version and loader at all.
 */
object AddConflicts {
    private fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }

    fun quick(hit: SearchHit, details: PackDetails, graph: DependencyGraph?): List<AddConflict> {
        val out = mutableListOf<AddConflict>()
        val mrId = hit.key.takeUnless { it.startsWith("cf:") }
        val slugs = hit.slugs.values.map(::norm).toSet()
        val names = details.projects.associate { it.id to it.name }

        // a mod in the pack says it doesn't work with this one
        graph?.edges?.forEach { (entryId, edges) ->
            edges.filter { it.type == DependencyType.INCOMPATIBLE }
                .firstOrNull { e -> (mrId != null && e.platformId == mrId) || e.slug?.let(::norm) in slugs || hit.slugs[e.platform] == e.platformId }
                ?.let {
                    val other = names[entryId] ?: return@let
                    out += AddConflict(AddConflict.Kind.INCOMPATIBLE,
                        tr("$other doesn't work with ${hit.name}", "$other verträgt sich nicht mit ${hit.name}"),
                        tr("$other, already in the pack, declares ${hit.name} as incompatible.", "$other, schon im Pack, erklärt ${hit.name} als inkompatibel."),
                        listOf(entryId))
                }
        }

        // the same mod from another source: a local jar with its mod id, or an entry with its name
        if (hit.slugs.values.none { s -> details.projects.any { p -> p.slugs.values.any { it.equals(s, ignoreCase = true) } } }) {
            details.projects.firstOrNull { p ->
                p.localFile?.modIds.orEmpty().any { norm(it) in slugs } || norm(p.name) == norm(hit.name)
            }?.let { p ->
                out += AddConflict(AddConflict.Kind.ALREADY_IN_PACK,
                    tr("Probably already in the pack as ${p.name}", "Wohl schon im Pack als ${p.name}"),
                    if (p.isLocal) tr("${p.fileName ?: p.name} is a local file of the same mod. Two copies usually crash the game; link the file to its source instead.",
                        "${p.fileName ?: p.name} ist eine lokale Datei desselben Mods. Zwei Kopien führen meist zum Absturz; verknüpfe die Datei lieber mit ihrer Quelle.")
                    else tr("${p.name} looks like the same mod from another source. Two copies usually crash the game.",
                        "${p.name} sieht nach demselben Mod aus einer anderen Quelle aus. Zwei Kopien führen meist zum Absturz."),
                    listOf(p.id))
            }
        }
        return out
    }

    @Serializable private data class Dep(@SerialName("project_id") val projectId: String? = null, @SerialName("dependency_type") val type: String = "required")
    @Serializable private data class Version(val id: String, val dependencies: List<Dep> = emptyList())
    @Serializable private data class Proj(val id: String, val slug: String? = null, val title: String? = null)

    /** [quick] plus what the version that would be added says. Network errors leave out the online part. */
    suspend fun full(hit: SearchHit, kind: ProjectKind, details: PackDetails, graph: DependencyGraph?): List<AddConflict> {
        val out = quick(hit, details, graph).toMutableList()
        val mrId = hit.key.takeUnless { it.startsWith("cf:") } ?: hit.slugs[Platform.MODRINTH] ?: return out
        val mc = details.summary.mcVersions
        // resource packs and shaders don't depend on the mod loader
        val loaders = if (kind == ProjectKind.MOD) details.summary.loaders.map { it.name.lowercase() } else emptyList()
        val versions = runCatching {
            val q = buildList {
                if (loaders.isNotEmpty()) add("loaders=" + param(loaders))
                if (mc.isNotEmpty()) add("game_versions=" + param(mc))
            }.joinToString("&")
            HttpJson.getJson<List<Version>>("https://api.modrinth.com/v2/project/${URLEncoder.encode(mrId, StandardCharsets.UTF_8)}/version" + if (q.isEmpty()) "" else "?$q")
        }.getOrNull() ?: return out

        val latest = versions.firstOrNull()
        if (latest == null) {
            out += AddConflict(AddConflict.Kind.NO_VERSION,
                tr("No version for this pack", "Keine Version für dieses Pack"),
                tr("${hit.name} has no version for Minecraft ${mc.joinToString()}${details.summary.loaders.firstOrNull()?.let { " with ${it.displayName}" } ?: ""}.",
                    "${hit.name} hat keine Version für Minecraft ${mc.joinToString()}${details.summary.loaders.firstOrNull()?.let { " mit ${it.displayName}" } ?: ""}."))
            return out
        }

        // what the new version declares incompatible, if it's in the pack
        val incompatible = latest.dependencies.filter { it.type == "incompatible" }.mapNotNull { it.projectId }.distinct()
        if (incompatible.isEmpty()) return out
        val byMrId = details.projects.mapNotNull { p -> p.platformIds[Platform.MODRINTH]?.let { it to p } }.toMap()
        // entries from CurseForge or local jars only match by slug or mod id: look the projects up once
        val projs = runCatching { HttpJson.getJson<List<Proj>>("https://api.modrinth.com/v2/projects?ids=" + param(incompatible)) }.getOrDefault(emptyList())
        val known = out.flatMap { it.entryIds }.toSet()
        for (pid in incompatible) {
            val proj = projs.firstOrNull { it.id == pid }
            val entry = byMrId[pid] ?: proj?.slug?.let { s ->
                details.projects.firstOrNull { p -> p.slugs.values.any { norm(it) == norm(s) } || p.localFile?.modIds.orEmpty().any { norm(it) == norm(s) } }
            } ?: continue
            if (entry.id in known) continue
            out += AddConflict(AddConflict.Kind.INCOMPATIBLE,
                tr("${hit.name} doesn't work with ${entry.name}", "${hit.name} verträgt sich nicht mit ${entry.name}"),
                tr("${hit.name} declares ${entry.name}, which is in the pack, as incompatible.", "${hit.name} erklärt ${entry.name}, das im Pack ist, als inkompatibel."),
                listOf(entry.id))
        }
        return out
    }

    private fun param(xs: List<String>) = URLEncoder.encode(Json.encodeToString(xs), StandardCharsets.UTF_8)
}
