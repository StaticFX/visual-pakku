package dev.visualpakku.desktop.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import dev.visualpakku.core.plan.RemovalPlanner
import dev.visualpakku.core.MetadataService
import dev.visualpakku.core.changes.Change
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.core.ProjectInstaller
import dev.visualpakku.core.model.AdditionPlan
import dev.visualpakku.core.model.DependencyEdge
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackEditor
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.model.RemovalPlan
import dev.visualpakku.core.model.Side
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.file.Path
import dev.visualpakku.core.catalog.LoaderKind
import dev.visualpakku.core.catalog.VersionCatalog
import dev.visualpakku.core.compat.CompatReport
import dev.visualpakku.core.compat.LoaderNeed
import dev.visualpakku.core.compat.LoaderNeeds
import dev.visualpakku.core.compat.PackCompat
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.library.ModUpdateCache
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.ProjectInPakku
import dev.visualpakku.core.model.ProjectSettings

sealed interface PackState {
    data object NoSelection : PackState
    data class Loading(val id: PackId) : PackState
    data class Success(val details: PackDetails) : PackState
    data class Error(val id: PackId, val message: String) : PackState
}

sealed interface UpdatesState {
    data object NotChecked : UpdatesState
    data object Checking : UpdatesState
    /** [checkedAt] epoch millis of the check (null: just now, not saved). */
    data class Checked(val available: Map<String, AvailableUpdate>, val checkedAt: Long? = null) : UpdatesState
}

sealed interface PackDialog {
    data class ConfirmRemoval(val plan: RemovalPlan) : PackDialog
    data class ConfirmAddition(val plan: AdditionPlan, val applying: Boolean = false) : PackDialog
    /** The update wizard, with [initial] selected. */
    data class UpdateWizard(val initial: Set<String>) : PackDialog
    /** Picking another version of a mod; [choice] fills in while versions load and get checked. */
    data class ChooseVersion(val choice: VersionChoice) : PackDialog
}

/** The versions of [entry] the pack could use, and how each fits the rest of the pack. */
class VersionChoice(val entry: dev.visualpakku.core.model.ProjectEntry) {
    var versions by androidx.compose.runtime.mutableStateOf<List<dev.visualpakku.core.model.ModVersion>?>(null)
    var error by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** By file name; a file being checked has no entry yet. */
    val fits = androidx.compose.runtime.mutableStateMapOf<String, dev.visualpakku.core.compat.VersionFit>()
    /** File names that couldn't be checked (download failed, or the pack's jars couldn't be read). */
    val unchecked = androidx.compose.runtime.mutableStateListOf<String>()
    /** How many of the newest versions get checked. */
    val checkLimit = 12
}

/** Whether the available updates fit the mods that depend on them (read from the jars). */
/**
 * The pack's mod loader version and what its mods require of it. [needs] comes from the jars read so
 * far; [versions] are the loader's versions for the pack's Minecraft (newest first; null while loading).
 */
data class LoaderInfo(
    val loader: String,
    val version: String,
    val needs: List<LoaderNeed>,
    val versions: List<String>?,
) {
    val displayName: String get() = Loader(loader, version).displayName
    /** Mods the current version is too old (or too new) for. */
    val unmet: List<LoaderNeed> get() = LoaderNeeds.unmet(needs, version)
    /** The newest version that fits every mod; null while loading or when none does. */
    val fitting: String? get() = versions?.let { LoaderNeeds.fitting(needs, it) }
    /** Mods [v] doesn't fit. */
    fun unmetBy(v: String) = LoaderNeeds.unmet(needs, v)
}

sealed interface CompatState {
    data object Idle : CompatState
    data class Checking(val done: Int, val total: Int) : CompatState
    data class Ready(val report: CompatReport) : CompatState
    data class Failed(val message: String) : CompatState
}

