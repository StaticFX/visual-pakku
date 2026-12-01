package dev.visualpakku.core.share

import dev.visualpakku.core.i18n.tr
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A jar or zip an upload would put online, and what it states about sharing. */
data class SharedFile(
    /** Path in the pack, e.g. ".pakku/overrides/mods/examplemod-1.0.jar". */
    val path: String,
    val sha1: String,
    val sharing: Sharing,
) {
    val name: String get() = path.substringAfterLast('/')
}

enum class Visibility { PUBLIC, PRIVATE, UNKNOWN }

/** Whether a repository is public; [why] says why it's [Visibility.UNKNOWN]. */
data class RepoVisibility(val visibility: Visibility, val why: String? = null)

enum class UploadDecision {
    /** Nothing that states it can't be shared: upload. */
    ALLOW,
    /** Private repository: the user confirms they have the right to share these files. */
    ASK,
    /** Public, or not known to be private: not uploaded. */
    BLOCK,
}

object UploadPolicy {
    /** Not known to be private counts as public. */
    fun decide(visibility: Visibility, files: List<SharedFile>, acknowledged: Boolean): UploadDecision {
        if (files.none { it.sharing is Sharing.NotShareable }) return UploadDecision.ALLOW
        return when (visibility) {
            Visibility.PRIVATE -> if (acknowledged) UploadDecision.ALLOW else UploadDecision.ASK
            Visibility.PUBLIC, Visibility.UNKNOWN -> UploadDecision.BLOCK
        }
    }

    /** "github.com/owner/name" for https and SSH addresses alike, so one repo is one key. */
    fun repoKey(url: String): String {
        val u = url.trim().removeSuffix("/").removeSuffix(".git")
        val ssh = Regex("^[^@/]+@([^:/]+):(.+)$").find(u)
        val (host, path) = ssh?.let { it.groupValues[1] to it.groupValues[2] }
            ?: u.substringAfter("://").substringAfter('@').let { it.substringBefore('/') to it.substringAfter('/', "") }
        return (host.substringBefore(':') + "/" + path.trimStart('/')).lowercase()
    }
}

/**
 * The user's confirmations that they have the right to share not-shareable files with everyone who
 * can open a private repository: one record per confirmation (when, which repo, which files), kept
 * in the app's data folder. A confirmation covers exactly those files: a new one asks again.
 */
class ShareAcknowledgements(private val file: Path, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Record(val at: Long, val repo: String, val files: List<FileRef>)
    @Serializable data class FileRef(val name: String, val sha1: String)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    fun records(): List<Record> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        runCatching { file.readLines() }.getOrDefault(emptyList())
            .mapNotNull { line -> runCatching { json.decodeFromString(Record.serializer(), line) }.getOrNull() }
    }

    /** Every not-shareable one of [files] was confirmed for [repoUrl] before. */
    fun covers(repoUrl: String, files: List<SharedFile>): Boolean {
        val key = UploadPolicy.repoKey(repoUrl)
        val confirmed = records().filter { it.repo == key }.flatMap { r -> r.files.map { it.sha1 } }.toSet()
        return files.filter { it.sharing is Sharing.NotShareable }.all { it.sha1 in confirmed }
    }

    fun record(repoUrl: String, files: List<SharedFile>) = synchronized(lock) {
        val r = Record(now(), UploadPolicy.repoKey(repoUrl), files.filter { it.sharing is Sharing.NotShareable }.map { FileRef(it.name, it.sha1) })
        file.parent?.createDirectories()
        Files.writeString(file, json.encodeToString(Record.serializer(), r) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        Unit
    }
}

/**
 * Runs before every upload (main server and mirrors): asks whether the repository is public, and
 * when files that state they can't be shared would go online, asks the user ([pending]) and waits
 * for the answer. Public or unknown: not uploaded, unless the files stay on this computer. Private:
 * only after the user confirmed they have the right to share them.
 */
class UploadGuard(
    private val visibilityOf: suspend (repoUrl: String) -> RepoVisibility,
    val acknowledgements: ShareAcknowledgements,
) {
    sealed interface Answer {
        /** Stop; look for those files on Modrinth / CurseForge. */
        data object LinkSources : Answer
        /** Keep them out of the repository (in .gitignore), upload the rest. */
        data object KeepLocal : Answer
        /** Private repository: the user confirmed they have the right to share them. */
        data object Confirm : Answer
        data object Cancel : Answer
    }

    data class Request(
        val pack: Path, val repoUrl: String, val visibility: RepoVisibility, val decision: UploadDecision,
        /** The files that state they can't be shared. */
        val files: List<SharedFile>,
        val answer: CompletableDeferred<Answer> = CompletableDeferred(),
    ) {
        val repoName: String get() = UploadPolicy.repoKey(repoUrl).substringAfter('/')
    }

    private val _pending = MutableStateFlow<Request?>(null)
    /** The question the UI shows; answered with [answer]. */
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    /** "Link to a source" was picked for these files (pack folder, paths in it); the UI opens the sources. */
    private val _linkRequest = MutableStateFlow<Pair<Path, List<String>>?>(null)
    val linkRequest: StateFlow<Pair<Path, List<String>>?> = _linkRequest.asStateFlow()
    fun linkHandled() { _linkRequest.value = null }

    fun answer(a: Answer) { _pending.value?.answer?.complete(a) }

    /**
     * Null: go on with the upload. [Answer.KeepLocal]: the caller takes the files out, then goes on.
     * Anything else: the upload stops ([stopMessage]).
     */
    suspend fun review(pack: Path, repoUrl: String, files: List<SharedFile>): Answer? {
        val blocked = files.filter { it.sharing is Sharing.NotShareable }
        if (blocked.isEmpty()) return null
        val vis = visibilityOf(repoUrl)
        val decision = UploadPolicy.decide(vis.visibility, blocked, acknowledgements.covers(repoUrl, blocked))
        if (decision == UploadDecision.ALLOW) return null
        val request = Request(pack, repoUrl, vis, decision, blocked)
        _pending.value = request
        val a = try { request.answer.await() } finally { _pending.compareAndSet(request, null) }
        return when (a) {
            Answer.Confirm -> if (decision == UploadDecision.ASK) { acknowledgements.record(repoUrl, blocked); null } else Answer.Cancel
            Answer.LinkSources -> { _linkRequest.value = pack to blocked.map { it.path }; a }
            else -> a
        }
    }

    companion object {
        fun stopMessage(a: Answer): String = when (a) {
            Answer.LinkSources -> tr("Nothing was uploaded. Link those files to a source first.", "Nichts wurde hochgeladen. Verknüpfe diese Dateien zuerst mit einer Quelle.")
            else -> tr("Nothing was uploaded.", "Nichts wurde hochgeladen.")
        }
    }
}
