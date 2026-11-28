package dev.visualpakku.core.local

import dev.visualpakku.core.model.LocalFile
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import java.nio.file.Path
import kotlin.io.path.fileSize
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension

/**
 * Files added by hand live in Pakku's manual override folders:
 * `.pakku/overrides` (both sides), `.pakku/client-overrides`, `.pakku/server-overrides`,
 * each with the usual Minecraft sub folders (`mods`, `resourcepacks`, …). Pakku copies them into
 * exports and instances. This object only knows the folder convention, no Pakku types.
 */
object LocalFiles {
    const val ID_PREFIX = "local:"
    private const val PAKKU_DIR = ".pakku"

    fun sideFolder(side: Side): String = when (side) {
        Side.BOTH -> "overrides"
        Side.CLIENT -> "client-overrides"
        Side.SERVER -> "server-overrides"
    }

    private val sideFolders = Side.entries.associateBy(::sideFolder)

    fun kindFolder(kind: ProjectKind): String? = when (kind) {
        ProjectKind.MOD -> "mods"
        ProjectKind.RESOURCE_PACK -> "resourcepacks"
        ProjectKind.SHADER -> "shaderpacks"
        ProjectKind.DATA_PACK -> "datapacks"
        ProjectKind.WORLD, ProjectKind.MODPACK -> null
    }

    private val kindFolders = ProjectKind.entries.mapNotNull { k -> kindFolder(k)?.let { it to k } }.toMap()

    /** Resource packs and shaders only exist on the client. */
    fun effectiveSide(kind: ProjectKind, side: Side): Side =
        if (kind == ProjectKind.RESOURCE_PACK || kind == ProjectKind.SHADER) Side.CLIENT else side

    fun targetPath(packDir: Path, kind: ProjectKind, side: Side, fileName: String): Path? {
        val kindDir = kindFolder(kind) ?: return null
        return packDir.resolve(PAKKU_DIR).resolve(sideFolder(effectiveSide(kind, side))).resolve(kindDir).resolve(fileName)
    }

    fun idOf(packDir: Path, file: Path): String = ID_PREFIX + packDir.relativize(file).invariantSeparatorsPathString

    fun pathOf(packDir: Path, id: String): Path? {
        if (!id.startsWith(ID_PREFIX)) return null
        val resolved = packDir.resolve(id.removePrefix(ID_PREFIX)).normalize()
        return resolved.takeIf { it.startsWith(packDir.resolve(PAKKU_DIR)) }
    }

    fun scan(packDir: Path): List<ProjectEntry> {
        val root = packDir.resolve(PAKKU_DIR)
        if (!root.isDirectory()) return emptyList()
        return sideFolders.flatMap { (folder, side) ->
            kindFolders.flatMap { (kindDir, kind) ->
                val dir = root.resolve(folder).resolve(kindDir)
                if (!dir.isDirectory()) emptyList()
                else dir.listDirectoryEntries().filter { it.isRegularFile() && !it.name.startsWith(".") }.map { file ->
                    ProjectEntry(
                        id = idOf(packDir, file),
                        name = file.nameWithoutExtension,
                        slugs = emptyMap(),
                        kind = kind,
                        side = side,
                        platforms = emptySet(),
                        fileName = file.name,
                        releaseType = null,
                        blockedOnCurseForge = false,
                        dependencyIds = emptySet(),
                        dependentIds = emptySet(),
                        localFile = LocalFile(
                            packDir.relativize(file).invariantSeparatorsPathString, file.fileSize(),
                            if (file.name.endsWith(".jar")) JarModIds.read(file) else emptySet(),
                        ),
                        fileSha1 = runCatching { dev.visualpakku.core.sync.Hashing.sha1(file) }.getOrNull(),
                    )
                }
            }
        }.sortedBy { it.name.lowercase() }
    }
}
