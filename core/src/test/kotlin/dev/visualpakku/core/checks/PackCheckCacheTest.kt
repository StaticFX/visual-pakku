package dev.visualpakku.core.checks

import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The background checks' stored results: read back as written, stale once the pack changes or they're old. */
class PackCheckCacheTest {
    private val pack = PackId(Files.createTempDirectory("pack").toString())
    private var clock = 1_000_000L
    private val dir = Files.createTempDirectory("pack-checks")
    private val cache = PackCheckCache(dir) { clock }

    private val result = ResyncResult(listOf(
        ResyncFinding.LocalFileOnPlatform("resync:local:a", "Example Mod", "local:a", "example-1.0.jar",
            setOf(Platform.MODRINTH, Platform.CURSEFORGE), switchesTarget = true, byName = true, blocked = true),
        ResyncFinding.AlsoOnPlatform("also:b", "Other Mod", "b", Platform.CURSEFORGE, "Other Mod (CF)"),
    ), listOf("a note"))

    @Test fun `everything comes back as it was written`() {
        cache.writeSources(pack, PackCheckCache.Sources(clock, "fp1", result, mapOf("resync:local:a" to "{\"x\":1}")))
        cache.writeProblems(pack, PackCheckCache.Problems("fp1", 2, 5))
        cache.writeInstance(pack, PackCheckCache.Instance("fp1|inst", "My Instance", 3, 1))

        val e = PackCheckCache(dir) { clock }.read(pack)
        assertEquals(result, e.sources?.result)
        assertEquals(mapOf("resync:local:a" to "{\"x\":1}"), e.sources?.projects)
        assertEquals(PackCheckCache.Problems("fp1", 2, 5), e.problems)
        assertEquals(PackCheckCache.Instance("fp1|inst", "My Instance", 3, 1), e.instance)
    }

    @Test fun `stored sources are stale when the pack changed or they are too old`() {
        cache.writeSources(pack, PackCheckCache.Sources(clock, "fp1", result, emptyMap()))
        assertNotNull(cache.freshSources(pack, "fp1", maxAge = 60_000))
        assertNull(cache.freshSources(pack, "fp2", maxAge = 60_000), "another pack state")
        clock += 60_001
        assertNull(cache.freshSources(pack, "fp1", maxAge = 60_000), "too old")
    }

    @Test fun `a broken or old file is ignored, and clearing forgets everything`() {
        cache.writeProblems(pack, PackCheckCache.Problems("fp", 1, 0))
        val file = dir.listDirectoryEntries().single()
        file.writeText("{ not json")
        assertEquals(PackCheckCache.Entry(), cache.read(pack))
        file.writeText("""{"version": 0, "problems": {"fingerprint": "fp", "errors": 1, "warnings": 0}}""")
        assertEquals(PackCheckCache.Entry(), cache.read(pack), "an older format isn't read")
        cache.writeProblems(pack, PackCheckCache.Problems("fp", 1, 0))   // writing over a broken file works
        assertNotNull(cache.read(pack).problems)
        cache.clear()
        assertEquals(PackCheckCache.Entry(), cache.read(pack))
    }

    @Test fun `the fingerprint follows the lock file and the local files`() {
        val p = pack.path
        val lock = p.resolve("pakku-lock.json").also { it.writeText("{}") }
        val first = PackFingerprint.of(p)
        assertEquals(first, PackFingerprint.of(p), "nothing changed")
        lock.writeText("{ }"); Files.setLastModifiedTime(lock, FileTime.fromMillis(42))
        val second = PackFingerprint.of(p)
        assertNotEquals(first, second, "the lock file changed")
        p.resolve(".pakku/overrides/mods").createDirectories().resolve("extra.jar").writeText("jar")
        assertNotEquals(second, PackFingerprint.of(p), "a local file was added")
    }
}
