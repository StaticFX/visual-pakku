package dev.modmanager.core

import dev.modmanager.core.model.AdditionPlan
import dev.modmanager.core.model.Category
import dev.modmanager.core.model.PackId
import dev.modmanager.core.model.Platform
import dev.modmanager.core.model.ProjectEntry
import dev.modmanager.core.model.ProjectKind
import dev.modmanager.core.model.ProjectMeta
import dev.modmanager.core.model.SearchHit
import dev.modmanager.core.model.SearchPage
import dev.modmanager.core.model.SearchQuery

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
    /** Raw image bytes, cached on disk. */
    suspend fun icon(url: String): ByteArray?
}
