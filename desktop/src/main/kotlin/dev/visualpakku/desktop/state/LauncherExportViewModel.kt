package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.export.ExportFormat
import dev.visualpakku.core.export.ExportProgress
import dev.visualpakku.core.export.PackExporter
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.launchers.LauncherControl
import dev.visualpakku.core.launchers.NewInstances
import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.core.sync.InstanceSyncer
import dev.visualpakku.core.sync.SyncResult
import dev.visualpakku.desktop.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path

/** Where the export wizard stands once it runs. */
sealed interface ExportRun {
    data class Working(val label: String, val fraction: Float? = null) : ExportRun
    /** A new Prism instance with the pack's files in it. [manualLeft] files still have to be downloaded in the browser. */
    data class InstanceReady(val instance: GameInstance, val result: SyncResult, val manualLeft: Int, val linked: Boolean) : ExportRun
    /**
     * A file the user imports in the launcher (none of them can be handed a file from outside).
     * [before]: the launcher's instances before the export, to tell the new one apart; [search]: looking for it.
     */
    data class FileReady(val launcher: LauncherKind, val file: Path, val before: Set<Path>, val search: InstanceSearch = InstanceSearch.Idle) : ExportRun
    /** The launcher's new instance was found and linked to the pack. */
    data class Linked(val instance: GameInstance) : ExportRun
    data class Failed(val message: String) : ExportRun
}

sealed interface InstanceSearch {
    data object Idle : InstanceSearch
    data object Searching : InstanceSearch
    /** Nothing new yet (the import isn't finished, or it went somewhere else). */
    data object NotFound : InstanceSearch
}

data class LauncherExportState(
    /** 0 launcher, 1 details, 2 install, 3 done. */
    val step: Int = 0,
    /** null while it's still being looked up. */
    val installed: Set<LauncherKind>? = null,
    val launcher: LauncherKind? = null,
    val name: String = "",
    val keepLinked: Boolean = true,
    /** Each installed launcher's folder as found on this computer (instances/profiles), null if none was found. */
    val found: Map<LauncherKind, Path?> = emptyMap(),
    /** Write where the launcher was found (Prism) or into Visual Pakku's exports folder (the others); off: [customFolder]. */
    val useDetectedFolder: Boolean = true,
    val customFolder: Path? = null,
    val exportsDir: Path? = null,
    val downloadsDir: Path? = java.nio.file.Path.of(System.getProperty("user.home"), "Downloads").takeIf { java.nio.file.Files.isDirectory(it) },
    val run: ExportRun? = null,
) {
    /** Where the selected launcher's export goes by default: Prism's instances, or the Downloads folder for a file. */
    val defaultFolder: Path? get() = when (launcher) {
        null -> null
        LauncherKind.PRISM -> found[LauncherKind.PRISM]
        else -> downloadsDir ?: exportsDir
    }
    val targetFolder: Path? get() = if (useDetectedFolder) defaultFolder else customFolder
}

/**
 * "Export to launcher": pick a launcher, set it up, put the pack in, then what to do there.
 * Prism gets a real instance (written and optionally linked); the Modrinth App and GDLauncher get an
 * .mrpack they open themselves; CurseForge a zip to import by hand.
 */
