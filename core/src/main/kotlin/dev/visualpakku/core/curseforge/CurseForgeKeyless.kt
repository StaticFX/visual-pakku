package dev.visualpakku.core.curseforge

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Instant
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectFile
import teksturepako.pakku.api.projects.ProjectType

/**
 * Update checks for CurseForge projects without an API key, from curseforge.com's public file list
 * (newest first, filtered by loader there, by Minecraft version here; no checksums). Only the files
 * newer than the one in the pack are read: for most projects that is the first page.
 */
object CurseForgeKeyless {
    private val LOADERS = setOf("forge", "neoforge", "fabric", "quilt")

    /**
     * The newest file of [project]'s CurseForge side that fits [mcVersions] and [loaders] and is newer
     * than the one it has, or null (none, or curseforge.com didn't answer).
     */
    suspend fun newerFile(project: Project, mcVersions: List<String>, loaders: List<String>): ProjectFile? {
        val current = project.files.firstOrNull { it.type == TYPE } ?: return null
        val newer = filesSince(project, current, loaderFilter(project, current, loaders)) ?: return null
        val best = newer.filter { fits(it, project.type, mcVersions, loaders, current) }
            // the pack's first Minecraft version first, then the newest
            .sortedWith(compareBy<CurseForgeWeb.FileInfo> { f -> mcVersions.indexOfFirst { it in f.gameVersions }.let { if (it < 0) mcVersions.size else it } }
                .thenByDescending { it.id })
            .firstOrNull() ?: return null
        return toProjectFile(best, project, current)
    }

    /**
     * The CurseForge file that is the same upload as [other] (a newer file of the project on another
     * platform): same file name, or same size. Null if CurseForge doesn't have it (yet).
     */
    suspend fun counterpart(project: Project, other: ProjectFile): ProjectFile? {
        val current = project.files.firstOrNull { it.type == TYPE } ?: return null
        val newer = filesSince(project, current, loaderFilter(project, current, emptyList())) ?: return null
        val same = newer.firstOrNull { it.fileName == other.fileName }
            ?: newer.firstOrNull { other.size > 0 && it.fileLength == other.size.toLong() }
            ?: return null
        return toProjectFile(same, project, current)
    }

    /** The project's files newer than [current], newest first; null when curseforge.com can't be read. */
    private suspend fun filesSince(project: Project, current: ProjectFile, loader: String?): List<CurseForgeWeb.FileInfo>? {
        val projectId = project.id[TYPE]?.toLongOrNull() ?: return null
        val currentId = current.id.toLongOrNull() ?: return null
        val out = mutableListOf<CurseForgeWeb.FileInfo>()
        try {
            for (page in 0 until MAX_PAGES) {
                val files = CurseForgeWeb.files(projectId, page, loader)
                out += files.filter { it.id > currentId }
                // newest first: once a page reaches the current file (or runs out), nothing newer follows
                if (files.size < CurseForgeWeb.PAGE_SIZE || files.any { it.id <= currentId }) break
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            dev.visualpakku.core.CoreLog.caught(e)
            return null
        }
        return out
    }

    /**
     * The one loader to ask curseforge.com for: a mod's, when it's clear (the pack's file's loader,
     * else the pack's only loader). Quilt isn't narrowed: Quilt packs run Fabric mods too.
     */
    private fun loaderFilter(project: Project, current: ProjectFile, loaders: List<String>): String? {
        if (project.type != ProjectType.MOD) return null
        val candidates = current.loaders.map { it.lowercase() }.filter { it in LOADERS }
            .ifEmpty { loaders.map { it.lowercase() }.filter { it in LOADERS } }.distinct()
        return candidates.singleOrNull()?.takeIf { it != "quilt" }
    }

    private fun fits(f: CurseForgeWeb.FileInfo, type: ProjectType, mcVersions: List<String>, loaders: List<String>, current: ProjectFile): Boolean {
        val tags = f.gameVersions.map { it.lowercase() }
        if (mcVersions.isNotEmpty() && mcVersions.none { it.lowercase() in tags }) return false
        if (type != ProjectType.MOD) return true
        val fileLoaders = tags.filter { it in LOADERS }
        if (fileLoaders.isEmpty()) return true
        // the loader the pack's file is for, else any of the pack's (Quilt runs Fabric mods)
        val wanted = current.loaders.map { it.lowercase() }.filter { it in LOADERS }.ifEmpty { loaders.map { it.lowercase() } }
            .flatMap { if (it == "quilt") listOf("quilt", "fabric") else listOf(it) }
        return wanted.isEmpty() || fileLoaders.any { it in wanted }
    }

    private fun toProjectFile(f: CurseForgeWeb.FileInfo, project: Project, current: ProjectFile): ProjectFile {
        val tags = f.gameVersions.map { it.lowercase() }
        return ProjectFile(
            type = TYPE, fileName = f.fileName,
            mcVersions = f.gameVersions.filter { v -> v.firstOrNull()?.isDigit() == true }.toMutableList(),
            loaders = tags.filter { it in LOADERS }.toMutableList(),
            releaseType = f.releaseTypeName,
            // a file its author keeps from other apps has no download address: it stays a download by hand
            url = if (current.url == null || !project.redistributable) null
                else "https://edge.forgecdn.net/files/${f.id / 1000}/${f.id % 1000}/${f.fileName}",
            id = f.id.toString(), parentId = project.id[TYPE].orEmpty(),
            // the public list has no checksums: the download is checked against nothing but its size
            hashes = null,
            size = f.fileLength.toInt(),
            datePublished = f.dateCreated?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.DISTANT_PAST,
        )
    }

    private const val TYPE = "curseforge"
    /** Pages of [CurseForgeWeb.PAGE_SIZE] files read at most per project (mods with many loaders/versions upload a lot). */
    private const val MAX_PAGES = 6
}
