package dev.visualpakku.core.keybinds

import dev.visualpakku.core.config.PackKeybinds
import dev.visualpakku.core.config.Settings
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeybindSyncTest {
    private val options = """
        version:3955
        renderDistance:12
        key_key.jump:key.keyboard.space
        key_key.inventory:key.keyboard.e
        key_key.sneak:key.keyboard.left.shift
        lang:de_de
    """.trimIndent() + "\n"

    @Test fun `only key lines change, everything else stays as it was`() {
        val m = KeybindSync.merge(options, mapOf("key.inventory" to "key.keyboard.tab", "key.jump" to "key.keyboard.space"), "fabric")
        val text = assertNotNull(m.text)
        assertEquals(options.replace("key_key.inventory:key.keyboard.e", "key_key.inventory:key.keyboard.tab"), text)
        assertEquals(listOf(KeybindSync.Change("key.inventory", "key.keyboard.e", "key.keyboard.tab")), m.report.changed)
        assertEquals(1, m.report.unchanged)
    }

    @Test fun `nothing to do writes nothing`() {
        val m = KeybindSync.merge(options, mapOf("key.jump" to "key.keyboard.space"), "fabric")
        assertNull(m.text)
        assertFalse(m.report.wrote)
    }

    @Test fun `binds for mods the instance doesn't have are added for later`() {
        val m = KeybindSync.merge(options, mapOf("key.journeymap.map" to "key.keyboard.j"), "fabric")
        assertTrue(assertNotNull(m.text).contains("key_key.journeymap.map:key.keyboard.j"))
        assertEquals(listOf("key.journeymap.map"), m.report.added)
    }

    @Test fun `modifiers only where the instance understands them`() {
        // vanilla / Fabric line without a modifier: the key alone, or the action would end up unbound
        assertEquals("key.keyboard.g", KeybindSync.valueFor("key.keyboard.g:SHIFT", "key.keyboard.e", "fabric"))
        // Forge line with a modifier: keep the format, NONE when the profile has none
        assertEquals("key.keyboard.g:NONE", KeybindSync.valueFor("key.keyboard.g", "key.keyboard.e:NONE", "forge"))
        assertEquals("key.keyboard.g:SHIFT", KeybindSync.valueFor("key.keyboard.g:SHIFT", "key.keyboard.e:NONE", "neoforge"))
        // a new line on NeoForge may carry it, on Fabric it may not
        assertEquals("key.keyboard.g:ALT", KeybindSync.valueFor("key.keyboard.g:ALT", null, "neoforge"))
        assertEquals("key.keyboard.g", KeybindSync.valueFor("key.keyboard.g:ALT", null, "fabric"))
    }

    @Test fun `no options file or the old number format is left alone`() {
        assertNotNull(KeybindSync.merge(null, mapOf("key.jump" to "key.keyboard.j"), null).report.skipped)
        val legacy = KeybindSync.merge("key_key.jump:57\nkey_key.inventory:18\n", mapOf("key.jump" to "key.keyboard.j"), null)
        assertNull(legacy.text)
        assertNotNull(legacy.report.skipped)
    }

    @Test fun `new conflicts are reported`() {
        val m = KeybindSync.merge(options, mapOf("key.jump" to "key.keyboard.e"), "fabric")
        assertEquals(listOf("key.inventory", "key.jump"), m.report.conflicts.single().actions)
    }

    @Test fun `apply backs up the old file and writes the new one`() {
        val game = Files.createTempDirectory("kb")
        Files.writeString(game.resolve("options.txt"), options)
        val backup = game.resolve(".visualpakku/backup/x")
        val r = KeybindSync.apply(game, mapOf("key.sneak" to "key.keyboard.left.control"), "fabric", backup)
        assertTrue(r.wrote)
        assertEquals(options, Files.readString(backup.resolve("options.txt")))
        assertTrue(Files.readString(game.resolve("options.txt")).contains("key_key.sneak:key.keyboard.left.control"))
        assertEquals("key.keyboard.left.control", KeybindSync.read(game)?.get("key.sneak"))
        // a second change into the same folder keeps the oldest copy; preview writes nothing
        KeybindSync.apply(game, mapOf("key.sneak" to "key.keyboard.x"), "fabric", backup)
        assertEquals(options, Files.readString(backup.resolve("options.txt")))
        assertEquals(1, KeybindSync.preview(game, mapOf("key.sneak" to "key.keyboard.y"), "fabric").changed.size)
        assertEquals("key.keyboard.x", KeybindSync.read(game)?.get("key.sneak"))
    }

    @Test fun `a pack gets only the keybinds set for it, My keybinds never flow in by themselves`() {
        val s = Settings(myKeybinds = mapOf("key.jump" to "key.keyboard.j"),
            packKeybinds = mapOf("p" to PackKeybinds(own = mapOf("key.sneak" to "key.keyboard.x"))))
        assertEquals(mapOf("key.sneak" to "key.keyboard.x"), s.keybindsFor("p"))
        // a pack nobody touched keeps the game's keybinds
        assertEquals(emptyMap(), s.keybindsFor("other"))
    }
}
