package dev.visualpakku.core.sync

import dev.visualpakku.core.i18n.trn

import dev.visualpakku.core.i18n.tr

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.sync.Hashing.hex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import dev.visualpakku.core.local.SafePaths
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import kotlin.io.path.writeText
import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.compat.VersionRanges
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.launchers.InstanceLoader
import dev.visualpakku.core.launchers.LauncherControl
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.net.Urls
import dev.visualpakku.core.keybinds.KeybindSync

/**
 * Syncs a pack into a launcher instance in two steps: [plan] computes the diff (nothing is written),
 * [apply] executes a plan. Replaced and removed files are moved to `<gameDir>/.visualpakku/backup/<time>/`,
 * never deleted.
 */
class InstanceSyncer(
    /** Copies of CurseForge files the user downloaded in the browser (blocked for third parties). */
    val manual: ManualDownloads? = null,
    /** Launchers on this computer (running?) and whether Minecraft runs from an instance. */
    private val launchers: LauncherControl? = null,
    /** Pack id -> the keybinds to put into its instance after an update (the user's own, see KeybindSync). */
    private val keybinds: (packId: String) -> Map<String, String> = { emptyMap() },
) {
    private class Pending(val pack: PackSummary, val instance: GameInstance, val desired: List<DesiredFile>, val plan: SyncPlan)

    private val pending = ConcurrentHashMap<String, Pending>()
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL).build()

    /** [includeConfigs] false leaves config files out entirely: none are written, none removed. */
    suspend fun plan(pack: PackSummary, instance: GameInstance, includeConfigs: Boolean = true): Outcome<SyncPlan> = withContext(Dispatchers.IO) {
        val desired = when (val r = PakkuDesiredState.clientFiles(pack.id.path, manual)) {
            is Outcome.Ok -> r.value.filter { includeConfigs || it.category != SyncCategory.CONFIG }
            is Outcome.Failure -> return@withContext r
        }
        val manifest = readManifest(instance.gameDir).let { m ->
            // OS junk (.DS_Store) synced by older versions: forget it instead of offering to delete it
            val files = m.files.filterKeys { !PakkuDesiredState.isJunk(it.substringAfterLast('/')) }
            m.copy(files = if (includeConfigs) files else files.filterKeys { SyncDiff.categoryOf(it) != SyncCategory.CONFIG })
        }
        val files = DiskFiles(instance.gameDir)
        val changes = SyncDiff.compute(desired, manifest, files)

        val known = desired.map { it.relPath }.toSet() + manifest.files.keys
        val unmanaged = listOf("mods", "resourcepacks", "shaderpacks").flatMap { dir ->
            val d = instance.gameDir.resolve(dir)
            if (!d.isDirectory()) emptyList()
            else d.listDirectoryEntries().filter { it.isRegularFile() && !it.name.startsWith(".") }
                .map { "$dir/${it.name}" }.filter { it !in known }
        }.sorted()

        val warnings = buildList {
            val packMc = pack.mcVersions.firstOrNull()
            if (instance.mcVersion != null && packMc != null && instance.mcVersion != packMc)
                add(tr("The instance uses Minecraft ${instance.mcVersion}, the pack $packMc.", "Die Instanz nutzt Minecraft ${instance.mcVersion}, das Pack $packMc."))
            val packLoader = pack.loaders.firstOrNull()?.name
            if (instance.loader != null && packLoader != null && instance.loader != packLoader)
                add(Loader(instance.loader, "").displayName.let { inst ->
                    val pk = pack.loaders.first().displayName
                    tr("The instance uses $inst, the pack $pk.", "Die Instanz nutzt $inst, das Pack $pk.")
                })
            if (manifest.packId != null && manifest.packId != pack.id.value)
                add(tr("This instance was last updated from a different pack (${manifest.packId}).", "Diese Instanz wurde zuletzt aus einem anderen Pack aktualisiert (${manifest.packId})."))
            if (unmanaged.isNotEmpty())
                add(trn(unmanaged.size,
                    "1 file in the instance isn't part of the pack. It won't be touched.",
                    "${unmanaged.size} files in the instance aren't part of the pack. They won't be touched.",
                    "1 Datei in der Instanz gehört nicht zum Pack. Sie wird nicht angefasst.",
                    "${unmanaged.size} Dateien in der Instanz gehören nicht zum Pack. Sie werden nicht angefasst."))
        }

        val token = UUID.randomUUID().toString()
        val blocked = if (launchers?.gameRunning(instance) == true)
            tr("Minecraft is running from this instance. Close the game first, then compare again.", "Minecraft läuft gerade aus dieser Instanz. Erst das Spiel schließen, dann erneut vergleichen.")
        else null
        // These apps manage their own files: only a problem while they're open, which the UI checks live.
        val closeFirst = instance.launcher.takeIf { it in setOf(LauncherKind.MODRINTH_APP, LauncherKind.CURSEFORGE, LauncherKind.GDLAUNCHER) }
        val packLoader = pack.loaders.firstOrNull()
        val loader = packLoader?.takeIf { l ->
            l.version.isNotBlank() && instance.loader.equals(l.name, ignoreCase = true) && instance.loaderVersion != l.version
        }?.let { l ->
            LoaderSync(l.name, instance.loaderVersion, l.version, InstanceLoader.canSet(instance),
                downgrade = instance.loaderVersion != null && VersionRanges.compare(instance.loaderVersion, l.version) > 0)
        }
        val plan = SyncPlan(token, instance.name, changes, unmanaged, warnings, blocked, closeFirst, loader)
        pending[token] = Pending(pack, instance, desired, plan)
        Outcome.Ok(plan)
    }

    /**
     * Applies all NEW/UPDATED/REMOVED changes of the plan, plus the CONFLICTs listed in
     * [overwriteConflicts]. [onProgress] reports downloaded bytes.
     */
    suspend fun apply(
        token: String,
        overwriteConflicts: Set<String> = emptySet(),
        onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Outcome<SyncResult> = withContext(Dispatchers.IO) {
        val p = pending.remove(token) ?: return@withContext Outcome.Failure(CoreError.Stale(tr("This preview is outdated. Please compare again.", "Vorschau ist veraltet. Bitte neu vergleichen.")))
        val gameDir = p.instance.gameDir
        val backupDir = gameDir.resolve(".visualpakku/backup/" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")))
        val manifest = readManifest(gameDir).files.toMutableMap()
        val errors = mutableListOf<String>()
        var removed = 0
        var skipped = 0
        var backedUp = false

        // only ever inside the instance: the manifest lives there, and others can write it
        fun backup(rel: String) {
            val src = SafePaths.require(gameDir, rel)
            if (!src.exists(LinkOption.NOFOLLOW_LINKS)) return
            val dst = SafePaths.require(backupDir, rel)
            dst.parent.createDirectories()
            src.moveTo(dst, StandardCopyOption.REPLACE_EXISTING)
            backedUp = true
        }

        val toWrite = mutableListOf<SyncChange>()
        for (c in p.plan.changes) {
            when (c.kind) {
                ChangeKind.NEW -> toWrite += c
                ChangeKind.UPDATED -> toWrite += c
                ChangeKind.CONFLICT -> if (c.relPath in overwriteConflicts) toWrite += c else skipped++
                ChangeKind.REMOVED -> runCatching { backup(c.relPath); manifest.remove(c.relPath); removed++ }
                    .onFailure { errors += "${c.relPath}: ${it.message}" }
                ChangeKind.UNCHANGED -> c.desired?.let { d -> d.sha1?.let { manifest[d.relPath] = SyncManifest.ManagedFile(d.group, it) } }
                ChangeKind.MANUAL -> skipped++
            }
        }

        val total = toWrite.sumOf { (it.desired?.source as? FileSource.Remote)?.size ?: 0L }
        val done = AtomicLong()
        val limiter = Semaphore(6)
        val written = coroutineScope {
            toWrite.map { c ->
                async {
                    limiter.withPermit {
                        val d = c.desired ?: return@withPermit false
                        if (d.source is FileSource.Manual) return@withPermit false
                        var tmp: Path? = null
                        try {
                            val target = SafePaths.require(gameDir, d.relPath)
                            target.parent.createDirectories()
                            // a fresh file: a link planted at a fixed name would be written through
                            val part = Files.createTempFile(target.parent, ".${target.name}", ".visualpakku-part").also { tmp = it }
                            val sha1 = when (val s = d.source) {
                                is FileSource.Remote -> download(s, part) { n -> onProgress(done.addAndGet(n), total) }
                                is FileSource.Local -> { s.path.copyTo(part, overwrite = true); Hashing.sha1(part) }
                                is FileSource.Manual -> return@withPermit false
                            }
                            synchronized(this@InstanceSyncer) {
                                c.oldRelPath?.let { old -> backup(old); manifest.remove(old) }
                                if (target.exists(LinkOption.NOFOLLOW_LINKS)) backup(d.relPath)
                                part.moveTo(target, StandardCopyOption.REPLACE_EXISTING)
                                manifest[d.relPath] = SyncManifest.ManagedFile(d.group, sha1)
                            }
                            true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) { CoreLog.caught(e)
                            synchronized(errors) { errors += "${d.label}: ${e.message ?: e}" }
                            tmp?.deleteIfExists()
                            false
                        }
                    }
                }
            }.awaitAll().count { it }
        }

        writeManifest(gameDir, SyncManifest(p.pack.id.value, manifest))
        // the user's keybinds on top of whatever options.txt the pack brought; the manifest keeps the
        // pack's version, so the next comparison sees nothing new from the pack, not a conflict
        val keys = runCatching { keybinds(p.pack.id.value) }.getOrDefault(emptyMap()).takeIf { it.isNotEmpty() }?.let { binds ->
            runCatching { KeybindSync.apply(gameDir, binds, p.instance.loader, backupDir) }
                .onFailure { CoreLog.caught(it); errors += tr("Keybinds: ", "Tasten: ") + (it.message ?: it.toString()) }
                .getOrNull()?.also { if (it.wrote) backedUp = true }
        }
        // the launcher installs the loader version on its next start
        p.plan.loader?.takeIf { it.canSet }?.let { l ->
            (InstanceLoader.set(p.instance, l.loader, l.to) as? Outcome.Failure)?.let { errors += it.error.message }
        }
        Outcome.Ok(SyncResult(written, removed, skipped, backupDir.takeIf { backedUp }, errors, keys))
    }

    fun discard(token: String) { pending.remove(token) }

    /** Streams [source] into [target], verifying the hash. Returns the file's sha1. */
    private suspend fun download(source: FileSource.Remote, target: Path, onBytes: suspend (Long) -> Unit): String {
        val request = HttpRequest.newBuilder(Urls.toUri(source.url)).timeout(Duration.ofMinutes(5))
            .header("User-Agent", PakkuBootstrap.USER_AGENT).GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() !in 200..299) throw IllegalStateException("HTTP ${response.statusCode()}")
        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha512 = MessageDigest.getInstance("SHA-512")
        response.body().use { input ->
            DigestOutputStream(DigestOutputStream(target.outputStream(), sha1), sha512).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    onBytes(n.toLong())
                }
            }
        }
        val gotSha1 = sha1.digest().hex()
        val gotSha512 = sha512.digest().hex()
        if ((source.sha1 != null && source.sha1 != gotSha1) || (source.sha512 != null && source.sha512 != gotSha512)) {
            target.deleteIfExists()
            throw IllegalStateException(tr("Checksum mismatch (download corrupted)", "Prüfsumme stimmt nicht (Download beschädigt)"))
        }
        return gotSha1
    }

    private fun manifestPath(gameDir: Path) = gameDir.resolve(".visualpakku/sync.json")

    /**
     * What Visual Pakku put into the instance last time. The file lives in the instance, so others
     * (another launcher, a shared instance) may have written it: paths that don't stay inside the
     * instance are dropped, so a sync never moves or replaces anything outside it.
     */
    private fun readManifest(gameDir: Path): SyncManifest {
        val f = manifestPath(gameDir)
        if (!f.isRegularFile(LinkOption.NOFOLLOW_LINKS)) return SyncManifest()
        val m = runCatching { json.decodeFromString<SyncManifest>(f.readText()) }.getOrDefault(SyncManifest())
        return m.copy(files = m.files.filterKeys { SafePaths.isPlainRelative(it) && !SafePaths.touchesGit(it) && !it.startsWith(".visualpakku/") })
    }

    private fun writeManifest(gameDir: Path, manifest: SyncManifest) {
        SafePaths.writeAtomically(SafePaths.require(gameDir, ".visualpakku/sync.json"), json.encodeToString(manifest))
    }

    /** Files of the instance; a path that leaves it (or goes through a link) counts as missing. */
    private class DiskFiles(private val gameDir: Path) : InstanceFiles {
        private val cache = HashMap<String, String?>()
        override fun exists(relPath: String) = SafePaths.inside(gameDir, relPath)?.isRegularFile(LinkOption.NOFOLLOW_LINKS) == true
        override fun sha1(relPath: String) = cache.getOrPut(relPath) {
            SafePaths.inside(gameDir, relPath)?.takeIf { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) }?.let(Hashing::sha1)
        }
    }
}
