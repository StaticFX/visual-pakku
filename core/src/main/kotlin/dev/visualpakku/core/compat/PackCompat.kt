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
        gameDir?.let { dev.visualpakku.core.local.SafePaths.inside(it, f.relPath) }?.takeIf { it.isRegularFile() }?.let { inInstance ->
            if (f.sha1 == null || sha1(inInstance) == f.sha1) return inInstance
        }
        return when (val s = f.source) {
            is FileSource.Local -> s.path.takeIf { it.exists() }
            is FileSource.Remote -> runCatching { cached(s.url, s.sha1) }.getOrNull()
            is FileSource.Manual -> null
        }
    }

    /**
     * What every jar of the pack declares, to check the pack as it is (not just its updates). Uses what
     * was read before (by SHA-1), then the linked instance's jars, then the cache; downloads the rest only
     * with [download]. Null when a jar can't be read: a missing provider would show up as a missing mod.
     */
    suspend fun packMods(packDir: Path, gameDir: Path?, download: Boolean, allowPartial: Boolean = false): List<PackMod>? = withContext(Dispatchers.IO) {
        val files = when (val r = dev.visualpakku.core.sync.PakkuDesiredState.clientFiles(packDir, null, includeServer = true)) {
            is Outcome.Ok -> r.value.filter { it.relPath.startsWith("mods/") && it.relPath.endsWith(".jar") }
            is Outcome.Failure -> return@withContext null
        }
        val stored = infoDir?.resolve(INFO_VERSION)
        val gate = Semaphore((Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
        val mods = coroutineScope {
            files.map { f ->
                async { gate.withPermit {
                    val known = safeSha(f.sha1)?.let { sha -> metaCache[sha] ?: stored?.resolve("$sha.json")?.takeIf { Files.exists(it) }
                        ?.let { runCatching { infoJson.decodeFromString<List<ModInfo>>(Files.readString(it)) }.getOrNull() } }
                    val info = known ?: run {
                        val jar = if (download) jarFor(f, gameDir) else localJarFor(f, gameDir)
                        jar?.let(::read)
                    }
                    info?.let { PackMod(f.group, f.label, it) }
                } }
            }.awaitAll()
        }
        if (mods.any { it == null } && !allowPartial) null else mods.filterNotNull()
    }

    /** What the jar at [url] declares (downloaded into the cache once). */
    suspend fun infoFor(url: String, sha1: String?): List<ModInfo>? = withContext(Dispatchers.IO) {
        runCatching { read(cached(url, sha1)) }.getOrNull()
    }

    /** Like [jarFor], without downloading: the instance's copy, a local file, or one cached before. */
    private fun localJarFor(f: DesiredFile, gameDir: Path?): Path? {
        gameDir?.let { dev.visualpakku.core.local.SafePaths.inside(it, f.relPath) }?.takeIf { it.isRegularFile() }?.let { inInstance ->
            if (f.sha1 == null || sha1(inInstance) == f.sha1) return inInstance
        }
        return when (val s = f.source) {
            is FileSource.Local -> s.path.takeIf { it.exists() }
            is FileSource.Remote -> safeSha(s.sha1)?.let { cacheDir.resolve("$it.jar") }?.takeIf { it.exists() }
            is FileSource.Manual -> null
        }
    }

    /** The file at [url] in the cache, downloaded when it isn't there yet. */
    private fun cached(url: String, claimedSha1: String?): Path {
        // the hash comes from the pack's lock file: a file name only if it really is one
        val sha1 = safeSha(claimedSha1)
        val name = (sha1 ?: hex(MessageDigest.getInstance("SHA-1").digest(url.toByteArray()))) + ".jar"
        val target = cacheDir.resolve(name)
        if (target.exists() && (sha1 == null || sha1(target) == sha1)) return target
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
            val sha = safeSha(f.sha1) ?: return@mapNotNull null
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
            val sha = safeSha(f.sha1) ?: return@mapNotNull null
            val stored = dir.resolve("$sha.json").takeIf { Files.exists(it) } ?: return@mapNotNull null
            runCatching { PackMod(f.group, f.label, infoJson.decodeFromString<List<ModInfo>>(Files.readString(stored))) }.getOrNull()
        }
    }

    /**
     * Every item and item tag in the pack: each mod jar's resources (read once per jar, kept by its
     * SHA-1 in [infoDir]) plus Minecraft's own jar for [mcVersion] (downloaded once). Jars are taken
     * from [gameDir] when they're there, else from the cache (downloaded if needed).
     */
    suspend fun itemIndex(packDir: Path, gameDir: Path?, mcVersion: String?): dev.visualpakku.core.studio.items.ItemIndex = withContext(Dispatchers.IO) {
        val files = (dev.visualpakku.core.sync.PakkuDesiredState.clientFiles(packDir, null, includeServer = true) as? Outcome.Ok)?.value.orEmpty()
            .filter { it.relPath.startsWith("mods/") && it.relPath.endsWith(".jar") }
        val gate = Semaphore(4)
        val mods = coroutineScope {
            files.map { f -> async { gate.withPermit { runCatching { itemsOf(f, gameDir) }.getOrNull() } } }.awaitAll().filterNotNull()
        }
        val vanilla = mcVersion?.let { v -> runCatching { vanillaItems(v) }.onFailure { dev.visualpakku.core.CoreLog.caught(it) }.getOrNull() }
        dev.visualpakku.core.studio.items.ItemIndex.of(mods + listOfNotNull(vanilla))
    }

    private fun itemsOf(f: DesiredFile, gameDir: Path?): dev.visualpakku.core.studio.items.JarItems? {
        val stored = safeSha(f.sha1)?.let { sha -> infoDir?.resolve(ITEMS_VERSION)?.resolve("$sha.json") }
        stored?.takeIf { Files.exists(it) }?.let { return runCatching { infoJson.decodeFromString<dev.visualpakku.core.studio.items.JarItems>(Files.readString(it)) }.getOrNull() }
        val jar = jarFor(f, gameDir) ?: return null
        return dev.visualpakku.core.studio.items.ItemIndex.read(jar).also { items ->
            stored?.let { runCatching { Files.createDirectories(it.parent); Files.writeString(it, infoJson.encodeToString(items)) } }
        }
    }

    @kotlinx.serialization.Serializable private data class VersionManifest(val versions: List<VersionRef>)
    @kotlinx.serialization.Serializable private data class VersionRef(val id: String, val url: String)
    @kotlinx.serialization.Serializable private data class VersionInfo(val downloads: Downloads)
    @kotlinx.serialization.Serializable private data class Downloads(val client: Download)
    @kotlinx.serialization.Serializable private data class Download(val url: String, val sha1: String)

    /** Minecraft's own items for [version], from its client jar (Mojang's piston-meta), read once and kept. */
    private suspend fun vanillaItems(version: String): dev.visualpakku.core.studio.items.JarItems {
        val stored = version.takeIf { MC_VERSION.matches(it) }?.let { infoDir?.resolve(ITEMS_VERSION)?.resolve("minecraft-$it.json") }
        stored?.takeIf { Files.exists(it) }?.let { return infoJson.decodeFromString(Files.readString(it)) }
        val manifest = dev.visualpakku.core.net.HttpJson.getJson<VersionManifest>("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        val ref = manifest.versions.firstOrNull { it.id == version } ?: error("Unknown Minecraft version $version")
        val client = dev.visualpakku.core.net.HttpJson.getJson<VersionInfo>(ref.url).downloads.client
        val items = dev.visualpakku.core.studio.items.ItemIndex.read(cached(client.url, client.sha1))
        stored?.let { runCatching { Files.createDirectories(it.parent); Files.writeString(it, infoJson.encodeToString(items)) } }
        return items
    }

    private companion object {
        val HEX40 = Regex("^[0-9a-fA-F]{40}$")
        val MC_VERSION = Regex("^[A-Za-z0-9._+-]{1,64}$")

        /** A SHA-1 from a lock file, used as a cache file name only if it is one (lowercase). */
        fun safeSha(s: String?): String? = s?.takeIf { HEX40.matches(it) }?.lowercase()

        const val ITEMS_VERSION = "items-v1"
        /** Bump when ModMetadata reads jars differently, so old stored results aren't used. */
        const val INFO_VERSION = "v1"
    }
}