package dev.visualpakku.core.listing

import dev.visualpakku.core.git.PackGit
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProjectFilterTest {
    private fun p(id: String, platforms: Set<Platform> = setOf(Platform.MODRINTH), side: Side? = Side.BOTH, pinned: Boolean = false) =
        ProjectEntry(id = id, name = id.replaceFirstChar { it.uppercase() }, slugs = platforms.associateWith { id }, kind = ProjectKind.MOD,
            side = side, platforms = platforms, fileName = "$id.jar", releaseType = null, blockedOnCurseForge = false,
            dependencyIds = emptySet(), dependentIds = emptySet(), pinned = pinned)

    private val all = listOf(
        p("alpha"), p("beta", setOf(Platform.CURSEFORGE), Side.CLIENT), p("gamma", pinned = true), p("delta", setOf(Platform.MODRINTH, Platform.CURSEFORGE), Side.SERVER),
    )

    @Test
    fun `filters by source, state and text`() {
        val ctx = ProjectFilter.Context(updates = setOf("alpha"), problems = setOf("delta"))
        fun names(f: ProjectFilter) = f.apply(all, ctx).map { it.id }
        assertEquals(listOf("beta", "delta"), names(ProjectFilter(origins = setOf(Origin.CURSEFORGE))))
        assertEquals(listOf("alpha", "delta"), names(ProjectFilter(states = setOf(ProjectState.UPDATE_AVAILABLE, ProjectState.PROBLEM))))
        assertEquals(listOf("gamma"), names(ProjectFilter(states = setOf(ProjectState.PINNED))))
        assertEquals(listOf("beta"), names(ProjectFilter(states = setOf(ProjectState.CLIENT_ONLY))))
        // groups combine with AND
        assertEquals(listOf("delta"), names(ProjectFilter(origins = setOf(Origin.CURSEFORGE), states = setOf(ProjectState.SERVER_ONLY))))
        assertEquals(listOf("gamma"), names(ProjectFilter(text = "GAM")))
        assertEquals(listOf("beta"), names(ProjectFilter(facet = ProjectFacet.CLIENT)))
        // inverted: everything that doesn't match
        assertEquals(listOf("beta", "gamma"), names(ProjectFilter(notStates = setOf(ProjectState.UPDATE_AVAILABLE, ProjectState.PROBLEM))))
        assertEquals(listOf("alpha", "gamma"), names(ProjectFilter(notOrigins = setOf(Origin.CURSEFORGE))))
        // a click cycles: only these, all but these, off
        val f = ProjectFilter().cycle(ProjectState.PINNED)
        assertEquals(setOf(ProjectState.PINNED), f.states)
        assertEquals(setOf(ProjectState.PINNED), f.cycle(ProjectState.PINNED).notStates)
        assertEquals(ProjectFilter(), f.cycle(ProjectState.PINNED).cycle(ProjectState.PINNED))
        assertEquals(listOf("delta"), names(ProjectFilter(facet = ProjectFacet.SERVER, origins = setOf(Origin.MODRINTH))))
    }

    @Test
    fun `sorts by date added, unknown dates count as newest`() {
        val ctx = ProjectFilter.Context(added = mapOf("alpha" to 300L, "beta" to 100L, "gamma" to 200L))
        assertEquals(listOf("delta", "alpha", "gamma", "beta"), ProjectFilter(sort = ProjectSort.ADDED_NEWEST).apply(all, ctx).map { it.id })
        assertEquals(listOf("beta", "gamma", "alpha", "delta"), ProjectFilter(sort = ProjectSort.ADDED_OLDEST).apply(all, ctx).map { it.id })
    }

    @Test
    fun `remote urls become browser links`() {
        assertEquals("https://github.com/me/pack", PackGit.webUrl("https://github.com/me/pack.git"))
        assertEquals("https://github.com/me/pack", PackGit.webUrl("git@github.com:me/pack.git"))
        assertEquals("https://github.com/me/pack", PackGit.webUrl("ssh://git@github.com/me/pack"))
        assertEquals("https://github.com/me/pack", PackGit.webUrl("https://token@github.com/me/pack.git"))
        assertNull(PackGit.webUrl(null))
        assertNull(PackGit.webUrl("/local/path/repo"))
    }

    @Test
    fun `github links are recognized for sharing and cloning`() {
        assertEquals("me/pack", dev.visualpakku.core.git.GitHubClient.fullNameOf("https://github.com/me/pack.git"))
        assertEquals("me/pack", dev.visualpakku.core.git.GitHubClient.fullNameOf("git@github.com:me/pack.git"))
        assertEquals("https://github.com/me/pack.git", dev.visualpakku.core.git.GitHubClient.cloneUrlOf("https://github.com/me/pack"))
        assertEquals("https://github.com/me/pack.git", dev.visualpakku.core.git.GitHubClient.cloneUrlOf("me/pack"))
        assertNull(dev.visualpakku.core.git.GitHubClient.cloneUrlOf("not a link"))
    }
}
