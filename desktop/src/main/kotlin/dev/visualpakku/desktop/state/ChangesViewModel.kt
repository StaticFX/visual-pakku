package dev.visualpakku.desktop.state

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.changes.ChangesetRunner
import dev.visualpakku.core.changes.StagedChangeset
import dev.visualpakku.core.changes.Step
import dev.visualpakku.core.git.GitStatus
import dev.visualpakku.core.git.PackGit
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.changes.ChangeStore
import dev.visualpakku.core.git.GitProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the UI shows as "pending" for a pack, derived from its cart. */
data class Pending(
    val sides: Map<String, Side> = emptyMap(),
    val removed: Set<String> = emptySet(),
    val updating: Set<String> = emptySet(),
    val pins: Map<String, Boolean> = emptyMap(),
    val addedSlugs: Set<String> = emptySet(),
    /** Local files / projects with a staged "link to platform" (resync). */
    val linking: Set<String> = emptySet(),
    /** Projects involved in problems the staged changes would introduce. */
    val problemIds: Set<String> = emptySet(),
) {
    fun isPending(projectId: String) = projectId in sides || projectId in removed || projectId in updating || projectId in pins
}

sealed interface ReviewState {
    data object Closed : ReviewState
    data class Staging(val steps: List<Step>) : ReviewState
    data class Ready(val staged: StagedChangeset) : ReviewState
    data class Applying(val staged: StagedChangeset, val steps: List<Step>) : ReviewState
    data class Done(val staged: StagedChangeset, val git: GitStatus?, val commitMessage: String, val committing: String? = null, val committed: Boolean = false, val pushed: Boolean = false,
                    /** Saved, but the upload was rejected: there are newer versions online. */
                    val uploadRejected: Boolean = false) : ReviewState
    data class Failed(val message: String, val steps: List<Step>) : ReviewState
}

/**
 * The cart: every modification of a pack is collected here first, reviewed as an exact diff
 * (dry run on a sandbox copy), then applied in one go and optionally committed and pushed.
 */
