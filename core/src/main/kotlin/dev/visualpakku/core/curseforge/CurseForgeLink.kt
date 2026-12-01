package dev.visualpakku.core.curseforge

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.net.HttpJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectFile
import teksturepako.pakku.api.projects.ProjectSide
import teksturepako.pakku.api.projects.ProjectType
import java.net.URLEncoder
import java.security.MessageDigest
import dev.visualpakku.core.local.ModMetadata
import java.nio.file.Path
import kotlinx.datetime.Instant

/**
 * Makes a CurseForge project entry for a file the user already has, without a CurseForge API key:
 * the project and its files come from cfwidget (a public service that mirrors curseforge.com
 * project pages; only the project's slug is sent), the file's checksum from the file itself.
 */
object CurseForgeLink {
    @Serializable private data class Widget(
        val id: Long, val title: String,
        val urls: Map<String, String> = emptyMap(),
        val files: List<WFile> = emptyList(),
    )
    @Serializable private data class WFile(
        val id: Long, val name: String, val type: String = "release",
        val filesize: Long = 0, val versions: List<String> = emptyList(),
        @SerialName("uploaded_at") val uploadedAt: String? = null,
    )

    /** What the user pasted: the project's slug and, for a file page link, the file id. */
    data class Target(val slug: String, val fileId: Long?)

    /** "https://www.curseforge.com/minecraft/mc-mods/example-mod/files/123" -> (example-mod, 123); a bare slug stays. */
    fun parse(input: String): Target? {
        val t = input.trim().trimEnd('/')
        if (t.isEmpty()) return null
        if (!t.contains("curseforge.com")) return Target(t, null)
        val path = t.substringAfter("://").substringAfter('/').substringBefore('?').split('/').filter { it.isNotEmpty() }
        val i = if (path.firstOrNull() == "minecraft") 2 else 1
        val slug = path.getOrNull(i) ?: return null
        val fileId = path.getOrNull(i + 1)?.takeIf { it == "files" || it == "download" }?.let { path.getOrNull(i + 2)?.toLongOrNull() }
        return Target(slug, fileId)
    }

    /**
     * The CurseForge project [input] names, with the file that is [bytes] ([fileName]): picked by the
     * file id in the link, else by file name, else by size. Fails when none of its files is this one.
     */
    suspend fun projectFor(input: String, kind: ProjectKind, fileName: String, bytes: ByteArray): Outcome<Project> {
        val target = parse(input) ?: return fail(tr("Paste the link to the project on curseforge.com.", "Füge den Link zum Projekt auf curseforge.com ein."))
        val widget = runCatching {
            HttpJson.getJson<Widget>("https://api.cfwidget.com/minecraft/${CurseForgeBrowse.classSlug(kind)}/" + URLEncoder.encode(target.slug, Charsets.UTF_8))
        }.getOrElse { return fail(tr("Couldn't find \"${target.slug}\" on CurseForge (${it.message}).", "„${target.slug}“ wurde auf CurseForge nicht gefunden (${it.message}).")) }
        val file = widget.files.firstOrNull { target.fileId != null && it.id == target.fileId }
            ?: widget.files.firstOrNull { it.name == fileName }
            ?: widget.files.firstOrNull { it.filesize == bytes.size.toLong() && it.name.substringBeforeLast('.') .let { n -> fileName.startsWith(n.take(6)) } }
            ?: return fail(tr("${widget.title} has no file \"$fileName\". Paste the link of the matching file page (…/files/<id>).",
                "${widget.title} hat keine Datei „$fileName“. Füge den Link der passenden Dateiseite ein (…/files/<id>)."))
        val sha1 = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        val loaderNames = setOf("forge", "neoforge", "fabric", "quilt")
        val tags = file.versions.map { it.lowercase() }
        val side = when {
            "client" in tags && "server" !in tags -> ProjectSide.CLIENT
            "server" in tags && "client" !in tags -> ProjectSide.SERVER
            else -> ProjectSide.BOTH
        }
        val projectFile = ProjectFile(
            type = "curseforge", fileName = file.name,
            mcVersions = file.versions.filter { v -> v.firstOrNull()?.isDigit() == true }.toMutableList(),
            loaders = tags.filter { it in loaderNames }.toMutableList(),
            releaseType = file.type, url = "https://edge.forgecdn.net/files/${file.id / 1000}/${file.id % 1000}/${file.name}",
            id = file.id.toString(), parentId = widget.id.toString(),
            hashes = mutableMapOf("sha1" to sha1), size = bytes.size,
            datePublished = file.uploadedAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.DISTANT_PAST,
        )
        return Outcome.Ok(Project(
            type = when (kind) {
                ProjectKind.RESOURCE_PACK -> ProjectType.RESOURCE_PACK
                ProjectKind.SHADER -> ProjectType.SHADER
                ProjectKind.DATA_PACK -> ProjectType.DATA_PACK
                ProjectKind.WORLD -> ProjectType.WORLD
                else -> ProjectType.MOD
            },
            side = side,
            slug = mutableMapOf("curseforge" to target.slug), name = mutableMapOf("curseforge" to widget.title),
            id = mutableMapOf("curseforge" to widget.id.toString()),
            files = mutableSetOf(projectFile),
        ))
    }

    /**
     * The CurseForge slug of a file downloaded in the browser when the browser only recorded the
     * file's CDN address (forgecdn.net/files/9916/244/…) and "https://www.curseforge.com/" as the
     * referrer, so the project page isn't known. Guessed from the jar itself (a curseforge.com link
     * in its metadata, its display name, its mod id, its file name) and confirmed with cfwidget:
     * a guess only counts when that project has exactly this file ([fileId], else [fileName]).
     */
    suspend fun findSlug(file: Path, fileId: Long?, kind: ProjectKind): String? {
        val fileName = file.fileName.toString()
        for (slug in slugCandidates(file).take(6)) {
            val widget = runCatching {
                HttpJson.getJson<Widget>("https://api.cfwidget.com/minecraft/${CurseForgeBrowse.classSlug(kind)}/" + URLEncoder.encode(slug, Charsets.UTF_8))
            }.getOrNull() ?: continue
            if (widget.files.any { (fileId != null && it.id == fileId) || it.name == fileName }) return slug
        }
        return null
    }

    /** Slugs this file's project might have, most likely first. */
    internal fun slugCandidates(file: Path): List<String> {
        val meta = ModMetadata.read(file)
        val stem = file.fileName.toString().substringBeforeLast('.')
            // "exampleMod-1.0.0", "example-mod-1.21.1-neoforge-2.0" -> the part before the first version-ish piece
            .split('-', '_', '+').takeWhile { part -> part.isNotEmpty() && !part.first().isDigit() && part.lowercase() !in setOf("mc", "fabric", "forge", "neoforge", "quilt") }
            .joinToString("-")
        return buildList {
            meta?.urls?.forEach { u -> parse(u)?.takeIf { "curseforge.com" in u }?.slug?.let(::add) }
            // "ExampleMod" is example-mod as often as examplemod
            meta?.name?.let { add(slugify(it)); add(slugify(it.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2"))) }
            meta?.id?.let { add(it.replace('_', '-').lowercase()) }
            if (stem.isNotEmpty()) { add(slugify(stem.replace(Regex("([a-z])([A-Z])"), "$1 $2"))); add(slugify(stem)) }
        }.filter { it.isNotBlank() }.distinct()
    }

    /** "Example: The Mod" -> "example-the-mod", like CurseForge makes slugs. */
    internal fun slugify(name: String): String =
        name.lowercase().replace("&", "and").replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun fail(message: String) = Outcome.Failure(CoreError.Network(message))
}
