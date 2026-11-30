package dev.visualpakku.core.configs

import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuPackRepository
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConfigCatalogTest {
    @Test fun `file names find their mod`() {
        val keys = listOf("ae2" to "p-ae2", "create" to "p-create", "jei" to "p-jei", "sodium" to "p-sodium").sortedByDescending { it.first.length }
        assertEquals("p-ae2", ConfigCatalog.matchProject("ae2-common.toml", keys))
        assertEquals("p-create", ConfigCatalog.matchProject("create-client.toml", keys))
        assertEquals("p-jei", ConfigCatalog.matchProject("jei/jei-client.ini", keys))
        assertEquals("p-sodium", ConfigCatalog.matchProject("sodium-options.json", keys))
        assertNull(ConfigCatalog.matchProject("unrelated.toml", keys))
    }

    /** How many of a real pack's configs find their mod (prints the share; no hard number). */
    @Test fun `real pack`() = runTest {
        val dir = Path.of(System.getProperty("user.home"), "ModManager", "willy-brandtmeister")
        if (!Files.isDirectory(dir.resolve("config"))) return@runTest
        val details = PakkuPackRepository().loadDetails(PackId.of(dir)).orFail()
        val files = ConfigCatalog.list(dir, details.projects)
        val matched = files.count { it.projectId != null }
        println("configs: ${files.size}, matched to a mod: $matched")
        println("unmatched: " + files.filter { it.projectId == null }.take(40).joinToString { it.relPath.substringAfter('/') })
    }
}
