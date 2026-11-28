package dev.visualpakku.core.curseforge

import java.net.URI

/**
 * CurseForge downloads without an API key. Since July 2026 `edge.forgecdn.net` answers 404 without
 * a key; the same files are served from `mediafilez.forgecdn.net` (where edge redirects to).
 * Only used for files whose authors allow third-party downloads; blocked files go through the
 * browser (see [ManualDownloads]).
 */
object CurseForgeCdn {
    private const val EDGE = "edge.forgecdn.net"
    private const val MIRROR = "mediafilez.forgecdn.net"

    /** Rewrites an `edge.forgecdn.net` URL to the CDN host that still works without a key; other URLs stay. */
    fun mirror(url: String): String = runCatching {
        val uri = URI(url)
        if (uri.host != EDGE) url else URI(uri.scheme, MIRROR, uri.rawPath.let(::decodePath), uri.rawQuery, null).toASCIIString()
    }.getOrDefault(url)

    private fun decodePath(p: String) = java.net.URLDecoder.decode(p.replace("+", "%2B"), Charsets.UTF_8)

    /** CDN URL from a file id and name: `files/{id / 1000}/{id % 1000}/{name}`. */
    fun fileUrl(fileId: Long, fileName: String): String =
        URI("https", MIRROR, "/files/${fileId / 1000}/${fileId % 1000}/$fileName", null).toASCIIString()

    /** Section of curseforge.com/minecraft/... for a Pakku project type serial name. */
    private fun section(projectType: String?) = when (projectType) {
        "resource_packs" -> "texture-packs"
        "shader_packs" -> "shaders"
        "data_packs" -> "data-packs"
        "worlds" -> "worlds"
        else -> "mc-mods"
    }

    /** The page where the user can download a specific file in the browser. */
    fun downloadPage(slug: String, fileId: String, projectType: String? = null): String =
        "https://www.curseforge.com/minecraft/${section(projectType)}/$slug/download/$fileId"
}
