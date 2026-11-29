package dev.visualpakku.core.sync

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InstanceEditsTest {
    @Test
    fun `remove moves to a backup and can be undone`() = runTest {
        val dir = Files.createTempDirectory("inst")
        dir.resolve("mods").createDirectories()
        dir.resolve("mods/extra.jar").writeText("x")
        dir.resolve("mods/other.jar").writeText("y")
        val r = InstanceEdits.remove(dir, listOf("mods/extra.jar", "mods/gone.jar", "../outside.jar", "config/a.toml"))
        assertEquals(listOf("mods/extra.jar"), r.relPaths, "only existing files inside the content folders")
        assertTrue(!dir.resolve("mods/extra.jar").exists())
        assertEquals("x", r.backupDir.resolve("mods/extra.jar").readText())
        assertTrue(r.backupDir.startsWith(dir.resolve(".visualpakku/backup")))
        assertEquals(1, InstanceEdits.restore(dir, r))
        assertEquals("x", dir.resolve("mods/extra.jar").readText())
    }

    @Test
    fun `enable renames a disabled mod`() = runTest {
        val dir = Files.createTempDirectory("inst")
        dir.resolve("mods").createDirectories()
        dir.resolve("mods/iris.jar.disabled").writeText("i")
        assertTrue(InstanceEdits.enable(dir, "mods/iris.jar"))
        assertTrue(dir.resolve("mods/iris.jar").exists() && !dir.resolve("mods/iris.jar.disabled").exists())
        assertTrue(!InstanceEdits.enable(dir, "mods/iris.jar"), "nothing to enable anymore")
    }
}
