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

sealed interface SyncStep {
    data object Discovering : SyncStep
    data class ChooseInstance(val instances: List<GameInstance>) : SyncStep
    data class Planning(val instance: GameInstance) : SyncStep
    data class Review(val instance: GameInstance, val plan: SyncPlan, val overwrite: Set<String> = emptySet()) : SyncStep
    data class Applying(val instance: GameInstance, val done: Long, val total: Long) : SyncStep
    data class Done(val instance: GameInstance, val result: SyncResult) : SyncStep
    data class Failed(val message: String, val instance: GameInstance?) : SyncStep
}

class SyncViewModel(
    val pack: PackSummary,
    private val discovery: InstanceDiscovery,
    private val syncer: InstanceSyncer,
    private val settings: SettingsStore,
    private val operations: Operations,
) : ViewModel() {
    private val _step = MutableStateFlow<SyncStep>(SyncStep.Discovering)
    val step: StateFlow<SyncStep> = _step.asStateFlow()
    private var instances: List<GameInstance> = emptyList()

    init {
        scope.launch {
            instances = withContext(Dispatchers.IO) { discovery.discover() }
            // Jump straight to the diff if this pack was synced before and the instance still exists.
            val remembered = settings.read().syncTargets[pack.id.value]?.let { path ->
                withContext(Dispatchers.IO) { discovery.inspect(Path.of(path)) }
            }
            if (remembered != null) select(remembered) else _step.value = SyncStep.ChooseInstance(instances)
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
            _step.value = when (val r = operations.track(tr("Comparing with ${instance.name}", "Vergleiche mit ${instance.name}")) { syncer.plan(pack, instance) }) {
                is Outcome.Ok -> {
                    settings.write(settings.read().let { it.copy(syncTargets = it.syncTargets + (pack.id.value to instance.root.toString())) })
                    SyncStep.Review(instance, r.value)
                }
                is Outcome.Failure -> SyncStep.Failed(r.error.message, instance)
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
            val r = operations.track(tr("Syncing ${review.instance.name}", "Synchronisiere ${review.instance.name}")) {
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
