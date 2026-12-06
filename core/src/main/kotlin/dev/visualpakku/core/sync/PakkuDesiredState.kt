package dev.visualpakku.core.sync

import dev.visualpakku.core.local.SafePaths
import java.nio.file.LinkOption
import com.github.michaelbull.result.get
import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.pakku.PakkuMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.overrides.OverrideType
import teksturepako.pakku.api.platforms.Multiplatform
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.walk

/**
 * What a *client* instance should contain for a pack, following Pakku's own export semantics:
 * projects with side CLIENT/BOTH (SERVER only if `export_server_side_projects_to_client`),
 * manual overrides from `.pakku/overrides` + `.pakku/client-overrides`, and the config overrides
 * listed in pakku.json (`overrides` + `client_overrides`).
 */
internal object PakkuDesiredState {

    suspend fun clientFiles(
        packDir: Path,
        manual: dev.visualpakku.core.curseforge.ManualDownloads? = null,
        /** Also server-only projects (for looking at every jar of the pack, not for a client instance). */
        includeServer: Boolean = false,
    ): Outcome<List<DesiredFile>> = withContext(Dispatchers.IO) {
        val lockPath = packDir.resolve(LockFile.FILE_NAME)
        val lock = LockFile.readToResultFrom(lockPath, inheritConfig = true).getOrElse {
            return@withContext Outcome.Failure(CoreError.InvalidPack(packDir, it.rawMessage))
        }
        val configPath = packDir.resolve(ConfigFile.FILE_NAME)
        val config = if (configPath.exists()) ConfigFile.readToResultFrom(configPath).get() else null
        val platforms = lock.getPlatforms().get() ?: Multiplatform.platforms

        val allowed = buildSet {
            add(OverrideType.OVERRIDE); add(OverrideType.CLIENT_OVERRIDE)
            if (includeServer || config?.getExportServerSideProjectsToClient() == true) add(OverrideType.SERVER_OVERRIDE)
        }

        val files = mutableListOf<DesiredFile>()

        // -- platform projects --
        for (project in lock.getAllProjects()) {
            if (project.export == false) continue
            if (OverrideType.fromProject(project) !in allowed) continue
            // A project CurseForge won't let us download may still be on another platform: prefer that file.
            val file = (if (!project.redistributable) project.getLatestFile(platforms.filter { it.serialName != "curseforge" }) else null)
                ?: project.getLatestFile(platforms)
                // a mod from a GitHub release: GitHub isn't one of the pack's platforms, but its file is the one to use
                ?: project.getLatestFile(listOf(teksturepako.pakku.api.platforms.GitHub)) ?: continue
            val rel = file.getRelativePathString(project, config) ?: continue
            val name = PakkuMapper.preferredName(project)
            val category = if (rel.startsWith("mods/")) SyncCategory.MOD else SyncCategory.RESOURCE
            val sha1 = file.hashes?.get("sha1")
            val isCurseForge = file.type == "curseforge"
            val source = when {
                // The author only allows downloads on curseforge.com: take the copy the user downloaded, if any.
                isCurseForge && !project.redistributable -> {
                    val blocked = dev.visualpakku.core.curseforge.BlockedFile(
                        name, file.fileName,
                        // the direct download (starts right away in the browser), else the file's page
                        project.id["curseforge"]?.let { dev.visualpakku.core.curseforge.CurseForgeCdn.directDownload(it, file.id) }
                            ?: dev.visualpakku.core.curseforge.CurseForgeCdn.downloadPage(project.slug["curseforge"].orEmpty(), file.id, project.type.serialName),
                        sha1, file.size.toLong(),
                    )
                    manual?.cached(blocked)?.let { FileSource.Local(it) } ?: FileSource.Manual(name, blocked)
                }
                file.url == null -> FileSource.Manual(name)
                else -> FileSource.Remote(dev.visualpakku.core.curseforge.CurseForgeCdn.mirror(file.url!!), sha1, file.hashes?.get("sha512"), file.size.toLong())
            }
            val origin = when {
                isCurseForge && !project.redistributable -> Origin.BROWSER_DOWNLOAD
                isCurseForge -> Origin.CURSEFORGE
                file.type == "modrinth" -> Origin.MODRINTH
                file.type == "github" -> Origin.GITHUB
                else -> Origin.LOCAL_FILE
            }
            files += DesiredFile(
                relPath = rel, group = project.pakkuId ?: name, label = name, category = category,
                sha1 = sha1, source = source, origin = origin,
            )
        }

        // -- manual overrides (local files) --
        for (folder in listOf(OverrideType.OVERRIDE, OverrideType.CLIENT_OVERRIDE).map { it.folderName }) {
            val base = packDir.resolve(".pakku").resolve(folder)
            for (f in walkFiles(base)) {
                val rel = base.relativize(f).invariantSeparatorsPathString
                files += DesiredFile(rel, "local:$rel", f.name, categoryOf(rel), Hashing.sha1(f), FileSource.Local(f), Origin.LOCAL_FILE)
            }
        }

        // -- config overrides from pakku.json --
        val overridePaths = config?.let { it.getAllOverridesFrom(packDir) + it.getAllClientOverridesFrom(packDir) }
            .orEmpty().mapNotNull { it.get() }
        for (p in overridePaths) {
            // pakku.json comes with the pack: only folders inside it, without links on the way
            val src = SafePaths.inside(packDir, p) ?: continue
            val sources = if (src.isDirectory(LinkOption.NOFOLLOW_LINKS)) walkFiles(src) else listOfNotNull(src.takeIf { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) && !isJunk(it.name) })
            for (f in sources) {
                val rel = packDir.relativize(f).invariantSeparatorsPathString
                files += DesiredFile(rel, "config:$rel", rel, SyncCategory.CONFIG, Hashing.sha1(f), FileSource.Local(f), Origin.PACK_CONFIG)
            }
        }

        // Later entries win on duplicate paths (local overrides beat platform files, like in Pakku exports).
        // Every path is written into an instance: plain relative ones only (no `..`, no absolute or
        // drive paths, whatever case the drive letter has), never into a git folder.
        Outcome.Ok(files.filter { SafePaths.isPlainRelative(it.relPath) && !SafePaths.touchesGit(it.relPath) }
            .associateBy { it.relPath }.values.toList())
    }

    private fun categoryOf(rel: String) = when (rel.substringBefore('/')) {
        "mods" -> SyncCategory.MOD
        "resourcepacks", "shaderpacks", "datapacks" -> SyncCategory.RESOURCE
        else -> SyncCategory.CONFIG
    }

    private fun walkFiles(dir: Path): List<Path> =
        if (!dir.isDirectory()) emptyList()
        // links are left out: their target isn't part of the pack (it could be any file of the user's)
        else dir.walk().filter { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) && !it.name.startsWith(".") && !isJunk(it.name) }.toList()

    /** Files the OS leaves around (Finder, Explorer): never part of a pack. */
    fun isJunk(name: String): Boolean =
        name == ".DS_Store" || name.startsWith("._") || name.equals("Thumbs.db", ignoreCase = true) || name.equals("desktop.ini", ignoreCase = true)
}
