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
    private val linkedRoot: Path?,
    /** Check this instance right away (e.g. from "N mods aren't in the pack"). */
    private val startWith: GameInstance? = null,
    /** To take files that are only in the instance into the pack; null hides that. */
    private val changes: ChangesViewModel? = null,
    private val stagingDir: Path? = null,
) : ViewModel() {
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

    fun check(instance: GameInstance) {
        _step.value = CheckStep.Checking(instance)
        scope.launch {
            _step.value = when (val r = InstanceCheck.check(pack.id.path, instance, manual)) {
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

    fun back() { _step.value = CheckStep.Choose(instances) }

}