class ChangesViewModel(
    private val runner: ChangesetRunner,
    private val git: PackGit,
    private val account: GitHubAccount,
    private val events: AppEvents,
    /** Where the change lists are kept between starts (null: only in memory). */
    private val store: ChangeStore? = null,
    /** Reload the pack after changes were written. */
    private val onApplied: (PackId) -> Unit,
) : ViewModel() {
    private val _changes = MutableStateFlow<Map<PackId, List<Change>>>(
        store?.load()?.mapKeys { (dir, _) -> PackId.of(dir) }.orEmpty())
    val changes: StateFlow<Map<PackId, List<Change>>> = _changes.asStateFlow()

    init {
        // every change of a list goes to disk, so nothing staged is lost on quit
        store?.let { s ->
            scope.launch {
                _changes.collect { all ->
                    withContext(Dispatchers.IO) { s.save(all.mapKeys { it.key.path }) }
                }
            }
        }
    }

    private val _review = MutableStateFlow<ReviewState>(ReviewState.Closed)
    val review: StateFlow<ReviewState> = _review.asStateFlow()
    private var reviewPack: PackId? = null

    fun of(pack: PackId?): List<Change> = pack?.let { _changes.value[it] }.orEmpty()

    /** A change held back because its pack is still locked to the modpack it's based on. */
    data class Held(val pack: PackId, val change: Change)
    private val _held = MutableStateFlow<Held?>(null)
    val held: StateFlow<Held?> = _held.asStateFlow()

    /**
     * Whether changes to a pack wait for the user to confirm customizing it (a pack based on a modpack,
     * unchanged so far). The modpack's own updates and the pack's name/version are never held.
     */
    var isLocked: (PackId) -> Boolean = { false }

    /** Adds [change], replacing an earlier change with the same key (e.g. a second side toggle). */
    fun add(pack: PackId, change: Change) {
        if (change !is Change.UpdateBase && change !is Change.EditInfo && isLocked(pack)) { _held.value = Held(pack, change); return }
        addNow(pack, change)
    }

    /** The user confirmed customizing: the held change goes in after all. */
    fun releaseHeld() { _held.value?.let { addNow(it.pack, it.change) }; _held.value = null }

    fun dropHeld() { _held.value = null }

    private fun addNow(pack: PackId, change: Change) = _changes.update { all ->
        var list = all[pack].orEmpty().filterNot { it.key == change.key }
        // one owner per file: a newer edit of a path takes it out of other staged edits
        val paths = pathsOf(change)
        if (paths.isNotEmpty()) list = list.mapNotNull { c ->
            when (c) {
                is Change.EditConfig -> c.takeUnless { it.relPath in paths }
                is Change.EditFiles -> c.copy(files = c.files - paths).takeIf { it.files.isNotEmpty() }
                else -> c
            }
        }
        // Removing a project makes other staged edits of it pointless.
        if (change is Change.Remove) list = list.filterNot { it.projectId in change.ids }
        all + (pack to list + change)
    }

    private fun pathsOf(c: Change): Set<String> = when (c) {
        is Change.EditConfig -> setOf(c.relPath)
        is Change.EditFiles -> c.files.keys
        else -> emptySet()
    }

    /**
     * A pack file's text as it will be after the planned changes: the latest staged edit of it, else
     * what's on disk. Null: the file doesn't exist (or a staged change deletes it).
     */
    fun effectiveText(pack: PackId, rel: String): String? {
        for (c in of(pack).asReversed()) when (c) {
            is Change.EditConfig -> if (c.relPath == rel) return c.text
            is Change.EditFiles -> if (rel in c.files) return c.files[rel]
            else -> Unit
        }
        // only the pack's own file: not through a link to somewhere else
        val f = dev.visualpakku.core.local.SafePaths.inside(pack.path, rel) ?: return null
        return if (java.nio.file.Files.isRegularFile(f, java.nio.file.LinkOption.NOFOLLOW_LINKS)) runCatching { java.nio.file.Files.readString(f) }.getOrNull() else null
    }

    fun remove(pack: PackId, key: String) = _changes.update { all -> all + (pack to all[pack].orEmpty().filterNot { it.key == key }) }
    fun clear(pack: PackId) = _changes.update { it - pack }
    fun has(pack: PackId, key: String) = of(pack).any { it.key == key }

    fun pending(pack: PackId?): Pending {
        val list = of(pack)
        return Pending(
            sides = list.filterIsInstance<Change.SetSide>().associate { it.projectId to it.side },
            removed = list.filterIsInstance<Change.Remove>().flatMap { it.ids }.toSet(),
            updating = list.filterIsInstance<Change.Update>().map { it.projectId }.toSet(),
            pins = list.filterIsInstance<Change.Pin>().associate { it.projectId to it.pinned },
            addedSlugs = list.filterIsInstance<Change.Add>().flatMap { it.hit.slugs.values }.map { it.lowercase() }.toSet(),
            linking = list.filterIsInstance<Change.Resync>().mapNotNull { it.projectId }.toSet(),
        )
    }

    // -- REVIEW FLOW --

    fun startReview(pack: PackId) {
        val list = of(pack)
        if (list.isEmpty()) return
        reviewPack = pack
        _review.value = ReviewState.Staging(emptyList())
        scope.launch {
            val r = runner.stage(pack, list) { steps -> if (_review.value is ReviewState.Staging) _review.value = ReviewState.Staging(steps) }
            _review.value = when (r) {
                is Outcome.Ok -> ReviewState.Ready(r.value)
                is Outcome.Failure -> ReviewState.Failed(r.error.message, (_review.value as? ReviewState.Staging)?.steps.orEmpty())
            }
        }
    }

    fun apply() {
        val ready = _review.value as? ReviewState.Ready ?: return
        val pack = reviewPack ?: return
        _review.value = ReviewState.Applying(ready.staged, emptyList())
        scope.launch {
            val r = runner.apply(ready.staged.token) { steps -> _review.value = ReviewState.Applying(ready.staged, steps) }
            when (r) {
                is Outcome.Failure -> _review.value = ReviewState.Failed(r.error.message, (_review.value as? ReviewState.Applying)?.steps.orEmpty())
                is Outcome.Ok -> {
                    val message = commitMessage(of(pack))
                    clear(pack)
                    onApplied(pack)
                    val status = (git.status(pack.path) as? Outcome.Ok)?.value?.takeIf { it.isRepo }
                    _review.value = ReviewState.Done(ready.staged, status, message)
                }
            }
        }
    }

    /**
     * Stages and applies [list] for [pack] at once, without the review: only for changes that alter
     * nothing the user would check (linking the very same file on another platform). The same dry run
     * and file moves as a reviewed changeset. Skipped (false) while a review is open: the next check tries again.
     */
    suspend fun applyQuietly(pack: PackId, list: List<Change>): Boolean {
        if (list.isEmpty() || _review.value !is ReviewState.Closed) return false
        val staged = (runner.stage(pack, list) as? Outcome.Ok)?.value ?: return false
        if (_review.value !is ReviewState.Closed) { runner.discard(staged.token); return false }
        if (runner.apply(staged.token) !is Outcome.Ok) return false
        onApplied(pack)
        return true
    }

    fun setCommitMessage(m: String) = _review.update { if (it is ReviewState.Done) it.copy(commitMessage = m) else it }

    fun commit(push: Boolean) {
        val done = _review.value as? ReviewState.Done ?: return
        val pack = reviewPack ?: return
        val session = account.session.value
        if (push && session == null) { events.toast(S.signGitHubFirst); return }
        _review.value = done.copy(committing = if (push) S.savingUploadingDots else S.savingDots)
        scope.launch {
            val who = session?.identity ?: PackGit.Identity("Visual Pakku", "visual-pakku@localhost")
            val c = git.commit(pack.path, done.commitMessage, who)
            if (c is Outcome.Failure) { events.error(c.error.message); _review.update { (it as? ReviewState.Done)?.copy(committing = null) ?: it }; return@launch }
            var pushed = false
            var rejected = false
            // the sign-in for the pack's own server: the GitHub token only goes to GitHub
            val remoteToken = account.sessionFor(git.remotes(pack.path).firstOrNull { it.main }?.url)?.token
            if (push && session != null) {
                when (val p = git.push(pack.path, remoteToken)) {
                    is Outcome.Ok -> pushed = true
                    is Outcome.Failure ->
                        // newer versions online: offered as a way out right here, not just an error
                        if ((p.error as? CoreError.Git)?.problem == GitProblem.DIVERGED) rejected = true
                        else events.error(p.error.message)
                }
            }
            val status = (git.status(pack.path, fetch = rejected, token = remoteToken) as? Outcome.Ok)?.value
            _review.update { (it as? ReviewState.Done)?.copy(committing = null, committed = true, pushed = pushed, git = status, uploadRejected = rejected) ?: it }
        }
    }

    /** After a rejected upload: get the new versions from online (merged with the saved one), then upload. */
    fun getNewThenUpload() {
        val done = _review.value as? ReviewState.Done ?: return
        val pack = reviewPack ?: return
        val session = account.session.value ?: return
        _review.value = done.copy(committing = S.gettingNew)
        scope.launch {
            val token = account.sessionFor(git.remotes(pack.path).firstOrNull { it.main }?.url)?.token
            val r = git.pull(pack.path, token, session.identity).let { p -> if (p is Outcome.Failure) p else git.push(pack.path, token) }
            if (r is Outcome.Failure) events.error(r.error.message) else { onApplied(pack); events.toast(S.got) }
            val status = (git.status(pack.path) as? Outcome.Ok)?.value
            _review.update { (it as? ReviewState.Done)?.copy(committing = null, pushed = r is Outcome.Ok, uploadRejected = r !is Outcome.Ok, git = status) ?: it }
        }
    }

    fun close() {
        (_review.value as? ReviewState.Ready)?.let { runner.discard(it.staged.token) }
        _review.value = ReviewState.Closed
        reviewPack = null
    }

    /** Back from a failed review to the cart (keeps the changes). */
    fun backToCart() { _review.value = ReviewState.Closed }

    companion object {
        fun commitMessage(changes: List<Change>): String {
            val parts = changes.map {
                when (it) {
                    is Change.Add -> "Add ${it.hit.name}"
                    is Change.Remove -> "Remove ${it.name}"
                    is Change.Update -> "Update ${it.name}"
                    is Change.SetVersion -> "Change ${it.name} to ${it.fileName}"
                    is Change.SetSide -> "${it.name}: " + when (it.side) {
                        Side.CLIENT -> "client only"
                        Side.SERVER -> "server only"
                        Side.BOTH -> "client and server"
                    }
                    is Change.Pin -> (if (it.pinned) "Pin " else "Unpin ") + it.name
                    is Change.AddLocalFile -> "Add ${it.file.fileName}"
                    is Change.EditInfo -> "Update pack info"
                    is Change.SetLoader -> "${dev.visualpakku.core.model.Loader(it.loader, it.to).displayName} ${it.to}"
                    is Change.Resync -> it.label
                    is Change.Settings -> "Settings of ${it.name}"
                    is Change.EditConfig -> "Edit ${it.relPath.substringAfterLast('/')}"
                    is Change.UpdateBase -> "Update ${it.modpack} to ${it.versionNumber}"
                    is Change.EditFiles -> it.label
                }
            }
            return if (parts.size <= 4) parts.joinToString(", ") else parts.take(3).joinToString(", ") + " and ${parts.size - 3} more"
        }
    }
}
