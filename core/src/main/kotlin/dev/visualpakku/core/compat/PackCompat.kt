package dev.visualpakku.core.compat

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.sync.DesiredFile
import dev.visualpakku.core.sync.FileSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile

/**
 * Gathers the jars of a pack and of its available updates and reads their metadata, for a
 * [CompatReport]. Pack jars come from the linked instance when it has the same file, else from
 * [cacheDir] (downloaded once). Update jars are downloaded into [cacheDir] too.
 */
class PackCompat(
    private val cacheDir: Path,
    /** Where what each jar declares is kept, by the jar's SHA-1 (null: only in memory). */
    private val infoDir: Path? = null,
) {
    private val infoJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build()
    private val metaCache = ConcurrentHashMap<String, List<ModInfo>>()

    suspend fun report(
        packDir: Path,
        gameDir: Path?,
        updates: List<AvailableUpdate>,
        manual: dev.visualpakku.core.curseforge.ManualDownloads? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Outcome<CompatReport> = withContext(Dispatchers.IO) {
        val files = when (val r = dev.visualpakku.core.sync.PakkuDesiredState.clientFiles(packDir, manual, includeServer = true)) {
            is Outcome.Ok -> r.value.filter { it.relPath.startsWith("mods/") && it.relPath.endsWith(".jar") }
            is Outcome.Failure -> return@withContext r
        }
        val total = files.size + updates.size
        var done = 0
        // hashing and reading jars is CPU work: a few at a time, so the UI keeps a core to draw on
        val gate = Semaphore((Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
        try {
            coroutineScope {
                val current = files.map { f ->
                    async { gate.withPermit {
                        val jar = jarFor(f, gameDir)
                        synchronized(this@PackCompat) { done++; onProgress(done, total) }
                        jar?.let { PackMod(f.group, f.label, read(it)) }
                    } }
                }
                val updated = updates.map { u ->
                    async { gate.withPermit {
                        val jar = u.newFileUrl?.let { url -> runCatching { cached(url, u.newFileSha1) }.getOrNull() }
                        synchronized(this@PackCompat) { done++; onProgress(done, total) }
                        jar?.let { u.projectId to PackMod(u.projectId, u.name, read(it)) }
                    } }
                }
                Outcome.Ok(CompatReport(current.awaitAll().filterNotNull(), updated.awaitAll().filterNotNull().toMap(), LoaderNeeds.packLoader(packDir)))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            dev.visualpakku.core.CoreLog.caught(e)
            Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
        }
    }

    /**
     * What [jar] declares. By its SHA-1 (itself remembered for unchanged files): from memory, else
     * from [infoDir], else read from the jar and kept in both. The same jar in several packs or
     * instances is read once, ever.
     */
    private fun read(jar: Path): List<ModInfo> {
        val sha = runCatching { sha1(jar) }.getOrNull() ?: return ModMetadata.read(jar)
        return metaCache.getOrPut(sha) {
            val stored = infoDir?.resolve(INFO_VERSION)?.resolve("$sha.json")
            stored?.takeIf { Files.exists(it) }?.let { f -> runCatching { infoJson.decodeFromString<List<ModInfo>>(Files.readString(f)) }.getOrNull() }
                ?: ModMetadata.read(jar).also { info ->
                    stored?.let { f -> runCatching { Files.createDirectories(f.parent); Files.writeString(f, infoJson.encodeToString(info)) } }
                }
        }
    }

    private fun jarFor(f: DesiredFile, gameDir: Path?): Path? {
        gameDir?.resolve(f.relPath)?.takeIf { it.isRegularFile() }?.let { inInstance ->
            if (f.sha1 == null || sha1(inInstance) == f.sha1) return inInstance
        }
        return when (val s = f.source) {
            is FileSource.Local -> s.path.takeIf { it.exists() }
            is FileSource.Remote -> runCatching { cached(s.url, s.sha1) }.getOrNull()
            is FileSource.Manual -> null
        }
    }

    /** The file at [url] in the cache, downloaded when it isn't there yet. */
    private fun cached(url: String, sha1: String?): Path {
        val name = (sha1 ?: hex(MessageDigest.getInstance("SHA-1").digest(url.toByteArray()))) + ".jar"
        val target = cacheDir.resolve(name)
        if (target.exists()) return target
        cacheDir.createDirectories()
        val tmp = Files.createTempFile(cacheDir, "dl", ".part")
        try {
            val req = HttpRequest.newBuilder(dev.visualpakku.core.net.Urls.toUri(url)).timeout(Duration.ofMinutes(3))
                .header("User-Agent", dev.visualpakku.core.pakku.PakkuBootstrap.USER_AGENT).GET().build()
            val res = http.send(req, HttpResponse.BodyHandlers.ofFile(tmp))
            if (res.statusCode() !in 200..299) throw IllegalStateException("HTTP ${res.statusCode()} for $url")
            if (sha1 != null && sha1(tmp) != sha1) throw IllegalStateException("Checksum mismatch for $url")
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return target
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun sha1(p: Path): String = dev.visualpakku.core.sync.Hashing.sha1(p)

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /**
     * The mod ids each project's jar declares (bundled mods included), from what's already stored:
     * the lock file knows each file's SHA-1, [infoDir] what that jar declares. Nothing is downloaded
     * or hashed; projects whose jar was never read are missing.
     */
    suspend fun knownModIds(packDir: Path): Map<String, Set<String>> = withContext(Dispatchers.IO) {
        val dir = infoDir?.resolve(INFO_VERSION) ?: return@withContext emptyMap()
        val files = (dev.visualpakku.core.sync.PakkuDesiredState.clientFiles(packDir, null, includeServer = true) as? Outcome.Ok)?.value.orEmpty()
        fun ids(list: List<ModInfo>): Set<String> = list.flatMap { listOf(it.id) + it.provides + ids(it.bundled) }.toSet()
        files.filter { it.relPath.startsWith("mods/") }.mapNotNull { f ->
            val sha = f.sha1 ?: return@mapNotNull null
            val stored = dir.resolve("$sha.json").takeIf { Files.exists(it) } ?: return@mapNotNull null
            runCatching { f.group to ids(infoJson.decodeFromString<List<ModInfo>>(Files.readString(stored))) }.getOrNull()
        }.toMap()
    }

    /**
     * The pack's mods as far as their jars were read before (nothing downloaded or hashed), for
     * checks that must be quick, like what they require of the loader version.
     */
    suspend fun storedMods(packDir: Path): List<PackMod> = withContext(Dispatchers.IO) {
        val dir = infoDir?.resolve(INFO_VERSION) ?: return@withContext emptyList()
        val files = (dev.visualpakku.core.sync.PakkuDesiredState.clientFiles(packDir, null, includeServer = true) as? Outcome.Ok)?.value.orEmpty()
        files.filter { it.relPath.startsWith("mods/") }.mapNotNull { f ->
            val sha = f.sha1 ?: return@mapNotNull null
            val stored = dir.resolve("$sha.json").takeIf { Files.exists(it) } ?: return@mapNotNull null
            runCatching { PackMod(f.group, f.label, infoJson.decodeFromString<List<ModInfo>>(Files.readString(stored))) }.getOrNull()
        }
    }

    private companion object {
        /** Bump when ModMetadata reads jars differently, so old stored results aren't used. */
        const val INFO_VERSION = "v1"
    }
}