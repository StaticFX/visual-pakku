package dev.visualpakku.core.update

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdaterTest {
    private val installer = ByteArray(200_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(installer).joinToString("") { "%02x".format(it) }
    private var releaseJson: String? = null
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/repos/me/app/releases/latest") { ex ->
            val body = releaseJson?.toByteArray()
            if (body == null) { ex.sendResponseHeaders(404, -1); ex.close(); return@createContext }
            ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        createContext("/download/") { ex ->
            ex.sendResponseHeaders(200, installer.size.toLong()); ex.responseBody.use { it.write(installer) }
        }
        createContext("/sums") { ex ->
            val body = "$sha  Visual-Pakku-1.2.0-windows-x64.msi\n".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"

    @AfterTest fun stop() = server.stop(0)

    private fun release(tag: String, digest: String? = "sha256:$sha", prerelease: Boolean = false) = """
        {"tag_name":"$tag","name":"Visual Pakku $tag","body":"- New things","html_url":"https://example.invalid/r/$tag",
         "draft":false,"prerelease":$prerelease,"assets":[
           {"name":"Visual-Pakku-1.2.0-mac-arm64.dmg","browser_download_url":"$base/download/arm.dmg","size":${installer.size}${digest?.let { ",\"digest\":\"$it\"" } ?: ""}},
           {"name":"Visual-Pakku-1.2.0-mac-x64.dmg","browser_download_url":"$base/download/x64.dmg","size":${installer.size}},
           {"name":"Visual-Pakku-1.2.0-windows-x64.msi","browser_download_url":"$base/download/win.msi","size":${installer.size}},
           {"name":"SHA256SUMS.txt","browser_download_url":"$base/sums","size":100}
         ]}""".trimIndent()

    private fun updater(current: String, platform: UpdatePlatform = UpdatePlatform.MAC_ARM) = Updater("me/app", current, platform, base)

    @Test fun `versions compare semantically`() {
        assertTrue(Version.parse("v1.10.0")!! > Version.parse("1.9.3")!!)
        assertTrue(Version.parse("1.2.0")!! > Version.parse("1.2.0-beta.2")!!)
        assertEquals(0, Version.parse("1.2")!!.compareTo(Version.parse("1.2.0")!!))
        assertNull(Version.parse("nightly"))
    }

    @Test fun `newer release is offered with the installer for this machine`() = runTest {
        releaseJson = release("v1.2.0")
        val update = assertNotNull(updater("1.0.0").check())
        assertEquals("1.2.0", update.version)
        assertEquals("Visual-Pakku-1.2.0-mac-arm64.dmg", update.asset?.name)
        assertEquals(sha, update.asset?.sha256)
        assertEquals("- New things", update.notes)
    }

    @Test fun `same, older and pre-release versions are not offered`() = runTest {
        releaseJson = release("v1.0.0"); assertNull(updater("1.0.0").check())
        releaseJson = release("v0.9.0"); assertNull(updater("1.0.0").check())
        releaseJson = release("v2.0.0", prerelease = true); assertNull(updater("1.0.0").check())
        releaseJson = null; assertNull(updater("1.0.0").check(), "no release yet")
    }

    @Test fun `checksum falls back to SHA256SUMS`() = runTest {
        releaseJson = release("v1.2.0")
        val update = assertNotNull(updater("1.0.0", UpdatePlatform.WINDOWS).check())
        assertEquals("Visual-Pakku-1.2.0-windows-x64.msi", update.asset?.name)
        assertEquals(sha, update.asset?.sha256)
    }

    @Test fun `download is verified and reported`() = runTest {
        releaseJson = release("v1.2.0")
        val asset = assertNotNull(updater("1.0.0").check()?.asset)
        val dir = Files.createTempDirectory("upd")
        var last = 0L
        val file = updater("1.0.0").download(asset, dir) { done, _ -> last = done }
        assertTrue(file.readBytes().contentEquals(installer))
        assertEquals(installer.size.toLong(), last)
    }

    @Test fun `a corrupted download is discarded`() = runTest {
        releaseJson = release("v1.2.0", digest = "sha256:" + "0".repeat(64))
        val asset = assertNotNull(updater("1.0.0").check()?.asset)
        val dir = Files.createTempDirectory("upd")
        assertFailsWith<UpdateException> { updater("1.0.0").download(asset, dir) }
        assertTrue(dir.listDirectoryEntries().isEmpty(), "nothing left behind")
        assertTrue(!dir.resolve(asset.name).exists())
    }

    @Test fun `installer names are matched per platform`() {
        val names = listOf("Visual-Pakku-1.2.0-mac-arm64.dmg", "Visual-Pakku-1.2.0-mac-x64.dmg", "Visual-Pakku-1.2.0-windows-x64.msi")
        assertEquals(names[0], Updater.pickAsset(names, UpdatePlatform.MAC_ARM))
        assertEquals(names[1], Updater.pickAsset(names, UpdatePlatform.MAC_INTEL))
        assertEquals(names[2], Updater.pickAsset(names, UpdatePlatform.WINDOWS))
        assertNull(Updater.pickAsset(names, UpdatePlatform.OTHER))
        assertEquals("Visual Pakku-1.0.0.dmg", Updater.pickAsset(listOf("Visual Pakku-1.0.0.dmg"), UpdatePlatform.MAC_INTEL))
        assertNull(Updater.pickAsset(listOf("x-arm64.dmg"), UpdatePlatform.MAC_INTEL), "never an installer for the wrong architecture")
    }

    @Test fun `the build bakes in the app version`() {
        assertNotNull(Version.parse(AppVersion.current))
        assertTrue(AppVersion.current != "0.0.0")
    }
}
