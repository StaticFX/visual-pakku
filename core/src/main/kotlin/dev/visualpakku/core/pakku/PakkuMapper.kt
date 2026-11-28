package dev.visualpakku.core.pakku

import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.platforms.Multiplatform
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectSide
import teksturepako.pakku.api.projects.ProjectType
import com.github.michaelbull.result.get

/** Translates Pakku's data classes into core domain models. Pure, no I/O. */
internal object PakkuMapper {

    fun platformOf(serialName: String): Platform? = when (serialName.lowercase()) {
        "modrinth" -> Platform.MODRINTH
        "curseforge" -> Platform.CURSEFORGE
        "github" -> Platform.GITHUB
        else -> null
    }

    fun targetsOf(target: String?): Set<Platform> = when (target?.lowercase()) {
        "modrinth" -> setOf(Platform.MODRINTH)
        "curseforge" -> setOf(Platform.CURSEFORGE)
        "multiplatform" -> setOf(Platform.MODRINTH, Platform.CURSEFORGE)
        else -> emptySet()
    }

    fun sideOf(side: ProjectSide?): Side? = when (side) {
        ProjectSide.CLIENT -> Side.CLIENT
        ProjectSide.SERVER -> Side.SERVER
        ProjectSide.BOTH -> Side.BOTH
        null -> null
    }

    fun kindOf(type: ProjectType): ProjectKind = when (type) {
        ProjectType.MOD -> ProjectKind.MOD
        ProjectType.RESOURCE_PACK -> ProjectKind.RESOURCE_PACK
        ProjectType.DATA_PACK -> ProjectKind.DATA_PACK
        ProjectType.WORLD -> ProjectKind.WORLD
        ProjectType.SHADER -> ProjectKind.SHADER
    }

    fun summary(id: PackId, lockFile: LockFile, configFile: ConfigFile?): PackSummary {
        val target = lockFile.getProjectProvider().get()?.serialName
        return PackSummary(
            id = id,
            name = configFile?.getName()?.takeIf { it.isNotBlank() } ?: id.path.fileName?.toString() ?: id.value,
            version = configFile?.getVersion().orEmpty(),
            mcVersions = lockFile.getMcVersions().toList(),
            loaders = lockFile.getLoadersWithVersions().map { (name, version) -> Loader(name, version) },
            targets = targetsOf(target),
            target = PackTarget.entries.firstOrNull { it.serialName == target?.lowercase() },
            author = configFile?.getAuthor().orEmpty(),
            projectCount = lockFile.getAllProjects().size,
        )
    }

    /** [lockFile] must already have config inheritance applied (side/export overrides from pakku.json). */
    fun details(id: PackId, lockFile: LockFile, configFile: ConfigFile?): PackDetails {
        val platforms = lockFile.getPlatforms().get() ?: Multiplatform.platforms
        val projects = lockFile.getAllProjects()

        // pakku_links on a project = pakku ids of its dependencies
        val dependents: Map<String, Set<String>> = buildMap<String, MutableSet<String>> {
            for (project in projects) {
                val pid = project.pakkuId ?: continue
                for (dep in project.pakkuLinks) getOrPut(dep) { mutableSetOf() }.add(pid)
            }
        }

        val entries = projects.map { project -> entry(project, platforms, dependents) }
        return PackDetails(summary(id, lockFile, configFile), entries + LocalFiles.scan(id.path))
    }

    private fun entry(
        project: Project,
        platforms: List<teksturepako.pakku.api.platforms.Platform>,
        dependents: Map<String, Set<String>>,
    ): ProjectEntry {
        val slugs = project.slug.mapNotNull { (k, v) -> platformOf(k)?.let { it to v } }.toMap()
        val file = project.getLatestFile(platforms) ?: project.files.maxByOrNull { it.datePublished }
        val pakkuId = project.pakkuId ?: project.slug.values.first()

        return ProjectEntry(
            id = pakkuId,
            name = preferredName(project),
            slugs = slugs,
            kind = kindOf(project.type),
            side = sideOf(project.side),
            platforms = slugs.keys,
            fileName = file?.fileName?.takeIf { it.isNotBlank() },
            releaseType = file?.releaseType?.takeIf { it.isNotBlank() },
            blockedOnCurseForge = Platform.CURSEFORGE in slugs && !project.redistributable,
            dependencyIds = project.pakkuLinks.toSet(),
            dependentIds = dependents[pakkuId].orEmpty(),
            platformIds = project.id.mapNotNull { (k, v) -> platformOf(k)?.let { it to v } }.toMap(),
            fileIds = project.files.groupBy { it.type }
                .mapNotNull { (type, files) ->
                    val latest = files.maxByOrNull { it.datePublished } ?: return@mapNotNull null
                    platformOf(type)?.let { it to latest.id }
                }.toMap(),
            pinned = project.updateStrategy == teksturepako.pakku.api.projects.UpdateStrategy.NONE,
            fileLoaders = file?.loaders?.map { it.lowercase() }.orEmpty(),
            fileMcVersions = file?.mcVersions.orEmpty(),
            fileSha1 = file?.hashes?.get("sha1"),
        )
    }

    fun preferredName(project: Project): String =
        project.name["modrinth"] ?: project.name["curseforge"] ?: project.name.values.firstOrNull()
        ?: project.slug.values.first()
}
