package dev.visualpakku.desktop.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
    data class Done(val pack: PackId, val recognized: Int, val local: Int, val name: String = pack.path.fileName.toString()) : InstanceImport
    data class Failed(val message: String) : InstanceImport
}

/**
 * First-run guide: finds launcher instances and imports the ones the user picks, one after another,
 * with the same analysis as the import wizard (Modrinth by hash, unknown jars as local files, configs).
 */
class OnboardingViewModel(
    private val discovery: InstanceDiscovery,
    private val importer: PakkuImporter,
    packDir: Path,
    private val operations: Operations,
    private val onImported: (List<PackId>) -> Unit,
    /** Names of packs already in the library, to mark instances that were imported before. */
    private val existingPackNames: Set<String> = emptySet(),
    /** Remember a new default folder for packs. */
    private val onPackDirChanged: (Path) -> Unit = {},
) : ViewModel() {
    /** The scan animation plays once per guide, not again when coming back to the step. */
    var scanShown by androidx.compose.runtime.mutableStateOf(false)
    /** The list's fade-in after the scan, also once. */
    var listShown = false

    /** The user agreed to look through their launchers (the search starts only then). */
    var searchAllowed = false

    /** Mods, size and when it was last changed or played (epoch ms, 0 if unknown), for the list. */
    data class InstanceStats(val mods: Int, val bytes: Long, val modified: Long = 0L)

    private val _packDir = MutableStateFlow(packDir)
    val packDir: StateFlow<Path> = _packDir.asStateFlow()
    fun setPackDir(dir: Path) { _packDir.value = dir; onPackDirChanged(dir) }

    private val _stats = MutableStateFlow<Map<Path, InstanceStats>>(emptyMap())
    val stats: StateFlow<Map<Path, InstanceStats>> = _stats.asStateFlow()

    /** Instances that already have a pack with the same name (probably imported before). */
    fun alreadyImported(instance: GameInstance) = existingPackNames.any { it.equals(instance.name, ignoreCase = true) }

    /** Packs created in this session, in order (for "Open" and the finish screen). */
    val imported: List<PackId> get() = _progress.value.values.filterIsInstance<InstanceImport.Done>().map { it.pack }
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
        scope.launch {
            val found = withContext(Dispatchers.IO) { discovery.discover() }
            _instances.value = found
            // pre-select what's new; instances that look imported already stay unchecked
            _selected.value = found.filter { !alreadyImported(it) && it.mcVersion != null }.map { it.root }.toSet()
            _stats.value = withContext(Dispatchers.IO) { found.associate { it.root to statsOf(it) } }
        }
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
                val request = ImportRequest(preview.token, _packDir.value, folder, instance.name, preview.folders.filter { it.selectedByDefault }.map { it.name }.toSet())
                when (val r = operations.track(tr("Importing ${instance.name}", "Importiere ${instance.name}")) { importer.import(request) }) {
                    is Outcome.Ok -> { created += r.value; set(instance, InstanceImport.Done(r.value, preview.recognized.size, preview.localFiles.size, instance.name)) }
                    is Outcome.Failure -> set(instance, InstanceImport.Failed(r.error.message))
                }
            }
            _selected.value = emptySet()
            _running.value = false
            if (created.isNotEmpty()) onImported(created)
        }
    }

    private fun set(instance: GameInstance, state: InstanceImport) = _progress.update { it + (instance.root to state) }

    private fun statsOf(instance: GameInstance): InstanceStats {
        val mods = instance.gameDir.resolve("mods").takeIf { Files.isDirectory(it) }
            ?.let { d -> runCatching { d.listDirectoryEntries().filter { it.fileName.toString().endsWith(".jar") } }.getOrDefault(emptyList()) }.orEmpty()
        // the newest of what changes when you play or edit it: the log, options, saves, mods, the folder itself
        val touched = listOf(instance.gameDir.resolve("logs/latest.log"), instance.gameDir.resolve("options.txt"), instance.gameDir.resolve("saves"),
            instance.gameDir.resolve("mods"), instance.gameDir, instance.root)
            .maxOfOrNull { runCatching { Files.getLastModifiedTime(it).toMillis() }.getOrDefault(0L) } ?: 0L
        return InstanceStats(mods.size, mods.sumOf { runCatching { Files.size(it) }.getOrDefault(0L) }, touched)
    }

    /** "my-pack", or "my-pack-2", … if that folder is taken. */
    private fun freeFolder(base: String): String {
        _packDir.value.createDirectories()
        fun free(name: String) = _packDir.value.resolve(name).let { !it.exists() || (Files.isDirectory(it) && it.listDirectoryEntries().isEmpty()) }
        if (free(base)) return base
        return (2..999).map { "$base-$it" }.first(::free)
    }
}