class LauncherExportViewModel(
    val pack: PackSummary,
    private val discovery: InstanceDiscovery,
    private val syncer: InstanceSyncer,
    private val settings: SettingsStore,
    private val operations: Operations,
    private val exporter: PackExporter,
    val launchers: LauncherControl,
    private val exportsDir: Path,
) : ViewModel() {
    private val _state = MutableStateFlow(LauncherExportState(name = pack.name, exportsDir = exportsDir))
    val state: StateFlow<LauncherExportState> = _state.asStateFlow()

    init {
        scope.launch {
            val (installed, folders) = withContext(Dispatchers.IO) {
                val installed = KINDS.filter { launchers.executable(it) != null }.toSet()
                installed to installed.associateWith { folderOf(it) }
            }
            _state.update { it.copy(installed = installed, found = folders, launcher = it.launcher ?: KINDS.firstOrNull { k -> k in installed }) }
        }
    }

    fun choose(kind: LauncherKind) = _state.update {
        if (it.launcher == kind) it else it.copy(launcher = kind, useDetectedFolder = true, customFolder = null)
    }
    fun setUseDetectedFolder(on: Boolean) = _state.update { it.copy(useDetectedFolder = on) }
    fun setCustomFolder(dir: Path) = _state.update { it.copy(customFolder = dir, useDetectedFolder = false) }

    private fun folderOf(kind: LauncherKind): Path? = when (kind) {
        LauncherKind.PRISM -> discovery.prismInstancesFolder()
        LauncherKind.CURSEFORGE -> discovery.curseForgeInstanceDirs().firstOrNull { java.nio.file.Files.isDirectory(it) }
        LauncherKind.MODRINTH_APP -> discovery.modrinthProfileDirs().firstOrNull { java.nio.file.Files.isDirectory(it) }
        LauncherKind.GDLAUNCHER -> discovery.gdLauncherInstanceDirs().firstOrNull { java.nio.file.Files.isDirectory(it) }
        LauncherKind.FOLDER -> null
    }
    fun setName(name: String) = _state.update { it.copy(name = name) }
    fun setKeepLinked(on: Boolean) = _state.update { it.copy(keepLinked = on) }

    fun goTo(step: Int) = _state.update { s ->
        // only back, and not away from a running install
        if (step < s.step && s.run !is ExportRun.Working) s.copy(step = step, run = null) else s
    }

    fun next() = _state.update { s -> if (s.step == 0 && s.launcher != null) s.copy(step = 1) else s }

    fun start() {
        val s = _state.value
        val kind = s.launcher ?: return
        val folder = s.targetFolder ?: return
        if (s.run is ExportRun.Working) return
        _state.update { it.copy(step = 2, run = ExportRun.Working(tr("Starting …", "Starte …"))) }
        scope.launch {
            val result = if (kind == LauncherKind.PRISM) intoPrism(s.name.trim().ifBlank { pack.name }, s.keepLinked, folder) else asFile(kind, folder)
            _state.update { it.copy(step = if (result is ExportRun.Failed) 2 else 3, run = result) }
        }
    }

    private suspend fun intoPrism(name: String, link: Boolean, folder: Path): ExportRun {
        working(tr("Creating the Prism instance …", "Lege die Prism-Instanz an …"))
        val inst = when (val r = withContext(Dispatchers.IO) { NewInstances.prism(discovery, pack, name, folder) }) {
            is Outcome.Ok -> r.value
            is Outcome.Failure -> return ExportRun.Failed(r.error.message)
        }
        if (link) settings.write(settings.read().let { it.copy(syncTargets = it.syncTargets + (pack.id.value to inst.root.toString())) })
        working(tr("Working out the files …", "Ermittle die Dateien …"))
        val syncConfigs = settings.read().instanceOptions[pack.id.value]?.syncConfigs ?: true
        val plan = when (val r = syncer.plan(pack, inst, syncConfigs)) {
            is Outcome.Ok -> r.value
            is Outcome.Failure -> return ExportRun.Failed(r.error.message)
        }
        plan.blockedReason?.let { syncer.discard(plan.token); return ExportRun.Failed(it) }
        val manual = plan.changes.count { it.kind == ChangeKind.MANUAL }
        working(tr("Installing the pack …", "Installiere das Pack …"), 0f)
        val applied = operations.track(tr("Installing ${pack.name} in Prism", "Installiere ${pack.name} in Prism")) {
            syncer.apply(plan.token) { done, total ->
                if (total > 0) working(tr("Installing the pack …", "Installiere das Pack …"), done.toFloat() / total)
            }
        }
        return when (applied) {
            is Outcome.Ok -> ExportRun.InstanceReady(inst, applied.value, manual, link)
            is Outcome.Failure -> ExportRun.Failed(applied.error.message)
        }
    }

    private suspend fun asFile(kind: LauncherKind, folder: Path): ExportRun {
        val before = withContext(Dispatchers.IO) { discovery.discover().filter { it.launcher == kind }.map { it.root }.toSet() }
        val format = if (kind == LauncherKind.CURSEFORGE) ExportFormat.CURSEFORGE else ExportFormat.MODRINTH
        working(tr("Exporting ${format.displayName} …", "Exportiere ${format.displayName} …"), 0f)
        val r = operations.track(tr("Exporting for ${kind.displayName}", "Exportiere für ${kind.displayName}")) {
            exporter.export(pack.id, format, folder) { p -> working(phaseLabel(p), p.fraction) }
        }
        return when (r) {
            is Outcome.Failure -> ExportRun.Failed(r.error.message)
            is Outcome.Ok -> {
                // the launchers don't import a file handed to them, the user does it there
                withContext(Dispatchers.IO) { launchers.open(kind) }
                ExportRun.FileReady(kind, r.value.file, before)
            }
        }
    }

    /**
     * Looks for the instance the launcher made from the file: one that wasn't there before the export,
     * else one named like the pack or the file. Found: it's linked to the pack.
     */
    fun findNewInstance() {
        val ready = _state.value.run as? ExportRun.FileReady ?: return
        if (ready.search == InstanceSearch.Searching) return
        _state.update { it.copy(run = ready.copy(search = InstanceSearch.Searching)) }
        scope.launch {
            val candidates = withContext(Dispatchers.IO) { discovery.discover().filter { it.launcher == ready.launcher } }
            val names = setOf(pack.name, ready.file.fileName.toString(), ready.file.fileName.toString().substringBeforeLast('.')).map { it.lowercase() }
            val found = candidates.filter { it.root !in ready.before }.maxByOrNull { runCatching { java.nio.file.Files.getLastModifiedTime(it.root).toMillis() }.getOrDefault(0L) }
                ?: candidates.firstOrNull { it.name.lowercase() in names }
            if (found == null) {
                _state.update { s -> (s.run as? ExportRun.FileReady)?.let { s.copy(run = it.copy(search = InstanceSearch.NotFound)) } ?: s }
                return@launch
            }
            settings.write(settings.read().let { it.copy(syncTargets = it.syncTargets + (pack.id.value to found.root.toString())) })
            _state.update { it.copy(run = ExportRun.Linked(found)) }
        }
    }

    private fun working(label: String, fraction: Float? = null) = _state.update { it.copy(run = ExportRun.Working(label, fraction)) }

    private fun phaseLabel(p: ExportProgress) = when (p.phase) {
        ExportProgress.Phase.READING -> tr("Reading the pack …", "Lese das Pack …")
        ExportProgress.Phase.DOWNLOADING -> if (p.total > 0) tr("Downloading files ${p.done} / ${p.total} …", "Lade Dateien ${p.done} / ${p.total} …") else tr("Downloading files …", "Lade Dateien …")
        ExportProgress.Phase.PACKING -> tr("Packing …", "Packe …")
        ExportProgress.Phase.COPYING -> tr("Copying …", "Kopiere …")
    }

    companion object {
        val KINDS = listOf(LauncherKind.PRISM, LauncherKind.MODRINTH_APP, LauncherKind.GDLAUNCHER, LauncherKind.CURSEFORGE)
    }
}
