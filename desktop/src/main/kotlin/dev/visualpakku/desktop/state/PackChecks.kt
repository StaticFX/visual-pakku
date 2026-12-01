package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.checks.PackCheckCache
import dev.visualpakku.core.checks.PackFingerprint
import dev.visualpakku.core.library.ModUpdateCache
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.resync.ResyncResult
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The checks a pack gets when it opens (better sources, updates, mod info, problems, the linked
 * instance), run for every pack of the library right after the start: one pack at a time, the most
 * recently opened first, off the UI thread. Results are stored ([PackCheckCache], [ModUpdateCache]),
 * so opening a pack shows them at once; a pack that opens while its check runs gets that same check.
 */
class PackChecks(
    private val cache: PackCheckCache,
    private val updateCache: ModUpdateCache,
    /** Better sources for a pack (network). Never run twice at once: it keeps state between steps. */
    private val analyzeSources: suspend (PackId) -> Outcome<ResyncResult>,
    /** The platform projects behind findings: kept with a stored result, put back when it's read. */
    private val projectsOf: (Collection<String>) -> Map<String, String>,
    private val restoreProjects: (Map<String, String>) -> Unit,
    private val checkUpdatesNow: suspend (PackId) -> Outcome<List<AvailableUpdate>>,
    private val autoCheckUpdates: () -> Boolean,
    /** The local rest: mod info and icons, problems, the linked instance (each stores its own summary). */
    private val warm: suspend (PackId) -> Unit = {},
    private val fingerprint: (PackId) -> String = { PackFingerprint.of(it.path) },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis,
    /** Pause between two packs, so the start of the app (and the APIs) get room. */
    private val pause: Long = 1_500,
    private val startDelay: Long = STARTUP_DELAY_MS,
) {
    private val sourceJobs = ConcurrentHashMap<PackId, Deferred<ResyncResult?>>()
    private val updateJobs = ConcurrentHashMap<PackId, Deferred<Outcome<List<AvailableUpdate>>>>()
    private val sourcesMutex = Mutex()
    private var sweep: Job? = null

    /** Better sources per pack, as far as known (stored or just checked) for the pack as it is now. */
    private val _sources = MutableStateFlow<Map<PackId, ResyncResult>>(emptyMap())
    val sources: StateFlow<Map<PackId, ResyncResult>> = _sources.asStateFlow()

    /** Bumped whenever a stored result changes (update counts, summaries), for the library to read again. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()
    fun changed() = _version.update { it + 1 }

    /** The stored results were cleared (Settings › Storage): nothing is shown until the next check. */
    fun forget() { cache.clear(); _sources.value = emptyMap(); changed() }

    /**
     * The stored better sources of [id], if they are about the pack as it is now (any age: shown
     * right away, a newer check replaces them). Reads files: not on the UI thread.
     */
    fun stored(id: PackId): ResyncResult? {
        val s = cache.read(id).sources ?: return null
        if (s.fingerprint != fingerprint(id)) return null
        restoreProjects(s.projects)
        _sources.update { it + (id to s.result) }
        return s.result
    }

    /**
     * Better sources for [id]: the stored ones while they're fresh (same pack, younger than
     * [SOURCES_MAX_AGE_MS]), else the running check, else a new one.
     */
    fun sourcesFor(id: PackId, force: Boolean = false): Deferred<ResyncResult?> {
        sourceJobs[id]?.takeIf { it.isActive }?.let { return it }
        return scope.async {
            val fp = fingerprint(id)
            if (!force) cache.freshSources(id, fp, SOURCES_MAX_AGE_MS)?.let { s ->
                restoreProjects(s.projects); _sources.update { it + (id to s.result) }; return@async s.result
            }
            val r = sourcesMutex.withLock { analyzeSources(id) }
            val result = (r as? Outcome.Ok)?.value ?: return@async null
            cache.writeSources(id, PackCheckCache.Sources(now(), fp, result, projectsOf(result.findings.map { it.key })))
            _sources.update { it + (id to result) }
            changed()
            result
        }.also { job -> sourceJobs[id] = job; job.invokeOnCompletion { sourceJobs.remove(id, job) } }
    }

    /** An update check for [id]; the one that's already running if there is one. The result is stored. */
    fun updatesFor(id: PackId): Deferred<Outcome<List<AvailableUpdate>>> {
        updateJobs[id]?.takeIf { it.isActive }?.let { return it }
        return scope.async {
            checkUpdatesNow(id).also { r ->
                if (r is Outcome.Ok) { updateCache.write(id, ModUpdateCache.Entry(now(), r.value)); changed() }
            }
        }.also { job -> updateJobs[id] = job; job.invokeOnCompletion { updateJobs.remove(id, job) } }
    }

    /** The update check that is running for [id] right now, if any. */
    fun runningUpdates(id: PackId): Deferred<Outcome<List<AvailableUpdate>>>? = updateJobs[id]?.takeIf { it.isActive }

    /**
     * Checks every pack in [packs] (most recently opened first), one after the other: what's
     * stored is shown first; the network is only asked when that's old.
     */
    fun startAll(packs: List<PackId>) {
        sweep?.cancel()
        sweep = scope.launch {
            // shown before anything is asked anew
            packs.forEach { id -> runCatching { stored(id) } }
            changed()
            delay(startDelay)
            for (id in packs) {
                try {
                    runCatching { warm(id) }.onFailure { if (it is CancellationException) throw it }
                    sourcesFor(id).await()
                    val age = updateCache.read(id)?.let { now() - it.checkedAt }
                    if (autoCheckUpdates() && (age == null || age > AUTO_CHECK_AFTER_MS)) updatesFor(id).await()
                } catch (e: CancellationException) { throw e } catch (_: Throwable) { /* the next pack */ }
                delay(pause)
            }
        }
    }

    /** Waits for the whole round (tests). */
    suspend fun awaitSweep() { sweep?.join() }

    companion object {
        /** Better sources are asked again after this, even when the pack didn't change (projects appear on platforms). */
        const val SOURCES_MAX_AGE_MS = 30L * 60 * 1000
        /** The window's first frames and the opened pack go first. */
        const val STARTUP_DELAY_MS = 3_000L
    }
}
