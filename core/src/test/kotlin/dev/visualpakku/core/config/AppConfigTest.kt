package dev.visualpakku.core.config

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppConfigTest {
    private val noEnv: (String) -> String? = { null }

    @Test
    fun `env variable wins over file`() {
        val wd = Files.createTempDirectory("wd")
        Files.writeString(wd.resolve(AppConfig.LOCAL_PROPERTIES), "curseforge.apiKey=from-file")
        val cfg = AppConfig.load(dataDir = wd, workingDir = wd, env = { if (it == AppConfig.ENV_CURSEFORGE_KEY) "from-env" else null })
        assertEquals("from-env", cfg.curseForgeApiKey)
    }

    @Test
    fun `falls back to local properties then data dir`() {
        val wd = Files.createTempDirectory("wd")
        val data = Files.createTempDirectory("data")
        Files.writeString(data.resolve(AppConfig.LOCAL_PROPERTIES), "curseforge.apiKey = from-data ")
        assertEquals("from-data", AppConfig.load(dataDir = data, workingDir = wd, env = noEnv).curseForgeApiKey)
    }

    @Test
    fun `no key configured`() {
        val wd = Files.createTempDirectory("wd")
        assertNull(AppConfig.load(dataDir = wd, workingDir = wd, env = noEnv, pakkuCredentials = null).curseForgeApiKey)
    }

    @Test
    fun `legacy data dir is migrated once`() {
        val home = java.nio.file.Files.createTempDirectory("home")
        val legacy = home.resolve("Library/Application Support/ModManager").also { java.nio.file.Files.createDirectories(it) }
        java.nio.file.Files.writeString(legacy.resolve("packs.json"), "{}")
        kotlin.test.assertTrue(AppDirs.migrateLegacy("Mac OS X", home.toString()) { null })
        kotlin.test.assertTrue(java.nio.file.Files.exists(home.resolve("Library/Application Support/Visual Pakku/packs.json")))
        kotlin.test.assertFalse(AppDirs.migrateLegacy("Mac OS X", home.toString()) { null }, "only once")
    }

    @Test
    fun `os specific data dirs`() {
        assertEquals(Path.of("/Users/x/Library/Application Support/Visual Pakku"), AppDirs.dataDir("Mac OS X", "/Users/x") { null })
        assertEquals(Path.of("/home/x/.config/visual-pakku"), AppDirs.dataDir("Linux", "/home/x") { null })
    }

    @Test
    fun `falls back to the Pakku CLI credentials`() {
        val data = java.nio.file.Files.createTempDirectory("data")
        val creds = java.nio.file.Files.createTempDirectory("home").resolve("credentials")
        java.nio.file.Files.writeString(creds, """{"curseforge_api_key": "pakku-key", "github_access_token": null}""")
        val c = AppConfig.load(data, data, env = { null }, pakkuCredentials = creds)
        kotlin.test.assertEquals("pakku-key" to AppConfig.KeySource.PAKKU_CLI, c.curseForgeApiKey to c.keySource)
        // a key entered in the app wins
        kotlinx.coroutines.runBlocking { SettingsStore(data).write(SettingsStore(data).read().copy(curseForgeApiKey = "mine")) }
        kotlin.test.assertEquals(AppConfig.KeySource.SETTINGS, AppConfig.load(data, data, env = { null }, pakkuCredentials = creds).keySource)
        // broken or missing files are ignored
        java.nio.file.Files.writeString(creds, "not json")
        kotlin.test.assertNull(AppConfig.readPakkuKey(creds))
        kotlin.test.assertNull(AppConfig.readPakkuKey(creds.resolveSibling("missing")))
    }
}
