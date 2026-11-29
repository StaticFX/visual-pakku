package dev.visualpakku.core.sync

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

class InstanceDuplicatesTest {
    private fun jar(dir: Path, name: String, modId: String) {
        ZipOutputStream(Files.newOutputStream(dir.resolve(name))).use { z ->
            z.putNextEntry(ZipEntry("fabric.mod.json")); z.write("""{"id":"$modId","version":"1"}""".toByteArray()); z.closeEntry()
        }
    }

    @Test
    fun `finds the same mod twice in the mods folder`() {
        val game = Files.createTempDirectory("game")
        val mods = Files.createDirectories(game.resolve("mods"))
        jar(mods, "sodium-0.6.13.jar", "sodium")
        jar(mods, "sodium-0.6.9.jar", "sodium")
        jar(mods, "lithium-0.15.jar", "lithium")
        jar(mods, "old-sodium.jar.disabled", "sodium") // turned off: doesn't count
        assertEquals(listOf(InstanceDuplicate("sodium", listOf("mods/sodium-0.6.13.jar", "mods/sodium-0.6.9.jar"))), InstanceDuplicates.find(game))
    }
}
