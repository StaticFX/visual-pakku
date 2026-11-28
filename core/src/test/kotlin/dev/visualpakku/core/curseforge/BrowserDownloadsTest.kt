package dev.visualpakku.core.curseforge

import dev.visualpakku.core.model.ProjectKind
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowserDownloadsTest {
    @Test
    fun `search url carries the pack's version, loader and kind`() {
        val url = CurseForgeBrowse.searchUrl("just enough items", "1.21.1", "neoforge", ProjectKind.MOD)
        assertTrue(url.startsWith("https://www.curseforge.com/minecraft/search?"))
        assertTrue("class=mc-mods" in url && "version=1.21.1" in url && "gameVersionTypeId=6" in url && "search=just+enough+items" in url, url)
        val shaders = CurseForgeBrowse.searchUrl(null, "1.21.1", "neoforge", ProjectKind.SHADER)
        assertTrue("class=shaders" in shaders && "gameVersionTypeId" !in shaders && "search=" !in shaders, shaders)
    }

    @Test
    fun `curseforge origin from the browser's download urls`() {
        val o = DownloadOrigin.curseForge(listOf(
            "https://mediafilez.forgecdn.net/files/5846/880/jei-1.21.1-neoforge-19.21.0.247.jar",
            "https://www.curseforge.com/minecraft/mc-mods/jei/download/5846880",
        ))!!
        assertEquals("jei", o.slug)
        assertEquals(5846880L, o.fileId)
        assertEquals("https://www.curseforge.com/minecraft/mc-mods/jei", o.pageUrl)
        assertEquals(6075012L, DownloadOrigin.curseForge(listOf("https://edge.forgecdn.net/files/6075/12/x.jar"))!!.fileId, "short second part is zero-padded")
        assertNull(DownloadOrigin.curseForge(listOf("https://cdn.modrinth.com/data/AANobbMI/versions/x/sodium.jar")))
    }

    @Test
    fun `macOS where-froms are read from the file`() {
        if (!System.getProperty("os.name").lowercase().contains("mac")) return
        val f = Files.createTempFile("dl", ".jar")
        val plist = Files.createTempFile("wf", ".json").also { it.writeText("""["https://edge.forgecdn.net/files/1/2/a.jar","https://www.curseforge.com/minecraft/mc-mods/a/download/1002"]""") }
        val bin = Files.createTempFile("wf", ".plist")
        ProcessBuilder("plutil", "-convert", "binary1", "-o", bin.toString(), plist.toString()).start().waitFor()
        val hex = Files.readAllBytes(bin).joinToString("") { "%02x".format(it) }
        ProcessBuilder("xattr", "-wx", "com.apple.metadata:kMDItemWhereFroms", hex, f.toString()).start().waitFor()
        val urls = DownloadOrigin.urls(f)
        assertEquals(2, urls.size, urls.toString())
        assertEquals("a", DownloadOrigin.curseForge(urls)?.slug)
    }

    private fun zip(path: Path, vararg entries: String) = ZipOutputStream(Files.newOutputStream(path)).use { z ->
        entries.forEach { z.putNextEntry(ZipEntry(it)); z.write("{}".toByteArray()); z.closeEntry() }
    }

    @Test
    fun `kind and loaders come from the file's contents`() {
        val dir = Files.createTempDirectory("dl")
        val neo = dir.resolve("a.jar").also { zip(it, "META-INF/neoforge.mods.toml") }
        val fabric = dir.resolve("b.jar").also { zip(it, "fabric.mod.json") }
        val shader = dir.resolve("c.zip").also { zip(it, "shaders/final.fsh") }
        val data = dir.resolve("d.zip").also { zip(it, "pack.mcmeta", "data/x/recipe/y.json") }
        val res = dir.resolve("e.zip").also { zip(it, "pack.mcmeta", "assets/minecraft/textures/a.png") }
        assertEquals(setOf("neoforge"), DownloadIdentifier.loadersOf(neo))
        assertEquals(setOf("fabric"), DownloadIdentifier.loadersOf(fabric))
        assertEquals(ProjectKind.MOD, DownloadIdentifier.kindOf(neo))
        assertEquals(ProjectKind.SHADER, DownloadIdentifier.kindOf(shader))
        assertEquals(ProjectKind.DATA_PACK, DownloadIdentifier.kindOf(data))
        assertEquals(ProjectKind.RESOURCE_PACK, DownloadIdentifier.kindOf(res))
        assertTrue(DownloadIdentifier.fitsLoader(setOf("neoforge"), "neoforge"))
        assertTrue(!DownloadIdentifier.fitsLoader(setOf("fabric"), "neoforge"))
        assertTrue(DownloadIdentifier.fitsLoader(setOf("fabric"), "quilt"))
    }

    @Test
    fun `watcher reports a new file once it stopped growing, and only once`() {
        val dir = Files.createTempDirectory("downloads")
        dir.resolve("old.jar").writeText("x")
        Files.setLastModifiedTime(dir.resolve("old.jar"), java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 3_600_000))
        val w = DownloadWatcher(listOf(dir), since = System.currentTimeMillis() + 60_000) // old.jar is "before"
        assertTrue(w.poll().isEmpty())
        val w2 = DownloadWatcher(listOf(dir), since = System.currentTimeMillis())
        dir.resolve("new.jar").writeText("abc")
        dir.resolve("partial.jar.crdownload").writeText("abc")
        assertTrue(w2.poll().isEmpty(), "first sight: size not known to be stable yet")
        assertEquals(listOf("new.jar"), w2.poll().map { it.fileName.toString() })
        assertTrue(w2.poll().isEmpty(), "reported once")
    }

    @Test
    fun `a file that is on Modrinth is found by its hash`() = kotlinx.coroutines.runBlocking {
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        // Sodium 0.6.13 for NeoForge, as served by Modrinth
        val url = "https://cdn.modrinth.com/data/AANobbMI/versions/Pb3OXVqC/sodium-neoforge-0.6.13%2Bmc1.21.1.jar"
        val f = Files.createTempDirectory("dl").resolve("sodium.jar")
        dev.visualpakku.core.net.HttpJson.download(url, f)
        val mod = DownloadIdentifier.identify(f)
        println("identified: ${mod.modrinth?.name} ${mod.modrinthVersion} loaders=${mod.loaders}")
        assertEquals("sodium", mod.modrinth?.slugs?.values?.single())
        assertTrue("neoforge" in mod.loaders)
    }
}
