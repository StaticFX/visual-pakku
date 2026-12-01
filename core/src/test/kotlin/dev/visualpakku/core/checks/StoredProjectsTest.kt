package dev.visualpakku.core.checks

import dev.visualpakku.core.resync.PackResync
import kotlin.test.Test
import kotlin.test.assertEquals
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectType

/** A stored finding's platform project survives the trip through the cache, so linking it after a restart works. */
class StoredProjectsTest {
    @Test fun `projects behind findings go out and come back as JSON`() {
        val project = Project(type = ProjectType.MOD, slug = mutableMapOf("modrinth" to "example"),
            name = mutableMapOf("modrinth" to "Example"), id = mutableMapOf("modrinth" to "abc123"), files = mutableSetOf())
        val text = teksturepako.pakku.api.data.json.encodeToString(Project.serializer(), project)
        val resync = PackResync { false }
        resync.restore(mapOf("resync:x" to text, "resync:broken" to "{ nope"))
        val back = resync.projectsOf(listOf("resync:x", "resync:broken", "resync:missing"))
        assertEquals(setOf("resync:x"), back.keys, "a broken one is skipped")
        assertEquals(project, teksturepako.pakku.api.data.json.decodeFromString(Project.serializer(), back.getValue("resync:x")))
    }
}
