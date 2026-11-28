package dev.visualpakku.core.git

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExistingLoginsTest {
    @Test
    fun `parses git credential output`() {
        assertEquals("gho_abc123", ExistingLogins.parseCredential("protocol=https\nhost=github.com\nusername=me\npassword=gho_abc123\n"))
        assertNull(ExistingLogins.parseCredential("protocol=https\nhost=github.com\n"))
    }

    @Test
    fun `only real tokens are accepted, not passwords`() {
        assertTrue(ExistingLogins.looksLikeToken("gho_16C7e42F292c6912E7710c838347Ae178B4a"))
        assertTrue(ExistingLogins.looksLikeToken("github_pat_11ABCDEFG_abcdefghijkl"))
        assertTrue(ExistingLogins.looksLikeToken("0123456789abcdef0123456789abcdef01234567"))
        assertTrue(!ExistingLogins.looksLikeToken("hunter2"))
        assertTrue(!ExistingLogins.looksLikeToken("my password"))
    }

    @Test
    fun `detects both sources and drops duplicates`() = runBlocking {
        val logins = ExistingLogins(
            run = { cmd, _ -> if (cmd[1] == "auth") "gho_same\n" else "password=gho_same\n" },
            find = { "/bin/$it" },
        ).detect()
        assertEquals(listOf(LoginSource.GH_CLI), logins.map { it.source })

        val none = ExistingLogins(run = { _, _ -> null }, find = { null }).detect()
        assertTrue(none.isEmpty())
    }
}
