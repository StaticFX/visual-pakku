package dev.visualpakku.core.curseforge

import dev.visualpakku.core.sync.Hashing
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CurseForgeCdnTest {
    @Test
    fun `edge urls are rewritten to the mirror, others stay`() {
        assertEquals("https://mediafilez.forgecdn.net/files/9863/867/jei-1.21.1-neoforge-19.76.1.483.jar",
            CurseForgeCdn.mirror("https://edge.forgecdn.net/files/9863/867/jei-1.21.1-neoforge-19.76.1.483.jar"))
        assertEquals("https://mediafilez.forgecdn.net/files/1/2/Some%20Mod%20%5B1.0%5D.jar",
            CurseForgeCdn.mirror("https://edge.forgecdn.net/files/1/2/Some%20Mod%20%5B1.0%5D.jar"))
        assertEquals("https://cdn.modrinth.com/data/x/y.jar", CurseForgeCdn.mirror("https://cdn.modrinth.com/data/x/y.jar"))
        // a "+" in the file name must stay encoded: the mirror answers 403 for a literal "+"
        assertEquals("https://mediafilez.forgecdn.net/files/9206/911/tempadtomapx-0.1.1%2bneoforge-1.21.1.jar",
            CurseForgeCdn.mirror("https://edge.forgecdn.net/files/9206/911/tempadtomapx-0.1.1%2bneoforge-1.21.1.jar"))
        assertEquals("https://mediafilez.forgecdn.net/files/9206/911/a-0.1+mc.jar".replace("+", "%2B"),
            CurseForgeCdn.mirror("https://edge.forgecdn.net/files/9206/911/a-0.1+mc.jar"))
        assertEquals("https://mediafilez.forgecdn.net/files/9206/911/a-0.1%2Bmc.jar", CurseForgeCdn.fileUrl(9206911, "a-0.1+mc.jar"))
        assertEquals("https://mediafilez.forgecdn.net/files/1234/5/a%20b.jar", CurseForgeCdn.fileUrl(1234005, "a b.jar"))
        assertEquals("https://www.curseforge.com/minecraft/shaders/complementary/download/42",
            CurseForgeCdn.downloadPage("complementary", "42", "shader_packs"))
    }

    @Test
    fun `browser download names count as the same file`() {
        assertTrue(ManualDownloads.sameName("mod-1.0.jar", "mod-1.0.jar"))
        assertTrue(ManualDownloads.sameName("mod-1.0 (1).jar", "mod-1.0.jar"))
        assertTrue(ManualDownloads.sameName("mod-1.0(2).jar", "mod-1.0.jar"))
        assertTrue(!ManualDownloads.sameName("mod-1.1.jar", "mod-1.0.jar"))
    }

    @Test
    fun `collects verified files from the downloads folder once`() {
        val downloads = Files.createTempDirectory("dl")
        val cache = Files.createTempDirectory("cache")
        val good = downloads.resolve("blocked (1).jar").also { Files.writeString(it, "real content") }
        Files.writeString(downloads.resolve("other.jar"), "x")
        val sha = Hashing.sha1(good)
        val wanted = BlockedFile("Blocked Mod", "blocked.jar", "https://example.invalid", sha, Files.size(good))
        val tampered = BlockedFile("Tampered", "other.jar", "https://example.invalid", "0".repeat(40), 1)
        val m = ManualDownloads(cache)

        assertNull(m.cached(wanted))
        assertEquals(setOf(wanted), m.collect(listOf(wanted, tampered), listOf(downloads)))
        val copy = m.cached(wanted)!!
        assertEquals("blocked.jar", copy.fileName.toString())
        Files.delete(good) // the copy stays usable after the user cleans up Downloads
        assertEquals(setOf(wanted), m.collect(listOf(wanted), listOf(downloads)))
    }

    @Test
    fun `mirror serves real curseforge files without a key`() {
        if (System.getenv("NETWORK_TESTS") != "1") return
        val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
        fun status(url: String) = http.send(HttpRequest.newBuilder(URI.create(url)).header("Range", "bytes=0-99").GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode()
        val edge = "https://edge.forgecdn.net/files/9863/867/jei-1.21.1-neoforge-19.76.1.483.jar"
        println("CDN edge=${status(edge)} mirror=${status(CurseForgeCdn.mirror(edge))}")
        assertTrue(status(CurseForgeCdn.mirror(edge)) in 200..299)
        val plus = "https://edge.forgecdn.net/files/9206/911/tempadtomapx-0.1.1%2bneoforge-1.21.1.jar"
        assertTrue(status(CurseForgeCdn.mirror(plus)) in 200..299, "file names with + (Tempad to Map)")
    }
}
