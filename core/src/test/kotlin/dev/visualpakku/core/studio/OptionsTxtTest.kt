package dev.visualpakku.core.studio

import dev.visualpakku.core.pakku.PakkuOverrides
import dev.visualpakku.core.studio.options.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OptionsTxtTest {
    private val sample = "version:3955\nautoJump:false\nrenderDistance:12\nresourcePacks:[\"vanilla\",\"file/Faithful.zip\"]\nkey_key.jump:key.keyboard.space\nkey_key.sprint:key.keyboard.left.control\nkey_key.mymod.dash:key.keyboard.left.control\nkey_key.zoom:key.keyboard.c:SHIFT\nweird line without colon\n"

    @Test fun `unchanged - byte for byte`() = assertEquals(sample, OptionsTxt.parse(sample).text())

    @Test fun `an edit changes only its line, a new one goes at the end`() {
        val o = OptionsTxt.parse(sample)
        o["renderDistance"] = "16"; o["fov"] = "0.5"
        assertEquals(sample.replace("renderDistance:12", "renderDistance:16") + "fov:0.5\n", o.text())
        assertEquals("3955", o.version)
    }

    @Test fun `keybinds, with a modifier kept`() {
        val o = OptionsTxt.parse(sample)
        assertEquals("key.keyboard.c", o.keybinds["key.zoom"])
        o.setKeybind("key.zoom", "key.keyboard.z")
        assertEquals("key.keyboard.z:SHIFT", o["key_key.zoom"])
    }

    @Test fun `resource packs as a list`() {
        val o = OptionsTxt.parse(sample)
        assertEquals(listOf("vanilla", "file/Faithful.zip"), o.resourcePacks)
        o.resourcePacks = listOf("file/Faithful.zip", "vanilla")
        assertEquals("[\"file/Faithful.zip\",\"vanilla\"]", o["resourcePacks"])
    }

    @Test fun `conflicts - two actions on one key, unbound ignored`() {
        val c = Keybinds.conflicts(OptionsTxt.parse(sample + "key_key.a:key.keyboard.unknown\nkey_key.b:key.keyboard.unknown\n").keybinds)
        assertEquals(listOf(KeyConflict("key.keyboard.left.control", listOf("key.mymod.dash", "key.sprint"))), c)
        assertEquals("Left Control", Keybinds.keyLabel("key.keyboard.left.control"))
        assertEquals("Mymod: Dash", Keybinds.actionLabel("key.mymod.dash"))
    }

    @Test fun `defaults are found where they are, YOSBR before the root file`() {
        val files = mapOf("options.txt" to "version:1\n", "config/yosbr/options.txt" to "version:1\nfov:0.5\n")
        val found = PackDefaults.found { files[it] }
        assertEquals(listOf(DefaultsLocation.YOSBR, DefaultsLocation.ROOT), found.map { it.location })
    }

    @Test fun `Default Options - keybinds come from their own file`() {
        val files = mapOf("config/defaultoptions/options.txt" to "version:1\n", "config/defaultoptions/keybindings.txt" to "key_key.jump:key.keyboard.space:NONE\n")
        val d = PackDefaults.found { files[it] }.single()
        assertEquals("key.keyboard.space", d.options.keybinds["key.jump"])
    }

    @Test fun `moving the root file to Default Options splits off the keybinds and deletes the old file`() {
        val root = PackDefaults(DefaultsLocation.ROOT, OptionsTxt.parse(sample))
        val moved = PackDefaults.move(root, DefaultsLocation.DEFAULT_OPTIONS)
        assertNull(moved.getValue("options.txt"))
        assertTrue("key_" !in moved.getValue("config/defaultoptions/options.txt")!!)
        assertTrue(moved.getValue("config/defaultoptions/options.txt")!!.startsWith("version:3955"))
        assertEquals(4, moved.getValue("config/defaultoptions/keybindings.txt")!!.lines().count { it.startsWith("key_") })
        assertEquals("config/yosbr/options.txt", PackDefaults.files(DefaultsLocation.YOSBR, root.options).keys.single())
    }

    @Test fun `an override entry comes off pakku json, nothing else changes`() {
        val text = "{\n    \"overrides\": [\n        \"config\",\n        \"options.txt\",\n        \"kubejs\"\n    ]\n}\n"
        assertEquals("{\n    \"overrides\": [\n        \"config\",\n        \"kubejs\"\n    ]\n}\n", PakkuOverrides.withoutEntry(text, "options.txt"))
        assertEquals("{\n    \"overrides\": [\n        \"options.txt\",\n        \"kubejs\"\n    ]\n}\n", PakkuOverrides.withoutEntry(text, "config"))
        assertEquals("{\n    \"overrides\": []\n}\n", PakkuOverrides.withoutEntry("{\n    \"overrides\": [\n        \"a\"\n    ]\n}\n", "a"))
        assertNull(PakkuOverrides.withoutEntry(text, "nope"))
    }
}
