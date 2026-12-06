package dev.visualpakku.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals

class SyncDiffTest {
    private class FakeFiles(val files: Map<String, String>) : InstanceFiles {
        override fun exists(relPath: String) = relPath in files
        override fun sha1(relPath: String) = files[relPath]
    }

    private fun mod(rel: String, group: String, sha: String) =
        DesiredFile(rel, group, group, SyncCategory.MOD, sha, FileSource.Remote("https://x/$rel", sha, null, 1))

    private fun cfg(rel: String, sha: String) =
        DesiredFile(rel, "config:$rel", rel, SyncCategory.CONFIG, sha, FileSource.Local(java.nio.file.Path.of("/tmp/$rel")))

    private fun managed(vararg e: Pair<String, Pair<String, String>>) =
        SyncManifest("p", e.associate { (path, gs) -> path to SyncManifest.ManagedFile(gs.first, gs.second) })

    private fun kinds(changes: List<SyncChange>) = changes.associate { it.relPath to it.kind }

    @Test
    fun `new, unchanged and adopted files`() {
        val changes = SyncDiff.compute(
            listOf(mod("mods/a.jar", "a", "1"), mod("mods/b.jar", "b", "2"), mod("mods/c.jar", "c", "3")),
            managed("mods/b.jar" to ("b" to "2")),
            FakeFiles(mapOf("mods/b.jar" to "2", "mods/c.jar" to "3")),
        )
        assertEquals(mapOf("mods/a.jar" to ChangeKind.NEW, "mods/b.jar" to ChangeKind.UNCHANGED, "mods/c.jar" to ChangeKind.UNCHANGED), kinds(changes))
    }

    @Test
    fun `renamed file of same project is an update of the old file`() {
        val changes = SyncDiff.compute(
            listOf(mod("mods/a-2.0.jar", "a", "new")),
            managed("mods/a-1.0.jar" to ("a" to "old")),
            FakeFiles(mapOf("mods/a-1.0.jar" to "old")),
        )
        val c = changes.single()
        assertEquals(ChangeKind.UPDATED, c.kind)
        assertEquals("mods/a-1.0.jar", c.oldRelPath)
    }

    @Test
    fun `managed files no longer in pack are removed, unmanaged files are ignored`() {
        val changes = SyncDiff.compute(
            emptyList(),
            managed("mods/gone.jar" to ("g" to "1")),
            FakeFiles(mapOf("mods/gone.jar" to "1", "mods/users-own.jar" to "9")),
        )
        assertEquals(mapOf("mods/gone.jar" to ChangeKind.REMOVED), kinds(changes))
    }

    @Test
    fun `different file at same path is overwritten`() {
        val changes = SyncDiff.compute(listOf(mod("mods/a.jar", "a", "1")), SyncManifest(), FakeFiles(mapOf("mods/a.jar" to "other")))
        assertEquals(ChangeKind.UPDATED, changes.single().kind)
    }

    @Test
    fun `configs the game rewrote are kept while the pack has nothing new for them`() {
        val changes = SyncDiff.compute(
            listOf(cfg("config/iris.properties", "pack1")),
            managed("config/iris.properties" to ("c" to "pack1")),
            // the game wrote a new timestamp comment: differs from what was synced, but the pack didn't change
            FakeFiles(mapOf("config/iris.properties" to "rewritten-by-the-game")),
        )
        assertEquals(mapOf("config/iris.properties" to ChangeKind.UNCHANGED), changes.associate { it.relPath to it.kind })
    }

    @Test
    fun `configs edited by the user become conflicts`() {
        val changes = SyncDiff.compute(
            listOf(cfg("config/edited.toml", "pack2"), cfg("config/untouched.toml", "pack2"), cfg("config/same.toml", "x")),
            managed("config/edited.toml" to ("c" to "pack1"), "config/untouched.toml" to ("c" to "pack1")),
            FakeFiles(mapOf("config/edited.toml" to "user", "config/untouched.toml" to "pack1", "config/same.toml" to "x")),
        )
        assertEquals(
            mapOf("config/edited.toml" to ChangeKind.CONFLICT, "config/untouched.toml" to ChangeKind.UPDATED, "config/same.toml" to ChangeKind.UNCHANGED),
            kinds(changes),
        )
    }

    @Test
    fun `manual downloads are reported unless the file is already there`() {
        val manual = DesiredFile("mods/blocked.jar", "b", "Blocked", SyncCategory.MOD, "1", FileSource.Manual("Blocked"))
        assertEquals(ChangeKind.MANUAL, SyncDiff.compute(listOf(manual), SyncManifest(), FakeFiles(emptyMap())).single().kind)
        assertEquals(ChangeKind.UNCHANGED, SyncDiff.compute(listOf(manual), SyncManifest(), FakeFiles(mapOf("mods/blocked.jar" to "?"))).single().kind)
    }

    @Test
    fun `a switched-off mod stays off and isn't downloaded again`() {
        val changes = SyncDiff.compute(
            listOf(mod("mods/a.jar", "a", "1")),
            managed("mods/a.jar" to ("a" to "1")),
            FakeFiles(mapOf("mods/a.jar.disabled" to "1")),
        )
        assertEquals(mapOf("mods/a.jar" to ChangeKind.UNCHANGED), kinds(changes))
    }
}
