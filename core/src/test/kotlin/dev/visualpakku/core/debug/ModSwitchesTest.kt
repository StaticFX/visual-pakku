package dev.visualpakku.core.debug

import dev.visualpakku.core.debug.ModSwitches.InstalledMod
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModSwitchesTest {
    private fun mod(file: String, ids: Set<String>, needs: Set<String> = emptySet(), on: Boolean = true) =
        InstalledMod(file, file, on, ids, needs)

    private val api = mod("api.jar", setOf("fabric-api", "fabric-resource-loader-v0"))
    private val lib = mod("lib.jar", setOf("cloth-config"), setOf("fabric-api"))
    private val map = mod("map.jar", setOf("journeymap"), setOf("cloth-config"))
    private val solo = mod("solo.jar", setOf("solo"))
    private val all = listOf(api, lib, map, solo)

    @Test fun `switching off a library takes what needs it along, down the chain`() {
        assertEquals(listOf("lib.jar", "map.jar"), ModSwitches.dependents(all, setOf("api.jar")).map { it.file })
        assertEquals(emptyList(), ModSwitches.dependents(all, setOf("solo.jar")))
        // something else still provides it: nothing breaks
        val api2 = mod("api2.jar", setOf("fabric-api"))
        assertEquals(emptyList(), ModSwitches.dependents(all + api2, setOf("api.jar")))
    }

    @Test fun `switching on brings back what it needs`() {
        val off = all.map { if (it.file == "solo.jar") it else it.copy(on = false) }
        assertEquals(listOf("api.jar", "lib.jar"), ModSwitches.requirements(off, setOf("map.jar")).map { it.file })
        assertEquals(emptyList(), ModSwitches.requirements(all, setOf("map.jar")))
    }

    @Test fun `on mods that miss something are reported`() {
        val broken = ModSwitches.broken(listOf(api.copy(on = false), lib, solo))
        assertEquals(listOf("lib.jar" to setOf("fabric-api")), broken.map { (m, n) -> m.file to n })
    }

    private fun fabricJar(dir: Path, name: String, id: String, depends: Map<String, String> = emptyMap()) {
        val deps = depends.entries.joinToString(",") { (k, v) -> "\"$k\":\"$v\"" }
        ZipOutputStream(Files.newOutputStream(dir.resolve(name))).use { z ->
            z.putNextEntry(ZipEntry("fabric.mod.json"))
            z.write("""{"schemaVersion":1,"id":"$id","version":"1.0","name":"${id.uppercase()}","depends":{$deps}}""".toByteArray())
            z.closeEntry()
        }
    }

    @Test fun `renames jars, remembers what it switched off, and switches only those back on`() {
        val game = Files.createTempDirectory("ms")
        val mods = Files.createDirectories(game.resolve("mods"))
        fabricJar(mods, "a.jar", "a", mapOf("b" to "*", "minecraft" to "*", "fabricloader" to "*"))
        fabricJar(mods, "b.jar", "b")
        fabricJar(mods, "c.jar.disabled", "c") // switched off in the launcher

        val listed = ModSwitches.list(game)
        assertEquals(listOf("A", "B", "C"), listed.map { it.name })
        assertEquals(setOf("b"), listed.first().needs)
        assertFalse(listed.last().on)

        val r = ModSwitches.set(game, listOf("a.jar", "b.jar"), on = false)
        assertEquals(listOf("a.jar", "b.jar"), r.switched)
        assertTrue(mods.resolve("a.jar.disabled").exists() && !mods.resolve("a.jar").exists())
        assertEquals(listOf(true, true, false), ModSwitches.list(game).map { it.offHere })

        assertEquals(listOf("a.jar", "b.jar"), ModSwitches.reset(game).switched.sorted())
        assertTrue(mods.resolve("a.jar").exists() && mods.resolve("c.jar.disabled").exists())
        assertEquals(emptySet(), ModSwitches.remembered(game))
        // no escaping the mods folder
        assertEquals(listOf("../x.jar"), ModSwitches.set(game, listOf("../x.jar"), on = false).failed)
    }
}
