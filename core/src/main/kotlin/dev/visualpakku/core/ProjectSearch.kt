package dev.visualpakku.core

import dev.visualpakku.core.model.AdditionPlan
import dev.visualpakku.core.model.Category
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.SearchPage
import dev.visualpakku.core.model.SearchQuery

/** Searches the platforms. Pakku has no search API, so this talks to Modrinth/CurseForge directly. */
interface ProjectSearch {
    suspend fun search(query: SearchQuery, platforms: Set<Platform>): Outcome<SearchPage>
    suspend fun categories(kind: ProjectKind): Outcome<List<Category>>
}

/** Adds projects through Pakku, with a dependency preview first. */
interface ProjectInstaller {
    suspend fun planAddition(pack: PackId, hit: SearchHit, kind: ProjectKind): Outcome<AdditionPlan>
    suspend fun applyAddition(pack: PackId, token: String): Outcome<Int>
    fun discard(token: String)
}

/** Display metadata (icons, human version numbers) not stored in the lockfile. */
interface MetadataService {
    suspend fun metadata(entries: List<ProjectEntry>): Map<String, ProjectMeta>
    /** Icon URLs for Modrinth project ids. */
    suspend fun projectIcons(modrinthIds: List<String>): Map<String, String?>

    /** Raw image bytes, cached on disk. */
    suspend fun icon(url: String): ByteArray?

    /** Version number, changelog and date for Modrinth version ids (changelogs are not cached on disk). */
    suspend fun versions(ids: List<String>): Map<String, dev.visualpakku.core.model.VersionInfo>

    /** Required/optional/incompatible/embedded dependencies of each entry, resolved against the pack. */
    suspend fun dependencies(entries: List<ProjectEntry>): DependencyGraph
}
