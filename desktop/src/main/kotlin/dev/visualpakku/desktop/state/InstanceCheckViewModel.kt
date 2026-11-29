package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.core.sync.InstanceCheck
import dev.visualpakku.core.sync.InstanceCheckReport
import dev.visualpakku.desktop.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path

sealed interface CheckStep {
    /** [instances] null while looking for them. */
    data class Choose(val instances: List<GameInstance>?) : CheckStep
    data class Checking(val instance: GameInstance) : CheckStep
    data class Done(val instance: GameInstance, val report: InstanceCheckReport) : CheckStep
    data class Failed(val message: String) : CheckStep
}

/** Taking a file that's only in the instance into the pack. */
sealed interface AdoptState {
    data object Working : AdoptState
    data class Added(val asModrinth: Boolean, val name: String) : AdoptState
    data class Failed(val message: String) : AdoptState
}

/** "Which mods should this instance have, and which does it have?" */
class InstanceCheckViewModel(
    val pack: PackSummary,
    private val discovery: InstanceDiscovery,
    private val manual: ManualDownloads?,
    /** The instance the pack was exported to last: offered first. */
    private var linkedRoot: Path?,
    /** Check this instance right away (e.g. from "N mods aren't in the pack"). */
    private val startWith: GameInstance? = null,
    /** To take files that are only in the instance into the pack; null hides that. */
    private val changes: ChangesViewModel? = null,
    private val stagingDir: Path? = null,
    /** To refuse removing files while Minecraft runs from the instance. */
    private val launchers: dev.visualpakku.core.launchers.LauncherControl? = null,
    private val events: AppEvents? = null,
) : ViewModel() {
    // -- git-like selection --
    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    /** Selected rows by relPath (pack files: their path; files only in the instance: theirs). */
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()
    private val _focused = MutableStateFlow<String?>(null)
    val focused: StateFlow<String?> = _focused.asStateFlow()
    private val _identified = MutableStateFlow<Map<String, dev.visualpakku.core.curseforge.DownloadedMod?>>(emptyMap())
    /** Files only in the instance, identified on Modrinth when looked at. */
    val identified: StateFlow<Map<String, dev.visualpakku.core.curseforge.DownloadedMod?>> = _identified.asStateFlow()
    private val _lastRemoval = MutableStateFlow<dev.visualpakku.core.sync.InstanceEdits.Removal?>(null)
    val lastRemoval: StateFlow<dev.visualpakku.core.sync.InstanceEdits.Removal?> = _lastRemoval.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun toggle(relPath: String) { _selected.value = if (relPath in _selected.value) _selected.value - relPath else _selected.value + relPath }
    fun setSelected(paths: Collection<String>, on: Boolean) { _selected.value = if (on) _selected.value + paths else _selected.value - paths.toSet() }
    fun clearSelection() { _selected.value = emptySet() }

    fun focus(relPath: String?) {
        _focused.value = relPath
        val done = _step.value as? CheckStep.Done ?: return
        if (relPath == null || relPath !in done.report.extra || relPath in _identified.value) return
        scope.launch {
            val mod = runCatching { dev.visualpakku.core.curseforge.DownloadIdentifier.identify(done.report.gameDir.resolve(relPath)) }.getOrNull()
            _identified.value = _identified.value + (relPath to mod)
        }
    }

    private fun current(): CheckStep.Done? = _step.value as? CheckStep.Done

    private fun gameRunning(instance: GameInstance): Boolean = launchers?.gameRunning(instance) == true

    /** Moves files that are only in the instance into a backup inside it (undoable). */
    fun removeFromInstance(relPaths: Collection<String>) {
        val done = current() ?: return
        if (gameRunning(done.instance)) {
            events?.error(tr("Minecraft is running from ${done.instance.name}. Close the game first.", "Minecraft läuft gerade aus ${done.instance.name}. Bitte erst das Spiel schließen."))
            return
        }
        val paths = relPaths.filter { it in done.report.extra }
        if (paths.isEmpty()) return
        _busy.value = true
        scope.launch {
            val r = dev.visualpakku.core.sync.InstanceEdits.remove(done.report.gameDir, paths)
            _lastRemoval.value = r
            _selected.value = _selected.value - paths.toSet()
            recheck()
            _busy.value = false
        }
    }

    fun undoRemoval() {
        val r = _lastRemoval.value ?: return
        val done = current() ?: return
        scope.launch {
            dev.visualpakku.core.sync.InstanceEdits.restore(done.report.gameDir, r)
            _lastRemoval.value = null
            recheck()
        }
    }

    /** Switches disabled pack files back on (renames x.jar.disabled to x.jar). */
    fun enable(relPaths: Collection<String>) {
        val done = current() ?: return
        scope.launch {
            relPaths.forEach { dev.visualpakku.core.sync.InstanceEdits.enable(done.report.gameDir, it) }
            _selected.value = _selected.value - relPaths.toSet()
            recheck()
        }
    }

    /** Compares again without leaving the report (keeps selection of what still exists). */
    fun recheck() {
        val done = current() ?: return
        scope.launch {
            when (val r = InstanceCheck.check(pack.id.path, done.instance, manual)) {
                is Outcome.Ok -> {
                    _step.value = CheckStep.Done(done.instance, r.value)
                    val valid = r.value.files.map { it.relPath }.toSet() + r.value.extra
                    _selected.value = _selected.value.filter { it in valid }.toSet()
                }
                is Outcome.Failure -> _step.value = CheckStep.Failed(r.error.message)
            }
        }
    }
    private val _adopted = MutableStateFlow<Map<String, AdoptState>>(emptyMap())
    /** relPath of a file in the instance -> what happened when taking it into the pack. */
    val adopted: StateFlow<Map<String, AdoptState>> = _adopted.asStateFlow()
    val canAdopt: Boolean get() = changes != null && stagingDir != null
    private val _step = MutableStateFlow<CheckStep>(CheckStep.Choose(null))
    val step: StateFlow<CheckStep> = _step.asStateFlow()
    var instances: List<GameInstance> = emptyList()
        private set

    init {
        scope.launch {
            val all = withContext(Dispatchers.IO) { discovery.discover() }
            val mc = pack.mcVersions.firstOrNull()
            val loader = pack.loaders.firstOrNull()?.name
            // the linked instance first, then those matching the pack's version and loader
            instances = all.sortedWith(compareBy(
                { it.root != linkedRoot },
                { !(it.mcVersion == mc && it.loader == loader) },
                { it.name.lowercase() },
            ))
            if (startWith != null) check(startWith) else _step.value = CheckStep.Choose(instances)
        }
    }

    /**
     * Puts a file that's only in the instance into the pack's changes: as a Modrinth project when
     * the exact file is on Modrinth (with dependencies), else as a local file.
     */
    fun adopt(relPath: String) {
        val done = _step.value as? CheckStep.Done ?: return
        val ch = changes ?: return
        val stage = stagingDir ?: return
        if (_adopted.value[relPath] is AdoptState.Working || _adopted.value[relPath] is AdoptState.Added) return
        _adopted.value = _adopted.value + (relPath to AdoptState.Working)
        scope.launch {
            val result = runCatching {
                val file = done.report.gameDir.resolve(relPath)
                val mod = dev.visualpakku.core.curseforge.DownloadIdentifier.identify(file)
                val copy = withContext(Dispatchers.IO) {
                    java.nio.file.Files.createDirectories(stage)
                    java.nio.file.Files.copy(file, stage.resolve(file.fileName.toString()), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
                val useModrinth = mod.modrinth != null && pack.target != dev.visualpakku.core.model.PackTarget.CURSEFORGE
                val change = if (useModrinth) dev.visualpakku.core.changes.Change.Add(mod.modrinth!!, mod.kind)
                    else dev.visualpakku.core.changes.Change.AddLocalFile(copy, mod.kind, mod.side)
                ch.add(pack.id, change)
                AdoptState.Added(useModrinth, mod.modrinth?.name ?: file.fileName.toString())
            }.getOrElse { AdoptState.Failed(it.message ?: tr("Couldn't read the file", "Datei konnte nicht gelesen werden")) }
            _adopted.value = _adopted.value + (relPath to result)
        }
    }

    /** All active (not disabled) files that are only in the instance. */
    fun adoptAll() {
        val done = _step.value as? CheckStep.Done ?: return
        done.report.extra.filterNot { it.endsWith(".disabled") }.forEach(::adopt)
    }

    val adoptedCount: Int get() = _adopted.value.values.count { it is AdoptState.Added }

    fun isLinked(instance: GameInstance) = instance.root == linkedRoot

    private val _linkVersion = MutableStateFlow(0)
    /** Changes when the linked instance changes, so the header updates. */
    val linkVersion: StateFlow<Int> = _linkVersion.asStateFlow()

    fun markLinked(instance: GameInstance) { linkedRoot = instance.root; _linkVersion.value++ }

    fun check(instance: GameInstance) {
        _step.value = CheckStep.Checking(instance)
        scope.launch {
            val started = System.currentTimeMillis()
            val r = InstanceCheck.check(pack.id.path, instance, manual)
            // let the magnifier do a lap or two: a check that blinks past feels like nothing happened
            kotlinx.coroutines.delay((MIN_CHECK_MS - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            _step.value = when (r) {
                is Outcome.Ok -> CheckStep.Done(instance, r.value)
                is Outcome.Failure -> CheckStep.Failed(r.error.message)
            }
        }
    }

    fun checkFolder(dir: Path) {
        scope.launch {
            val inst = withContext(Dispatchers.IO) { discovery.inspect(dir) }
            if (inst == null) _step.value = CheckStep.Failed(tr("\"$dir\" is not a folder.", "\"$dir\" ist kein Ordner.")) else check(inst)
        }
    }

    fun back() {
        _selected.value = emptySet(); _focused.value = null; _lastRemoval.value = null
        _step.value = CheckStep.Choose(instances)
    }

}

/** The instance check shows its animation at least this long. */
private const val MIN_CHECK_MS = 1800L
