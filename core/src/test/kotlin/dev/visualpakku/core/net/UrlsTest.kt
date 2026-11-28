package dev.visualpakku.core.net

import kotlin.test.Test
import kotlin.test.assertEquals

class UrlsTest {
    @Test
    fun `raw file names in download urls are encoded, existing escapes stay`() {
        assertEquals("https://cdn.modrinth.com/data/6qtKVvuy/versions/s6dgoGLf/AE2%20Molecular%20Assembler%20Plus-1.2.1-neoforge-1.21.1.jar",
            Urls.toUri("https://cdn.modrinth.com/data/6qtKVvuy/versions/s6dgoGLf/AE2 Molecular Assembler Plus-1.2.1-neoforge-1.21.1.jar").toString())
        assertEquals("https://cdn.modrinth.com/data/L1RT5SJc/versions/Co24W2FL/creategoggles-1.21.1-6.1.1-%5BNEOFORGE%5D.jar",
            Urls.toUri("https://cdn.modrinth.com/data/L1RT5SJc/versions/Co24W2FL/creategoggles-1.21.1-6.1.1-[NEOFORGE].jar").toString())
        assertEquals("https://cdn.modrinth.com/data/x/sodium-0.6.13%2Bmc1.21.1.jar",
            Urls.toUri("https://cdn.modrinth.com/data/x/sodium-0.6.13%2Bmc1.21.1.jar").toString(), "already encoded: unchanged")
        assertEquals("https://example.invalid/caf%C3%A9.jar", Urls.toUri("https://example.invalid/café.jar").toString())
    }
}
