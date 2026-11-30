package dev.visualpakku.core.configs

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigDocTest {
    private val toml = """
        [general]
        	unsupportedDeveloperTools = false
        	#Changes the channel capacity that cables provide in AE2.
        	#Allowed Values: INFINITE, DEFAULT, X2, X3, X4
        	channels = "DEFAULT"

        [crafting]
        	#Number of ticks between two crystal growth accelerator ticks
        	# Default: 10
        	# Range: 1 ~ 100
        	growthAccelerator = 10 # inline
        	# Default: 1250.0
        	spatialPowerMultiplier = 1250.0
        	list = [
        		"a", # one
        		"b"
        	]
        	after = true
    """.trimIndent()

    @Test fun `toml options with what the comments say`() {
        val e = ConfigDoc.parse(ConfigFormat.TOML, toml).associateBy { it.id }
        assertEquals(setOf("general/unsupportedDeveloperTools", "general/channels", "crafting/growthAccelerator", "crafting/spatialPowerMultiplier", "crafting/list", "crafting/after"), e.keys)
        val ch = e.getValue("general/channels")
        assertEquals(ValueType.STRING, ch.type); assertEquals("DEFAULT", ch.display)
        assertEquals(listOf("INFINITE", "DEFAULT", "X2", "X3", "X4"), ch.allowed)
        assertEquals("Changes the channel capacity that cables provide in AE2.", ch.comment)
        val g = e.getValue("crafting/growthAccelerator")
        assertEquals(ValueType.INT, g.type); assertEquals("10", g.raw); assertEquals(1.0, g.min); assertEquals(100.0, g.max); assertEquals("10", g.default)
        assertEquals(ValueType.FLOAT, e.getValue("crafting/spatialPowerMultiplier").type)
        assertEquals(ValueType.LIST, e.getValue("crafting/list").type)
        assertEquals(ValueType.BOOL, e.getValue("crafting/after").type)
    }

    @Test fun `changing a value touches only that value`() {
        val e = ConfigDoc.parse(ConfigFormat.TOML, toml).associateBy { it.id }
        val changed = ConfigDoc.set(ConfigFormat.TOML, toml, e.getValue("crafting/growthAccelerator"), "42")
        assertEquals(toml.replace("growthAccelerator = 10 # inline", "growthAccelerator = 42 # inline"), changed)
        val s = ConfigDoc.set(ConfigFormat.TOML, toml, e.getValue("general/channels"), "X2")
        assertTrue("channels = \"X2\"" in s)
        assertEquals("≤ 100", ConfigDoc.problem(e.getValue("crafting/growthAccelerator"), "500"))
        assertNull(ConfigDoc.problem(e.getValue("crafting/growthAccelerator"), "50"))
    }

    @Test fun `separator lines aren't part of the description`() {
        val t = "[client]\n\t#.\n\t#Show item descriptions on Shift.\n\t#.\n\tenableTooltips = true\n"
        assertEquals("Show item descriptions on Shift.", ConfigDoc.parse(ConfigFormat.TOML, t).single().comment)
    }

    @Test fun `jsonc with comments as descriptions`() {
        val json = """
            {
              // Directly samples the heightmap.
              "directly_sample_heightmap": false,
              // The chance of a bridge placing.
              "frequency": 0.8,
              "nested": { "name": "x\"y", "ids": [1, 2] },
              "rules": [ { "on": true } ]
            }
        """.trimIndent()
        val e = ConfigDoc.parse(ConfigFormat.JSON, json).associateBy { it.id }
        assertEquals("Directly samples the heightmap.", e.getValue("directly_sample_heightmap").comment)
        assertEquals(ValueType.FLOAT, e.getValue("frequency").type)
        assertEquals("x\"y", e.getValue("nested/name").display)
        assertEquals(ValueType.LIST, e.getValue("nested/ids").type)
        assertTrue("rules[0]/on" in e.keys, e.keys.toString())
        val changed = ConfigDoc.set(ConfigFormat.JSON, json, e.getValue("nested/name"), "new \"one\"")
        assertTrue("\"name\": \"new \\\"one\\\"\"" in changed, changed)
    }

    @Test fun `properties and old forge cfg`() {
        val props = "#Settings\n#Sat Oct 17 15:09:45 CEST 2026\nenableShaders=true\nmaxShadowRenderDistance=32\nshaderPack=\n"
        val p = ConfigDoc.parse(ConfigFormat.PROPERTIES, props).associateBy { it.id }
        assertEquals(ValueType.BOOL, p.getValue("enableShaders").type)
        assertEquals("", p.getValue("shaderPack").raw)
        assertEquals("shaderPack=Complementary\n", ConfigDoc.set(ConfigFormat.PROPERTIES, props, p.getValue("shaderPack"), "Complementary").substringAfter("32\n"))
        val cfg = "\"client\" {\n\t# Catch exceptions.\n\t# [range: 1 ~ 64, default: 16]\n\tI:\"size\"=16\n\tB:\"catch\"=true\n\tS:names <\n\t\ta\n\t\tb\n\t >\n}\n"
        val c = ConfigDoc.parse(ConfigFormat.CFG, cfg).associateBy { it.id }
        val size = c.getValue("client/size")
        assertEquals(ValueType.INT, size.type); assertEquals(64.0, size.max); assertEquals("16", size.default); assertEquals("Catch exceptions.", size.comment)
        assertEquals(ValueType.BOOL, c.getValue("client/catch").type)
        assertEquals(ValueType.LIST, c.getValue("client/names").type)
        assertTrue("I:\"size\"=20" in ConfigDoc.set(ConfigFormat.CFG, cfg, size, "20"))
    }

    /** Every real config of the local test pack: readable, and writing each value back unchanged changes nothing. */
    @Test fun `round trip over a real pack`() {
        val dir = Path.of(System.getProperty("user.home"), "ModManager", "willy-brandtmeister", "config")
        if (!Files.isDirectory(dir)) return
        var files = 0; var options = 0
        Files.walk(dir).use { s -> s.filter { Files.isRegularFile(it) }.toList() }.forEach { f ->
            val format = ConfigFormat.of(f.fileName.toString())
            if (format == ConfigFormat.TEXT) return@forEach
            val text = Files.readString(f)
            val entries = ConfigDoc.parse(format, text)
            files++; options += entries.size
            // one real change per type: exactly that option differs afterwards, the rest stays as it was
            for (e in entries.distinctBy { it.type }) {
                val newValue = when (e.type) {
                    ValueType.BOOL -> if (e.raw.trim() == "true") "false" else "true"
                    ValueType.INT -> "7"; ValueType.FLOAT -> "0.5"; ValueType.STRING -> "changed \"value\""
                    else -> continue
                }
                val changed = ConfigDoc.set(format, text, e, newValue)
                val again = ConfigDoc.parse(format, changed)
                assertEquals(entries.size, again.size, "${f.fileName}: ${e.id}")
                for ((a, b) in entries.zip(again)) {
                    assertEquals(a.id, b.id, f.fileName.toString())
                    if (a.id == e.id) assertEquals(newValue, b.display, "${f.fileName}: ${e.id}")
                    else assertEquals(a.raw, b.raw, "${f.fileName}: ${b.id} changed while editing ${e.id}")
                }
            }
        }
        println("round trip: $files files, $options options")
    }
}
