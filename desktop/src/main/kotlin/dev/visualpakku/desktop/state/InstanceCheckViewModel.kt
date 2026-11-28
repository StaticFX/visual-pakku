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

/** "Which mods should this instance have, and which does it have?" */
class InstanceCheckViewModel(
    val pack: PackSummary,
    private val discovery: InstanceDiscovery,
    private val manual: ManualDownloads?,
    /** The instance the pack was exported to last: offered first. */
    private val linkedRoot: Path?,
) : ViewModel() {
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
            _step.value = CheckStep.Choose(instances)
        }
    }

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
