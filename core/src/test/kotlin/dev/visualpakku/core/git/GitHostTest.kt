package dev.visualpakku.core.git

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHostTest {
    private val gitea = GitHost.server(GitServerKind.GITEA, "https://git.example.com/")
    private val sub = GitHost.server(GitServerKind.GITEA, "example.com/forge")
    private val gitlab = GitHost.server(GitServerKind.GITLAB, "https://gitlab.example.com")

    @Test fun `gitea recognises its own links and remotes`() {
        assertEquals("devin/pack", gitea.fullNameOf("https://git.example.com/devin/pack"))
        assertEquals("devin/pack", gitea.fullNameOf("https://git.example.com/devin/pack.git"))
        assertEquals("devin/pack", gitea.fullNameOf("git@git.example.com:devin/pack.git"))
        assertEquals("devin/pack", gitea.fullNameOf("ssh://git@git.example.com:2222/devin/pack.git"))
        assertNull(gitea.fullNameOf("https://github.com/devin/pack"))
        assertNull(gitea.fullNameOf("https://git.example.com/a/b/c"), "Gitea has no nested groups")
        assertFalse(gitea.owns("https://github.com/devin/pack.git"))
    }

    @Test fun `clone urls from links or owner-name`() {
        assertEquals("https://git.example.com/devin/pack.git", gitea.cloneUrlOf("devin/pack"))
        assertEquals("https://git.example.com/devin/pack.git", gitea.cloneUrlOf("https://git.example.com/devin/pack"))
        assertNull(gitea.cloneUrlOf("not a repo"))
    }

    @Test fun `a server under a sub path`() {
        assertEquals("https://example.com/forge", sub.webUrl)
        assertEquals("devin/pack", sub.fullNameOf("https://example.com/forge/devin/pack.git"))
        assertNull(sub.fullNameOf("https://example.com/devin/pack.git"))
        assertEquals("https://example.com/forge/devin/pack.git", sub.cloneUrlOf("devin/pack"))
    }

    @Test fun `gitlab allows nested groups`() {
        assertEquals("team/mc/pack", gitlab.fullNameOf("https://gitlab.example.com/team/mc/pack.git"))
        assertEquals("https://gitlab.example.com/team/mc/pack.git", gitlab.cloneUrlOf("team/mc/pack"))
        assertTrue(gitlab.owns("git@gitlab.example.com:team/pack.git"))
    }

    @Test fun `github keeps working through the same interface`() {
        val gh: GitHost = GitHubClient { null }
        assertEquals("o/r", gh.fullNameOf("https://github.com/o/r.git"))
        assertFalse(gh.owns("https://git.example.com/o/r.git"))
    }
}
