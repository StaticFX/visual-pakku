package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.changes.ProjectChangeKind
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PackHistoryTest {
    private val git = PackGit()
    private val me = PackGit.Identity("Tester", "tester@example.com")

    @Test
    fun `linear history stays in one lane`() {
        val rows = PackHistory.layout(listOf("c" to listOf("b"), "b" to listOf("a"), "a" to emptyList()))
        assertEquals(listOf(0, 0, 0), rows.map { it.lane })
        assertEquals(listOf("b"), rows[0].after)
        assertEquals(emptyList(), rows[2].after)
    }

    @Test
    fun `a merge opens a second lane that joins again`() {
        // m merges f into the main line; f and b both come from a
        val rows = PackHistory.layout(listOf(
            "m" to listOf("b", "f"),
            "f" to listOf("a"),
            "b" to listOf("a"),
            "a" to emptyList(),
        ))
        assertEquals(0, rows[0].lane)
        assertEquals(listOf("b", "f"), rows[0].after)
        assertEquals(1, rows[1].lane, "the merged branch gets its own lane")
        assertEquals(listOf("b", "a"), rows[1].after)
        assertEquals(0, rows[2].lane)
        assertEquals(listOf("a", "a"), rows[2].after)
        assertEquals(0, rows[3].lane)
        assertEquals(listOf("a", "a"), rows[3].before, "both lanes end in a")
        assertEquals(2, rows.maxOf { it.width })
    }

    private fun editLock(pack: Path, edit: (MutableList<JsonObject>) -> Unit) {
        val lock = pack.resolve("pakku-lock.json")
        val json = Json.parseToJsonElement(lock.readText()).jsonObject
        val projects = (json["projects"] as JsonArray).map { it as JsonObject }.toMutableList()
        edit(projects)
        lock.writeText(JsonObject(json + ("projects" to JsonArray(projects))).toString())
    }

    @Test
    fun `history knows what each commit did to the pack`() = runTest {
        val remote = Files.createTempDirectory("remote.git").also {
            org.eclipse.jgit.api.Git.init().setBare(true).setDirectory(it.toFile()).setInitialBranch("main").call().close()
        }.toUri().toString()
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, remote, "t", me).orFail()
        val total = (Json.parseToJsonElement(pack.resolve("pakku-lock.json").readText()).jsonObject["projects"] as JsonArray).size

        var removedName = ""
        editLock(pack) { removedName = ((it.first()["name"] as JsonObject).values.first() as JsonPrimitive).content; it.removeAt(0) }
        git.commit(pack, "Remove one", me).orFail()

        editLock(pack) { list ->
            val now = (list[0]["side"] as? JsonPrimitive)?.content
            list[0] = JsonObject(list[0] + ("side" to JsonPrimitive(if (now == "SERVER") "CLIENT" else "SERVER")))
        }
        pack.resolve("config").toFile().mkdirs(); pack.resolve("config/x.toml").writeText("a=1")
        git.commit(pack, "Client side + config\n\nWhy: it only renders things.", me).orFail()

        val h = git.history(pack).orFail()
        assertEquals(3, h.size)
        val (side, removed, first) = h
        assertEquals("Client side + config", side.subject)
        assertEquals("Why: it only renders things.", side.body)
        assertEquals(listOf(ProjectChangeKind.SIDE_CHANGED), side.changes.projects.map { it.kind })
        assertTrue("config/x.toml" in side.changes.otherFiles)
        assertEquals(listOf(ProjectChangeKind.REMOVED to removedName), removed.changes.projects.map { it.kind to it.name })
        assertEquals(total, first.changes.createdWith)
        assertTrue(removed.changes.projects.single().entryId != null, "changes carry the Pakku id to open the project")
        assertTrue(side.changes.projects.single().slug != null)
        assertTrue(side.isHead && "main" in side.branches)
        assertTrue(!side.pushed && !removed.pushed, "two local commits")
        assertTrue(first.pushed && "origin/main" in first.remoteBranches)
    }
}