class PackViewModel(
    private val repository: PackRepository,
    private val editor: PackEditor,
    private val metadata: MetadataService,
    private val installer: ProjectInstaller,
    private val changes: ChangesViewModel,
    private val events: AppEvents,
    private val operations: Operations,
    /** Called after changes that affect the sidebar (name, version). */
    private val onSummaryChanged: () -> Unit,
    /** The last update check per pack, so results survive restarts. */
    private val updateCache: ModUpdateCache? = null,
    /** Whether to check by itself when a pack is opened and the last check is old. */
    private val autoCheckUpdates: () -> Boolean = { false },
    /** The library's background checks: an update check that's already running there is joined, not started again. */
    private val checks: PackChecks? = null,
    /** Reads the jars of the pack and its updates, to see which updates break other mods. */
    private val packCompat: PackCompat? = null,
    /** The linked instance's game folder (its jars don't need downloading). */
    private val gameDirFor: suspend (PackId) -> Path? = { null },
    private val manualDownloads: ManualDownloads? = null,
    /** Loader versions per Minecraft version, for changing the pack's loader version. */
    private val catalog: VersionCatalog? = null,
) : ViewModel() {
    private val _loader = MutableStateFlow<LoaderInfo?>(null)
    val loader: StateFlow<LoaderInfo?> = _loader.asStateFlow()
    private var loaderJob: Job? = null

    /** Reads the loader version, what the (already read) jars require of it, and the versions there are. */
    private fun loadLoader(details: PackDetails) {
        val l = details.summary.loaders.firstOrNull()?.takeIf { it.version.isNotBlank() } ?: run { _loader.value = null; return }
        val id = details.summary.id
        val keep = _loader.value?.takeIf { it.loader == l.name }
        _loader.value = LoaderInfo(l.name, l.version, keep?.needs.orEmpty(), keep?.versions)
        loaderJob?.cancel()
        loaderJob = scope.launch {
            val needs = packCompat?.storedMods(id.path)?.let { LoaderNeeds.of(it, l.name) }.orEmpty()
            if (id != currentId) return@launch
            _loader.update { it?.copy(needs = needs) }
            val kind = LoaderKind.entries.firstOrNull { it.id == l.name.lowercase() }
            val mc = details.summary.mcVersions.firstOrNull()
            val versions = if (kind != null && mc != null) (catalog?.loaderVersions(kind, mc) as? Outcome.Ok)?.value else null
            if (id == currentId) _loader.update { it?.copy(versions = versions ?: it.versions) }
        }
    }

    /** Puts "loader version → [to]" into the changes. */
    fun setLoaderVersion(to: String) {
        val l = _loader.value ?: return
        if (to == l.version) { unstage("loader"); return }
        stage(Change.SetLoader(l.loader, l.version, to), tr("${l.displayName} $to added to the planned changes.", "${l.displayName} $to zu den geplanten Änderungen hinzugefügt."))
    }
    private val _compat = MutableStateFlow<CompatState>(CompatState.Idle)
    val compat: StateFlow<CompatState> = _compat.asStateFlow()
    private var compatJob: Job? = null

    /** Looks at what the current updates do to the mods that depend on them. */
    private fun checkCompat(id: PackId, updates: List<AvailableUpdate>) {
        val pc = packCompat ?: return
        compatJob?.cancel()
        if (updates.isEmpty()) { _compat.value = CompatState.Idle; return }
        _compat.value = CompatState.Checking(0, 0)
        compatJob = scope.launch {
            // progress comes once per jar (hundreds in a big pack) and every value redraws the screen: a few per second is plenty
            var lastShown = 0L
            val r = pc.report(id.path, runCatching { gameDirFor(id) }.getOrNull(), updates, manualDownloads) { done, total ->
                val now = System.currentTimeMillis()
                if (done == total || now - lastShown >= 200) { lastShown = now; _compat.value = CompatState.Checking(done, total) }
            }
            if (id != currentId) return@launch
            // what the list and the update manager ask the report for (per update, which go together, the
            // loader's needs) is a lot of version comparing in a big pack: worked out here, not while drawing
            val needs = (r as? Outcome.Ok)?.value?.let { rep ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { rep.perUpdate; rep.companions; rep.loaderNeeds() }
            }
            if (id != currentId) return@launch
            // the jars were all read now: what the mods require of the loader is complete
            needs?.let { n -> _loader.update { it?.copy(needs = n) } }
            _compat.value = when (r) {
                is Outcome.Ok -> CompatState.Ready(r.value)
                is Outcome.Failure -> CompatState.Failed(r.error.message)
            }
        }
    }

    private val _state = MutableStateFlow<PackState>(PackState.NoSelection)
    val state: StateFlow<PackState> = _state.asStateFlow()

    private val _updates = MutableStateFlow<UpdatesState>(UpdatesState.NotChecked)
    val updates: StateFlow<UpdatesState> = _updates.asStateFlow()

    private val _dialog = MutableStateFlow<PackDialog?>(null)
    val dialog: StateFlow<PackDialog?> = _dialog.asStateFlow()

    /** Projects with a write in flight, so their controls can be disabled. */
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    /** Icons and version numbers by project id; filled in after the pack is shown. */
    private val _meta = MutableStateFlow<Map<String, ProjectMeta>>(emptyMap())
    val meta: StateFlow<Map<String, ProjectMeta>> = _meta.asStateFlow()

    /** Dependency graph incl. optional/incompatible deps; null while loading. */
    private val _deps = MutableStateFlow<DependencyGraph?>(null)
    val deps: StateFlow<DependencyGraph?> = _deps.asStateFlow()

    /** Project whose detail panel is open. */
    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()
    fun select(entryId: String?) { _selected.value = entryId; loadPakku() }

    /** The selected project as written in pakku.json / pakku-lock.json (detail panel). */
    private val _pakku = MutableStateFlow<ProjectInPakku?>(null)
    val pakku: StateFlow<ProjectInPakku?> = _pakku.asStateFlow()

    private fun loadPakku() {
        val pid = _selected.value
        val pack = currentId
        _pakku.value = null
        if (pid == null || pack == null) return
        scope.launch {
            (editor.projectInPakku(pack, pid) as? Outcome.Ok)?.let { if (_selected.value == pid && currentId == pack) _pakku.value = it.value }
        }
    }

    /** Plans the form's pakku.json settings for a project (the side is planned separately). */
    fun stageSettings(projectId: String, settings: ProjectSettings) {
        val e = entry(projectId) ?: return
        val now = _pakku.value?.settings?.copy(side = null)
        if (settings.copy(side = null) == now) unstage("settings:$projectId")
        else stage(Change.Settings(projectId, e.name, settings.copy(side = null)))
    }

    /** The planned settings change for a project, if any. */
    fun stagedSettings(projectId: String): Change? = currentId?.let { id -> changes.of(id).firstOrNull { it.key == "settings:$projectId" } }

    private var currentId: PackId? = null
    private var loadJob: Job? = null

    fun show(id: PackId?) {
        if (id == currentId && _state.value !is PackState.Error) return
        currentId = id
        _updates.value = UpdatesState.NotChecked
        _dialog.value = null
        _meta.value = emptyMap()
        _deps.value = null
        _selected.value = null
        load(showSpinner = true)
    }

    fun refresh() = load(showSpinner = _state.value !is PackState.Success)

    private fun load(showSpinner: Boolean) {
        loadJob?.cancel()
        val id = currentId ?: run { _state.value = PackState.NoSelection; return }
        if (showSpinner) _state.value = PackState.Loading(id)
        loadJob = scope.launch {
            when (val r = repository.loadDetails(id)) {
                is Outcome.Ok -> {
                    _state.value = PackState.Success(r.value)
                    loadLoader(r.value)
                    restoreUpdates(id, r.value)
                    val meta = metadata.metadata(r.value.projects)
                    if (id == currentId) _meta.update { it + meta }
                    val graph = metadata.dependencies(r.value.projects)
                    if (id == currentId) _deps.value = graph
                    if (_selected.value != null && r.value.projectById(_selected.value!!) == null) _selected.value = null
                    loadPakku()
                }
                is Outcome.Failure -> _state.value = PackState.Error(id, r.error.message)
            }
        }
    }

    // -- EDITING: everything goes into the cart (ChangesViewModel) first --

    private fun stage(change: Change, toast: String? = null) {
        val id = currentId ?: return
        changes.add(id, change)
        // held back while the pack is locked to its modpack: no "added" before it's confirmed
        if (changes.has(id, change.key)) toast?.let(events::toast)
    }

    private fun unstage(key: String) { currentId?.let { changes.remove(it, key) } }

    private fun entry(id: String) = (_state.value as? PackState.Success)?.details?.projectById(id)

    fun setSide(entry: ProjectEntry, side: Side) {
        // Toggling back to the current side cancels the staged change.
        if (entry.side == side) unstage("side:${entry.id}") else stage(Change.SetSide(entry.id, entry.name, side))
    }

    fun setPinned(projectId: String, pinned: Boolean) {
        val e = entry(projectId) ?: return
        if (e.pinned == pinned) unstage("pin:$projectId") else stage(Change.Pin(projectId, e.name, pinned))
    }

    fun requestRemoval(entry: ProjectEntry) {
        val id = currentId ?: return
        if (changes.has(id, "remove:${entry.id}")) { unstage("remove:${entry.id}"); return }
        scope.launch {
            val d = (_state.value as? PackState.Success)?.details
            val plan = d?.let { RemovalPlanner.plan(it, entry.id, removalLinks(id, it)) }
            if (plan != null) { _dialog.value = PackDialog.ConfirmRemoval(plan); return@launch }
            when (val r = editor.planRemoval(id, entry.id)) {
                is Outcome.Ok -> _dialog.value = PackDialog.ConfirmRemoval(r.value)
                is Outcome.Failure -> events.error(r.error.message)
            }
        }
    }

    /**
     * Dependencies between the pack's projects beyond what Pakku recorded: what the platforms list and
     * what the jars declare (from the instance or the cache, nothing downloaded). Best effort, quickly.
     */
    private suspend fun removalLinks(id: PackId, d: PackDetails): Map<String, Set<String>> {
        val out = mutableMapOf<String, MutableSet<String>>()
        fun add(m: Map<String, Set<String>>) = m.forEach { (k, v) -> out.getOrPut(k) { mutableSetOf() } += v }
        kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { metadata.dependencies(d.projects) }.getOrNull() }
            ?.let { add(RemovalPlanner.graphLinks(it)) }
        kotlinx.coroutines.withTimeoutOrNull(8_000) {
            runCatching { packCompat?.packMods(id.path, runCatching { gameDirFor(id) }.getOrNull(), download = false, allowPartial = true) }.getOrNull()
        }?.let { add(RemovalPlanner.jarLinks(it)) }
        return out
    }

    /** Opens the version picker for [entry]: lists its versions, then checks the newest against the pack's other mods. */
    fun chooseVersion(entry: ProjectEntry) {
        val id = currentId ?: return
        val choice = VersionChoice(entry)
        _dialog.value = PackDialog.ChooseVersion(choice)
        scope.launch {
            val versions = when (val r = editor.versionsOf(id, entry.id)) {
                is Outcome.Ok -> r.value.also { choice.versions = it }
                is Outcome.Failure -> { choice.error = r.error.message; return@launch }
            }
            val pc = packCompat
            val pack = pc?.let { runCatching { it.packMods(id.path, runCatching { gameDirFor(id) }.getOrNull(), download = true) }.getOrNull() }
            if (pc == null || pack == null) { choice.unchecked += versions.map { it.fileName }; return@launch }
            for (v in versions.take(choice.checkLimit)) {
                if ((_dialog.value as? PackDialog.ChooseVersion)?.choice !== choice) return@launch
                val info = if (v.isCurrent) pack.firstOrNull { it.projectId == entry.id }?.mods
                    else v.url?.let { pc.infoFor(it, v.sha1) }
                if (info == null) { choice.unchecked += v.fileName; continue }
                choice.fits[v.fileName] = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    dev.visualpakku.core.compat.CompatReport.tryVersion(pack, entry.id, dev.visualpakku.core.compat.PackMod(entry.id, entry.name, info))
                }
            }
        }
    }

    /** Stages the switch to [version] (pinned, so updates keep it). */
    fun useVersion(entry: ProjectEntry, version: dev.visualpakku.core.model.ModVersion) {
        _dialog.value = null
        stage(Change.SetVersion(entry.id, entry.name, version.fileIds, version.fileName),
            tr("${entry.name} will use ${version.fileName}.", "${entry.name} nutzt dann ${version.fileName}."))
    }

    fun dismissDialog() {
        (_dialog.value as? PackDialog.ConfirmAddition)?.let { installer.discard(it.plan.token) }
        _dialog.value = null
    }

    /** Stages a dependency that is missing from the pack. */
    fun addDependency(edge: DependencyEdge) {
        val slug = edge.slug ?: edge.platformId
        val hit = SearchHit(edge.platformId, edge.name, "", "", edge.iconUrl, 0, mapOf(edge.platform to slug), null, emptyList())
        stage(Change.Add(hit, ProjectKind.MOD, key = "add:${edge.platformId}"), tr("${edge.name} added to the planned changes.", "${edge.name} zu den geplanten Änderungen hinzugefügt."))
    }

    fun confirmAddition() { _dialog.value = null }

    fun confirmRemoval(targetId: String, ids: Set<String>) {
        _dialog.value = null
        val e = entry(targetId) ?: return
        stage(Change.Remove(targetId, e.name, ids))
    }

    /**
     * Brings back the last check for this pack (dropping what no longer applies), and checks again
     * by itself when that's older than [AUTO_CHECK_AFTER_MS] and automatic checks are on.
     */
    private fun restoreUpdates(id: PackId, details: PackDetails) {
        if (_updates.value == UpdatesState.Checking) return
        val cached = updateCache?.read(id)
        val current = (_updates.value as? UpdatesState.Checked)
        val base = current?.let { it.available.values.toList() to it.checkedAt } ?: cached?.let { it.updates to it.checkedAt }
        if (base != null) {
            val valid = ModUpdateCache.stillValid(base.first, details)
            _updates.value = UpdatesState.Checked(valid.associateBy { it.projectId }, base.second)
            if (packCompat != null && valid.any { it.newFileUrl == null }) { checkUpdates(quiet = true); return }
            checkCompat(id, valid)
            if (valid.size != base.first.size) base.second?.let { at -> updateCache?.write(id, ModUpdateCache.Entry(at, valid)) }
        }
        val age = cached?.let { System.currentTimeMillis() - it.checkedAt }
        if (checks?.runningUpdates(id) != null || autoCheckUpdates() && (age == null || age > AUTO_CHECK_AFTER_MS)) checkUpdates(quiet = true)
    }

    /** [quiet]: an automatic check, no "everything is up to date" toast. */
    fun checkUpdates(quiet: Boolean = false) {
        val id = currentId ?: return
        if (_updates.value == UpdatesState.Checking) return
        _updates.value = UpdatesState.Checking
        scope.launch {
            val result = operations.track(tr("Checking for updates", "Suche nach Updates")) {
                // a check the background already runs for this pack (or an automatic one): that one, no second
                val shared = checks?.runningUpdates(id) ?: if (quiet) checks?.updatesFor(id) else null
                shared?.await() ?: editor.checkUpdates(id) { warning -> events.toast(warning) }
            }
            if (id != currentId) return@launch
            when (result) {
                is Outcome.Ok -> {
                    val now = System.currentTimeMillis()
                    _updates.value = UpdatesState.Checked(result.value.associateBy { it.projectId }, now)
                    updateCache?.write(id, ModUpdateCache.Entry(now, result.value)); checks?.changed()
                    checkCompat(id, result.value)
                    if (result.value.isEmpty() && !quiet) events.toast(tr("Everything is up to date.", "Alles aktuell."))
                }
                is Outcome.Failure -> {
                    // keep what we knew; an automatic check fails silently (e.g. offline)
                    if (_updates.value == UpdatesState.Checking) _updates.value = updateCache?.read(id)
                        ?.let { UpdatesState.Checked(it.updates.associateBy { u -> u.projectId }, it.checkedAt) } ?: UpdatesState.NotChecked
                    if (!quiet) events.error(result.error.message)
                }
            }
        }
    }

    /** Stages the updates, unless some of them don't fit the mods that depend on them: then asks first. */
    fun applyUpdates(ids: Set<String>) {
        if (ids.isEmpty()) return
        val id = currentId
        val available = (_updates.value as? UpdatesState.Checked)?.available.orEmpty()
        // never checked (or it failed): check now, the wizard shows the progress
        if (id != null && packCompat != null && (_compat.value is CompatState.Idle || _compat.value is CompatState.Failed)) checkCompat(id, available.values.toList())
        _dialog.value = PackDialog.UpdateWizard(ids)
    }

    /** Stages the updates without looking at what they break. */
    fun applyUpdatesAnyway(ids: Set<String>) {
        if (_dialog.value is PackDialog.UpdateWizard) _dialog.value = null
        if (ids.isEmpty()) return
        val available = (_updates.value as? UpdatesState.Checked)?.available.orEmpty()
        ids.mapNotNull { available[it] }.forEach { u -> stage(Change.Update(u.projectId, u.name, u.newFile)) }
        events.toast(trn(ids.size, "1 update added to the planned changes.", "${ids.size} updates added to the planned changes.",
            "1 Update zu den geplanten Änderungen hinzugefügt.", "${ids.size} Updates zu den geplanten Änderungen hinzugefügt."))
        bumpLoaderFor(ids)
    }

    /**
     * Updates that need a newer loader than the pack's bring it along: the newest version that fits
     * every mod (updated ones included) goes into the changes too.
     */
    private fun bumpLoaderFor(ids: Set<String>) {
        val report = (_compat.value as? CompatState.Ready)?.report ?: return
        val tooOld = report.loaderTooOld(ids).takeIf { it.isNotEmpty() } ?: return
        val l = _loader.value ?: return
        scope.launch {
            val kind = LoaderKind.entries.firstOrNull { it.id == l.loader.lowercase() } ?: return@launch
            val mc = (_state.value as? PackState.Success)?.details?.summary?.mcVersions?.firstOrNull() ?: return@launch
            val versions = l.versions ?: (catalog?.loaderVersions(kind, mc) as? Outcome.Ok)?.value ?: return@launch
            val names = tooOld.map { it.name }.distinct().joinToString()
            when (val to = LoaderNeeds.fitting(report.loaderNeeds(ids), versions)) {
                null -> events.error(tr("No ${l.displayName} version fits all mods: $names need a version none of the others accept.",
                    "Keine ${l.displayName}-Version passt zu allen Mods: $names brauchen eine Version, die die anderen nicht akzeptieren."))
                else -> stage(Change.SetLoader(l.loader, l.version, to),
                    tr("${l.displayName} $to added too: $names need it.", "${l.displayName} $to auch hinzugefügt: $names brauchen es."))
            }
        }
    }

    fun addLocalFile(file: Path, kind: ProjectKind, side: Side) =
        stage(Change.AddLocalFile(file, kind, side), tr("${file.fileName} added to the planned changes.", "${file.fileName} zu den geplanten Änderungen hinzugefügt."))

    fun updateInfo(name: String, version: String, author: String) =
        stage(Change.EditInfo(name, version, author), tr("Pack info added to the planned changes.", "Pack-Infos zu den geplanten Änderungen hinzugefügt."))

    /** Reload after the cart was applied; the update list keeps what still applies. */
    fun reloadAfterApply() { load(showSpinner = false); onSummaryChanged() }

    private fun mutate(
        label: String,
        projectIds: Set<String>,
        onOk: () -> Unit = {},
        action: suspend (PackId) -> Outcome<*>,
    ) {
        val id = currentId ?: return
        _busy.update { it + projectIds }
        scope.launch {
            try {
                when (val r = operations.track(label) { action(id) }) {
                    is Outcome.Ok -> onOk()
                    is Outcome.Failure -> events.error(r.error.message)
                }
                if (id == currentId) load(showSpinner = false)
            } finally {
                _busy.update { it - projectIds }
            }
        }
    }
}

/** An automatic mod update check runs when the last one is older than this (6 hours). */
const val AUTO_CHECK_AFTER_MS = 6L * 60 * 60 * 1000
