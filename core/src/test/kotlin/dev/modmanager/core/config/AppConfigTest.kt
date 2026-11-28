package dev.modmanager.core.config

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
        assertNull(AppConfig.load(dataDir = wd, workingDir = wd, env = noEnv).curseForgeApiKey)
    }

    @Test
    fun `os specific data dirs`() {
        assertEquals(Path.of("/Users/x/Library/Application Support/ModManager"), AppDirs.dataDir("Mac OS X", "/Users/x") { null })
        assertEquals(Path.of("/home/x/.config/modmanager"), AppDirs.dataDir("Linux", "/home/x") { null })
    }
}
