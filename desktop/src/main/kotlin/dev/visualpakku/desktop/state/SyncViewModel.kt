package dev.visualpakku.desktop.state

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.core.sync.InstanceSyncer
import dev.visualpakku.core.sync.SyncPlan
import dev.visualpakku.core.sync.SyncResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import dev.visualpakku.core.curseforge.BlockedFile
import dev.visualpakku.core.export.ExportFormat
import dev.visualpakku.core.export.PackExporter
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.launchers.LauncherControl
import dev.visualpakku.core.launchers.NewInstances
import dev.visualpakku.core.sync.FileSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

sealed interface SyncStep {
    data object Discovering : SyncStep
    data class ChooseInstance(val instances: List<GameInstance>) : SyncStep
    data class Planning(val instance: GameInstance) : SyncStep
    data class Review(val instance: GameInstance, val plan: SyncPlan, val overwrite: Set<String> = emptySet()) : SyncStep
    data class Applying(val instance: GameInstance, val done: Long, val total: Long) : SyncStep
    data class Done(val instance: GameInstance, val result: SyncResult) : SyncStep
    data class Failed(val message: String, val instance: GameInstance?) : SyncStep
    /** Exported as a file and handed to a launcher that imports it as a new profile itself. */
    data class HandedOver(val launcher: LauncherKind, val file: Path, val opened: Boolean) : SyncStep
    data class Creating(val label: String) : SyncStep
}

