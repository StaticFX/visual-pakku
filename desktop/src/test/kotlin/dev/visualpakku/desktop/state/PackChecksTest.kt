package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.checks.PackCheckCache
import dev.visualpakku.core.library.ModUpdateCache
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** The library's background checks: one check per pack at a time, stored results used while fresh. */
class PackChecksTest {
    private val data = Files.createTempDirectory("checks")
    private val pack = PackId(Files.createTempDirectory("pack").toString())
    private val result = ResyncResult(listOf(ResyncFinding.AlsoOnPlatform("also:x", "Example", "x", Platform.MODRINTH, "Example")), emptyList())
    private var clock = 10_000_000L
    private var fingerprint = "fp1"
    private val analyses = AtomicInteger()
    private val updateChecks = AtomicInteger()
    private val gate = CompletableDeferred<Unit>()

    private fun checks() = PackChecks(PackCheckCache(data.resolve("pack-checks")) { clock }, ModUpdateCache(data.resolve("mod-updates")),
        analyzeSources = { analyses.incrementAndGet(); gate.await(); Outcome.Ok(result) },
        projectsOf = { emptyMap() }, restoreProjects = {},
        checkUpdatesNow = { updateChecks.incrementAndGet(); Outcome.Ok(emptyList()) }, autoCheckUpdates = { true },
        fingerprint = { fingerprint }, now = { clock }, pause = 0, startDelay = 0)

    @Test fun `opening a pack while its check runs joins that check`() = runBlocking {
        val c = checks()
        val first = c.sourcesFor(pack)
        val second = c.sourcesFor(pack)
        assertSame(first, second)
        gate.complete(Unit)
        assertEquals(result, second.await())
        assertEquals(1, analyses.get())
    }

    @Test fun `a fresh stored result is used, also after a restart, until the pack changes or it is old`() = runBlocking {
        gate.complete(Unit)
        checks().sourcesFor(pack).await()
        val restarted = checks()
        assertEquals(result, restarted.stored(pack), "shown right away")
        assertEquals(result, restarted.sourcesFor(pack).await())
        assertEquals(1, analyses.get(), "no second network check while fresh")
        fingerprint = "fp2"
        assertEquals(null, restarted.stored(pack), "about an older pack: not shown")
        restarted.sourcesFor(pack).await()
        assertEquals(2, analyses.get(), "the pack changed: checked again")
        clock += PackChecks.SOURCES_MAX_AGE_MS + 1
        restarted.sourcesFor(pack).await()
        assertEquals(3, analyses.get(), "too old: checked again")
    }

    @Test fun `the start-up round checks updates only when the last check is old`() = runBlocking {
        gate.complete(Unit)
        val c = checks()
        c.startAll(listOf(pack)); c.awaitSweep()
        assertEquals(1, updateChecks.get())
        c.startAll(listOf(pack)); c.awaitSweep()
        assertEquals(1, updateChecks.get(), "checked a moment ago")
        assertEquals(1, analyses.get(), "better sources too")
    }
}
