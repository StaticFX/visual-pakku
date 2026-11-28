package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.importing.ImportRequest
import dev.visualpakku.core.importing.PakkuImporter
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.desktop.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries

sealed interface InstanceImport {
    data object Waiting : InstanceImport
    data class Working(val label: String) : InstanceImport
    data class Done(val pack: PackId, val recognized: Int, val local: Int) : InstanceImport
    data class Failed(val message: String) : InstanceImport
}

/**
 * First-run guide: finds launcher instances and imports the ones the user picks, one after another,
 * with the same analysis as the import wizard (Modrinth by hash, unknown jars as local files, configs).
 */
class OnboardingViewModel(
    private val discovery: InstanceDiscovery,
    private val importer: PakkuImporter,
    val packDir: Path,
    private val operations: Operations,
    private val onImported: (List<PackId>) -> Unit,
) : ViewModel() {
    private val _instances = MutableStateFlow<List<GameInstance>?>(null)
    val instances: StateFlow<List<GameInstance>?> = _instances.asStateFlow()

    private val _selected = MutableStateFlow<Set<Path>>(emptySet())
    val selected: StateFlow<Set<Path>> = _selected.asStateFlow()

    private val _progress = MutableStateFlow<Map<Path, InstanceImport>>(emptyMap())
    val progress: StateFlow<Map<Path, InstanceImport>> = _progress.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun discover() {
        if (_instances.value != null) return
        scope.launch { _instances.value = withContext(Dispatchers.IO) { discovery.discover() } }
    }

    fun toggle(instance: GameInstance) {
        if (_running.value || instance.root in _progress.value) return
        // plusElement/minusElement: a Path is itself an Iterable<Path>, so `+ path` would add its segments.
        _selected.update { if (instance.root in it) it.minusElement(instance.root) else it.plusElement(instance.root) }
    }

    fun selectAll(on: Boolean) {
        if (_running.value) return
        val all = _instances.value.orEmpty().map { it.root }.filter { it !in _progress.value }.toSet()
        _selected.value = if (on) all else emptySet()
    }

    fun importSelected() {
        val chosen = _instances.value.orEmpty().filter { it.root in _selected.value }
        if (chosen.isEmpty() || _running.value) return
        _running.value = true
        _progress.update { p -> p + chosen.associate { it.root to InstanceImport.Waiting } }
        scope.launch {
            val created = mutableListOf<PackId>()
            for (instance in chosen) {
                set(instance, InstanceImport.Working(tr("Detecting mods …", "Erkenne Mods …")))
                val preview = when (val r = operations.track(tr("Analyzing ${instance.name}", "Analysiere ${instance.name}")) { importer.analyzeInstance(instance, PackTarget.MODRINTH) }) {
                    is Outcome.Ok -> r.value
                    is Outcome.Failure -> { set(instance, InstanceImport.Failed(r.error.message)); continue }
                }
                set(instance, InstanceImport.Working(tr("Creating pack …", "Erstelle Pack …")))
                val folder = withContext(Dispatchers.IO) { freeFolder(NewPackViewModel.folderNameFor(instance.name).ifBlank { "pack" }) }
                val request = ImportRequest(preview.token, packDir, folder, instance.name, preview.folders.filter { it.selectedByDefault }.map { it.name }.toSet())
                when (val r = operations.track(tr("Importing ${instance.name}", "Importiere ${instance.name}")) { importer.import(request) }) {
                    is Outcome.Ok -> { created += r.value; set(instance, InstanceImport.Done(r.value, preview.recognized.size, preview.localFiles.size)) }
                    is Outcome.Failure -> set(instance, InstanceImport.Failed(r.error.message))
                }
            }
            _selected.value = emptySet()
            _running.value = false
            if (created.isNotEmpty()) onImported(created)
        }
    }

    private fun set(instance: GameInstance, state: InstanceImport) = _progress.update { it + (instance.root to state) }

    /** "my-pack", or "my-pack-2", … if that folder is taken. */
    private fun freeFolder(base: String): String {
        packDir.createDirectories()
        fun free(name: String) = packDir.resolve(name).let { !it.exists() || (Files.isDirectory(it) && it.listDirectoryEntries().isEmpty()) }
        if (free(base)) return base
        return (2..999).map { "$base-$it" }.first(::free)
    }
}
