package dev.visualpakku.core.checks

import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * What changes when the pack changes: its lock file, its config and its local files (name, size,
 * time). A result stored with another fingerprint is about an older pack.
 */
object PackFingerprint {
    fun of(packDir: Path): String {
        fun stamp(p: Path) = if (p.isRegularFile()) "${Files.size(p)}@${p.getLastModifiedTime().toMillis()}" else "-"
        val locals = runCatching { LocalFiles.scan(packDir) }.getOrDefault(emptyList()).sortedBy { it.id }
            .joinToString(",") { e -> e.id + "=" + (LocalFiles.pathOf(packDir, e.id)?.let(::stamp) ?: "-") }
        val raw = stamp(packDir.resolve("pakku-lock.json")) + "|" + stamp(packDir.resolve("pakku.json")) + "|" + locals
        return MessageDigest.getInstance("SHA-1").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/**
 * The background checks' results per pack, kept in the app's data folder (one file per pack), so a
 * pack shows them right away, also after a restart. Each result carries the pack's [PackFingerprint]
 * at the time: a changed pack makes it stale. A broken or old file is ignored.
 */
class PackCheckCache(private val dir: Path, private val now: () -> Long = System::currentTimeMillis) {
    /** Better sources, with the platform projects behind them (linking a cached finding needs them). */
    data class Sources(val checkedAt: Long, val fingerprint: String, val result: ResyncResult, val projects: Map<String, String>)
    /** The pack's problems, counted (the list itself is worked out again when the pack opens; it's quick). */
    data class Problems(val fingerprint: String, val errors: Int, val warnings: Int)
    /** The linked instance compared with the pack: what it's missing and what's only in it. */
    data class Instance(val fingerprint: String, val name: String, val pending: Int, val onlyInGame: Int)

    data class Entry(val sources: Sources? = null, val problems: Problems? = null, val instance: Instance? = null)

    @Serializable private data class Stored(
        val version: Int = 0,
        val sources: StoredSources? = null,
        val problems: StoredProblems? = null,
        val instance: StoredInstance? = null,
    )
    @Serializable private data class StoredSources(
        @SerialName("checked_at") val checkedAt: Long, val fingerprint: String,
        val findings: List<StoredFinding>, val notes: List<String> = emptyList(),
        val projects: Map<String, String> = emptyMap(),
    )
    @Serializable private data class StoredFinding(
        val kind: String, val key: String, val name: String,
        @SerialName("local_id") val localId: String? = null, @SerialName("file_name") val fileName: String? = null,
        val platforms: List<String> = emptyList(), @SerialName("switches_target") val switchesTarget: Boolean = false,
        @SerialName("by_name") val byName: Boolean = false, val blocked: Boolean = false,
        @SerialName("project_id") val projectId: String? = null, val platform: String? = null,
        @SerialName("found_name") val foundName: String? = null,
        @SerialName("exact_file") val exactFile: Boolean = false,
    )
    @Serializable private data class StoredProblems(val fingerprint: String, val errors: Int, val warnings: Int)
    @Serializable private data class StoredInstance(val fingerprint: String, val name: String, val pending: Int, @SerialName("only_in_game") val onlyInGame: Int)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private fun file(pack: PackId): Path {
        val hash = MessageDigest.getInstance("SHA-1").digest(pack.value.toByteArray()).joinToString("") { "%02x".format(it) }
        return dir.resolve("$hash.json")
    }

    fun read(pack: PackId): Entry = synchronized(lock) { readStored(pack)?.let(::toEntry) ?: Entry() }

    /** The stored better sources, if they're about the pack as it is ([fingerprint]) and younger than [maxAge]. */
    fun freshSources(pack: PackId, fingerprint: String, maxAge: Long): Sources? =
        read(pack).sources?.takeIf { isFresh(it.checkedAt, it.fingerprint, fingerprint, maxAge) }

    fun isFresh(checkedAt: Long, storedFingerprint: String, fingerprint: String, maxAge: Long): Boolean =
        storedFingerprint == fingerprint && now() - checkedAt in 0..maxAge

    fun writeSources(pack: PackId, s: Sources) = update(pack) { it.copy(sources = StoredSources(s.checkedAt, s.fingerprint,
        s.result.findings.map(::store), s.result.notes,
        s.projects)) }

    fun writeProblems(pack: PackId, p: Problems) = update(pack) { it.copy(problems = StoredProblems(p.fingerprint, p.errors, p.warnings)) }

    fun writeInstance(pack: PackId, i: Instance?) = update(pack) { it.copy(instance = i?.let { x -> StoredInstance(x.fingerprint, x.name, x.pending, x.onlyInGame) }) }

    /** Forgets everything (the cache folder is cleared from the settings). */
    fun clear() = synchronized(lock) { runCatching { if (dir.exists()) Files.list(dir).use { s -> s.forEach { Files.deleteIfExists(it) } } } }

    private fun update(pack: PackId, change: (Stored) -> Stored) = synchronized(lock) {
        runCatching {
            dir.createDirectories()
            val next = change(readStored(pack) ?: Stored(VERSION)).copy(version = VERSION)
            val target = file(pack)
            val tmp = target.resolveSibling(target.fileName.toString() + ".tmp")
            tmp.writeText(json.encodeToString(Stored.serializer(), next))
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        }
        Unit
    }

    private fun readStored(pack: PackId): Stored? = runCatching {
        val f = file(pack)
        if (!f.exists()) return null
        json.decodeFromString(Stored.serializer(), f.readText()).takeIf { it.version == VERSION }
    }.getOrNull()

    private fun toEntry(s: Stored) = Entry(
        sources = s.sources?.let { src -> runCatching {
            Sources(src.checkedAt, src.fingerprint, ResyncResult(src.findings.mapNotNull(::load), src.notes),
                src.projects)
        }.getOrNull() },
        problems = s.problems?.let { Problems(it.fingerprint, it.errors, it.warnings) },
        instance = s.instance?.let { Instance(it.fingerprint, it.name, it.pending, it.onlyInGame) },
    )

    private fun store(f: ResyncFinding) = when (f) {
        is ResyncFinding.LocalFileOnPlatform -> StoredFinding("local", f.key, f.name, localId = f.localId, fileName = f.fileName,
            platforms = f.platforms.map { it.name }, switchesTarget = f.switchesTarget, byName = f.byName, blocked = f.blocked)
        is ResyncFinding.AlsoOnPlatform -> StoredFinding("also", f.key, f.name, projectId = f.projectId, platform = f.platform.name, foundName = f.foundName, exactFile = f.exactFile)
    }

    private fun load(s: StoredFinding): ResyncFinding? = runCatching {
        when (s.kind) {
            "local" -> ResyncFinding.LocalFileOnPlatform(s.key, s.name, s.localId!!, s.fileName!!,
                s.platforms.map { Platform.valueOf(it) }.toSet(), s.switchesTarget, s.byName, s.blocked)
            "also" -> ResyncFinding.AlsoOnPlatform(s.key, s.name, s.projectId!!, Platform.valueOf(s.platform!!), s.foundName!!, s.exactFile)
            else -> null
        }
    }.getOrNull()

    private companion object { const val VERSION = 1 }
}
