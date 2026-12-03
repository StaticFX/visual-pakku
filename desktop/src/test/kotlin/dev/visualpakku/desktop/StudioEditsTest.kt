package dev.visualpakku.desktop

import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.desktop.studio.StudioEdits
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.*

/** Studio writes module edits straight into the project; undo puts the files back, newest first. */
class StudioEditsTest {
    @Test fun `apply, merge quick repeats, undo`() {
        val dir = Files.createTempDirectory("project")
        val pakku = "{\n    \"name\": \"P\"\n}\n"
        dir.resolve("pakku.json").writeText(pakku)
        dir.resolve("options.txt").writeText("renderDistance:8\n")
        val edits = StudioEdits(dir)

        edits.apply(Change.EditFiles("defaults", "Defaults", mapOf("options.txt" to "renderDistance:12\n")))
        edits.apply(Change.EditFiles("defaults", "Defaults", mapOf("options.txt" to "renderDistance:16\n")))
        assertEquals(1, edits.history.size, "the same edit again right away is one step")
        edits.apply(Change.EditFiles("kubejs", "Recipes", mapOf("kubejs/server_scripts/a.js" to "// a"), overrides = mapOf("kubejs" to OverrideScope.COMMON)))
        assertEquals(2, edits.history.size)
        assertTrue("kubejs" in dir.resolve("pakku.json").readText())
        edits.apply(Change.EditFiles("kubejs", "Recipes", mapOf("kubejs/server_scripts/a.js" to "// a")))
        assertEquals(2, edits.history.size, "nothing changed: no undo step")

        assertEquals("Recipes", edits.undo())
        assertFalse(dir.resolve("kubejs/server_scripts/a.js").exists())
        assertEquals(pakku, dir.resolve("pakku.json").readText())
        assertEquals("Defaults", edits.undo())
        assertEquals("renderDistance:8\n", dir.resolve("options.txt").readText(), "back to before the first of the merged edits")
        assertNull(edits.undo())
    }
}
