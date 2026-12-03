package dev.visualpakku.core.studio

import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry

/**
 * A mod a Studio tool works with: recognised by its platform slugs or by the mod ids its jar declares.
 * [loaders] limits it to some loaders (empty: any).
 */
data class ModRequirement(
    val name: String,
    val modIds: Set<String>,
    val modrinth: String? = null,
    val curseforge: String? = null,
    val loaders: Set<String> = emptySet(),
)

/** Whether a tool can be used in a pack. */
sealed interface Availability {
    /** One of its mods is in the pack. */
    data class Ready(val matched: List<ProjectEntry>) : Availability
    /** None is: any of [options] would do (the first is the suggestion). */
    data class Missing(val options: List<ModRequirement>) : Availability
    /** Not for this pack at all (e.g. a Fabric-only mod on NeoForge). */
    data class NotApplicable(val reason: String) : Availability
}

object StudioCatalog {
    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** The pack entries that are [req] (by slug, or by a mod id their jar declares). */
    fun matches(req: ModRequirement, projects: List<ProjectEntry>, jarModIds: Map<String, Set<String>>): List<ProjectEntry> {
        val slugs = setOfNotNull(req.modrinth, req.curseforge).map(::norm).toSet()
        val ids = req.modIds.map(::norm).toSet()
        return projects.filter { p ->
            p.slugs.values.any { norm(it) in slugs } ||
                p.localFile?.modIds.orEmpty().any { norm(it) in ids } ||
                jarModIds[p.id].orEmpty().any { norm(it) in ids }
        }
    }

    /** Any of [options] present → Ready; else Missing with those that fit the pack's loader. */
    fun availability(options: List<ModRequirement>, pack: PackSummary, projects: List<ProjectEntry>, jarModIds: Map<String, Set<String>>): Availability {
        if (options.isEmpty()) return Availability.Ready(emptyList())
        val loader = pack.loaders.firstOrNull()?.name?.lowercase()
        options.firstNotNullOfOrNull { r -> matches(r, projects, jarModIds).takeIf { it.isNotEmpty() } }?.let { return Availability.Ready(it) }
        val fitting = options.filter { it.loaders.isEmpty() || loader == null || loader in it.loaders }
        return if (fitting.isEmpty()) Availability.NotApplicable(dev.visualpakku.core.i18n.tr(
            "None of its mods exists for ${pack.loaders.firstOrNull()?.displayName ?: "this loader"}.",
            "Keiner seiner Mods gibt es für ${pack.loaders.firstOrNull()?.displayName ?: "diesen Loader"}."))
        else Availability.Missing(fitting)
    }

    /** Where to find a requirement to add it: Modrinth first. */
    fun platformSlug(req: ModRequirement): Pair<Platform, String>? =
        req.modrinth?.let { Platform.MODRINTH to it } ?: req.curseforge?.let { Platform.CURSEFORGE to it }
}
