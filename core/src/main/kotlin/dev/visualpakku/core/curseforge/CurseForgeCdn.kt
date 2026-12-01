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
        if (uri.host != EDGE) url
        // Keep the path encoded as it is: the mirror answers 403 for a literal "+" (it means a space
        // there), so "%2b" must stay encoded and a raw "+" becomes "%2B".
        else "https://$MIRROR" + uri.rawPath.replace("+", "%2B") + (uri.rawQuery?.let { "?$it" } ?: "")
    }.getOrDefault(url)

    /** CDN URL from a file id and name: `files/{id / 1000}/{id % 1000}/{name}`. */
    fun fileUrl(fileId: Long, fileName: String): String =
        URI("https", MIRROR, "/files/${fileId / 1000}/${fileId % 1000}/$fileName", null).toASCIIString().replace("+", "%2B")

    /** Section of curseforge.com/minecraft/... for a Pakku project type serial name. */
    private fun section(projectType: String?) = when (projectType) {
        "resource_packs" -> "texture-packs"
        "shader_packs" -> "shaders"
        "data_packs" -> "data-packs"
        "worlds" -> "worlds"
        else -> "mc-mods"
    }

    /**
     * The browser download of one file, like Prism Launcher opens for blocked mods: curseforge.com
     * answers with a redirect to the file, so the download starts right away.
     */
    fun directDownload(projectId: String, fileId: String): String =
        "https://www.curseforge.com/api/v1/mods/$projectId/files/$fileId/download"

    /** The page where the user can download a specific file in the browser. */
    fun downloadPage(slug: String, fileId: String, projectType: String? = null): String =
        "https://www.curseforge.com/minecraft/${section(projectType)}/$slug/download/$fileId"
}