class SyncViewModel(
    val pack: PackSummary,
    private val discovery: InstanceDiscovery,
    private val syncer: InstanceSyncer,
    private val settings: SettingsStore,
    private val operations: Operations,
    private val exporter: PackExporter? = null,
    val launchers: LauncherControl? = null,
    private val exportsDir: Path? = null,
    /** Show the launcher picker even if the pack is linked to an instance. */
    private val startWithPicker: Boolean = false,
    /** Go straight to this instance (e.g. "add the missing files" from the instance check). */
    private val target: GameInstance? = null,
) : ViewModel() {
    private val _step = MutableStateFlow<SyncStep>(SyncStep.Discovering)

    /** The instance this pack was exported to last (shown as "linked"). */
    val linkedRoot: String? get() = settings.read().syncTargets[pack.id.value]

    /** New Prism instance for this pack, then the normal export into it. */
    fun newPrismInstance() {
        discardPlan()
        _step.value = SyncStep.Creating(tr("Creating a Prism instance …", "Lege eine Prism-Instanz an …"))
        scope.launch {
            when (val r = withContext(Dispatchers.IO) { NewInstances.prism(discovery, pack) }) {
                is Outcome.Ok -> { instances = instances + r.value; select(r.value) }
                is Outcome.Failure -> _step.value = SyncStep.Failed(r.error.message, null)
            }
        }
    }

    /** Launchers that create profiles themselves: export the matching file and open it with the app. */
    fun newProfileIn(kind: LauncherKind) {
        val ex = exporter ?: return
        val dir = exportsDir ?: return
        discardPlan()
        val format = if (kind == LauncherKind.CURSEFORGE) ExportFormat.CURSEFORGE else ExportFormat.MODRINTH
        _step.value = SyncStep.Creating(tr("Exporting ${format.displayName} for ${kind.displayName} …", "Exportiere ${format.displayName} für ${kind.displayName} …"))
        scope.launch {
            when (val r = operations.track(tr("Exporting for ${kind.displayName}", "Exportiere für ${kind.displayName}")) { ex.export(pack.id, format, dir) }) {
                is Outcome.Failure -> _step.value = SyncStep.Failed(r.error.message, null)
                is Outcome.Ok -> {
                    // CurseForge has no "open this file" import; the user imports the zip in the app.
                    val opened = kind != LauncherKind.CURSEFORGE &&
                        launchers?.openFile(kind, r.value.file) is Outcome.Ok
                    if (!opened) launchers?.open(kind)
                    _step.value = SyncStep.HandedOver(kind, r.value.file, opened)
                }
            }
        }
    }
    val step: StateFlow<SyncStep> = _step.asStateFlow()
    private var instances: List<GameInstance> = emptyList()

    init {
        scope.launch {
            instances = withContext(Dispatchers.IO) { discovery.discover() }
            // Jump straight to the diff if this pack was synced before and the instance still exists.
            val remembered = settings.read().syncTargets[pack.id.value]?.let { path ->
                withContext(Dispatchers.IO) { discovery.inspect(Path.of(path)) }
            }
            when {
                target != null -> select(target)
                remembered != null && !startWithPicker -> select(remembered)
                else -> _step.value = SyncStep.ChooseInstance(instances)
            }
        }
    }

    fun chooseOther() {
        discardPlan()
        _step.value = SyncStep.ChooseInstance(instances)
    }

    fun pickFolder(dir: Path) {
        scope.launch {
            val inst = withContext(Dispatchers.IO) { discovery.inspect(dir) }
            if (inst == null) _step.value = SyncStep.Failed(tr("\"$dir\" is not a folder.", "\"$dir\" ist kein Ordner."), null) else select(inst)
        }
    }

    fun select(instance: GameInstance) {
        _step.value = SyncStep.Planning(instance)
        scope.launch {
            _step.value = when (val r = operations.track(tr("Comparing with ${instance.name}", "Vergleiche mit ${instance.name}")) { syncer.plan(pack, instance, settings.read().instanceOptions[pack.id.value]?.syncConfigs ?: true) }) {
                is Outcome.Ok -> {
                    settings.write(settings.read().let { it.copy(syncTargets = it.syncTargets + (pack.id.value to instance.root.toString())) })
                    SyncStep.Review(instance, r.value).also { watchDownloads(instance, it) }
                }
                is Outcome.Failure -> SyncStep.Failed(r.error.message, instance)
            }
        }
    }

    // -- files the author only allows to download in the browser (Prism-style) --

    private var watchJob: Job? = null

    /** Blocked CurseForge files of the current comparison that still have to be downloaded by hand. */
    fun blockedFiles(plan: SyncPlan): List<BlockedFile> =
        plan.changes.mapNotNull { (it.desired?.source as? FileSource.Manual)?.blocked }

    /** Watches the Downloads folder; once files show up they are verified, kept, and the comparison refreshes. */
    private fun watchDownloads(instance: GameInstance, review: SyncStep.Review) {
        watchJob?.cancel()
        val manual = syncer.manual ?: return
        val wanted = blockedFiles(review.plan)
        if (wanted.isEmpty()) return
        watchJob = scope.launch {
            while (true) {
                delay(2000)
                val current = _step.value as? SyncStep.Review ?: return@launch
                if (current.plan.token != review.plan.token) return@launch
                val found = withContext(Dispatchers.IO) { manual.collect(wanted) }
                if (found.isNotEmpty()) {
                    syncer.discard(review.plan.token)
                    select(instance)
                    return@launch
                }
            }
        }
    }

    fun toggleOverwrite(relPath: String) = _step.update { s ->
        if (s is SyncStep.Review) s.copy(overwrite = if (relPath in s.overwrite) s.overwrite - relPath else s.overwrite + relPath) else s
    }

    fun apply() {
        val review = _step.value as? SyncStep.Review ?: return
        _step.value = SyncStep.Applying(review.instance, 0, 0)
        scope.launch {
            val r = operations.track(tr("Updating ${review.instance.name}", "Aktualisiere ${review.instance.name}")) {
                syncer.apply(review.plan.token, review.overwrite) { done, total ->
                    _step.value = SyncStep.Applying(review.instance, done, total)
                }
            }
            _step.value = when (r) {
                is Outcome.Ok -> SyncStep.Done(review.instance, r.value)
                is Outcome.Failure -> SyncStep.Failed(r.error.message, review.instance)
            }
        }
    }

    fun replan() {
        val inst = when (val s = _step.value) {
            is SyncStep.Done -> s.instance
            is SyncStep.Failed -> s.instance
            is SyncStep.Review -> s.instance
            else -> null
        } ?: return
        discardPlan()
        select(inst)
    }

    private fun discardPlan() {
        (_step.value as? SyncStep.Review)?.let { syncer.discard(it.plan.token) }
    }

    override fun dispose() {
        discardPlan()
        super.dispose()
    }
}
