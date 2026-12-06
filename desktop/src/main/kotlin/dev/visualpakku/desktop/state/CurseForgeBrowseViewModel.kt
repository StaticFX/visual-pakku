package dev.visualpakku.desktop.state

import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.curseforge.CurseForgeBrowse
import dev.visualpakku.core.curseforge.DownloadIdentifier
import dev.visualpakku.core.curseforge.DownloadWatcher
import dev.visualpakku.core.curseforge.DownloadedMod
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.desktop.i18n.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.name

/** One file the user downloaded while browsing. */
data class BrowseItem(val fileName: String, val state: BrowseState)

sealed interface BrowseState {
    data object Checking : BrowseState
    /** In the changes: as a Modrinth project ([asModrinth]) or as a local file. */
    data class Added(val mod: DownloadedMod, val changeKey: String, val asModrinth: Boolean, val warning: String? = null,
        /** Added as the CurseForge project it was downloaded from. */
        val asCurseForge: Boolean = false) : BrowseState
    /** Not added automatically, e.g. made for another loader. */
    data class NeedsDecision(val mod: DownloadedMod, val reason: String) : BrowseState
    data class AlreadyInPack(val mod: DownloadedMod, val name: String) : BrowseState
    data class Undone(val mod: DownloadedMod) : BrowseState
    data class Failed(val message: String) : BrowseState
}

/**
 * "Search CurseForge in the browser": opens curseforge.com preset for the pack, watches the
 * Downloads folder and stages every downloaded mod into the pack's changes.
 */
class CurseForgeBrowseViewModel(
    val details: PackDetails,
    private val changes: ChangesViewModel,
    private val openUrl: (String) -> Unit,
    /** Downloads are copied here, so deleting them from Downloads doesn't break the change. */
    private val stagingDir: Path,
    val watchedDirs: List<Path> = ManualDownloads.defaultDownloadDirs(),
    /** Turns a download into a proper CurseForge project (no API key needed); null: local files only. */
    private val resync: dev.visualpakku.core.resync.PackResync? = null,
) : ViewModel() {
    private val pack = details.summary
    val mcVersion: String? = pack.mcVersions.firstOrNull()
    val loader: dev.visualpakku.core.model.Loader? = pack.loaders.firstOrNull()

    private val _items = MutableStateFlow<List<BrowseItem>>(emptyList())
    val items: StateFlow<List<BrowseItem>> = _items.asStateFlow()

    private val _kind = MutableStateFlow(ProjectKind.MOD)
    val kind: StateFlow<ProjectKind> = _kind.asStateFlow()

    private val watcher = DownloadWatcher(watchedDirs)

    init {
        scope.launch {
            while (true) {
                watcher.poll().forEach { handle(it) }
                delay(700)
            }
        }
    }

    fun setKind(k: ProjectKind) { _kind.value = k }

    /** Opens curseforge.com with the pack's version, loader and the chosen kind preset. */
    fun openCurseForge(query: String? = null) =
        openUrl(CurseForgeBrowse.searchUrl(query, mcVersion, loader?.name, _kind.value))

    private fun set(fileName: String, state: BrowseState) = _items.update { list ->
        if (list.any { it.fileName == fileName }) list.map { if (it.fileName == fileName) it.copy(state = state) else it }
        else listOf(BrowseItem(fileName, state)) + list
    }

    private suspend fun handle(file: Path) {
        val name = file.name
        set(name, BrowseState.Checking)
        val mod = runCatching { DownloadIdentifier.identify(file) }.getOrElse {
            set(name, BrowseState.Failed(it.message ?: tr("Couldn't read the file", "Datei konnte nicht gelesen werden"))); return
        }
        // keep our own copy: the change copies it into the pack only when applied
        val copy = runCatching {
            stagingDir.createDirectories()
            Files.copy(file, stagingDir.resolve(name), StandardCopyOption.REPLACE_EXISTING)
        }.getOrElse { set(name, BrowseState.Failed(it.message ?: "copy failed")); return }
        val staged = mod.copy(file = copy)

        existing(staged)?.let { set(name, BrowseState.AlreadyInPack(staged, it)); return }
        if (staged.kind == ProjectKind.MOD && !DownloadIdentifier.fitsLoader(staged.loaders, loader?.name)) {
            set(name, BrowseState.NeedsDecision(staged, tr(
                "Made for ${staged.loaders.joinToString { loaderName(it) }}, this pack uses ${loader?.displayName}.",
                "Für ${staged.loaders.joinToString { loaderName(it) }} gemacht, dieses Pack nutzt ${loader?.displayName}.")))
            return
        }
        add(name, staged)
    }

    private suspend fun add(name: String, mod: DownloadedMod) {
        // a pack that only targets CurseForge can't take Modrinth projects
        val useModrinth = mod.modrinth != null && pack.target != PackTarget.CURSEFORGE
        // came from a curseforge.com page and Modrinth isn't the pick: link it to that CurseForge project
        val cf = mod.curseForge?.slug?.takeIf { !useModrinth && resync != null }?.let { slug ->
            (resync!!.prepareCurseForgeDownload(mod.file, slug, mod.curseForge?.fileId, mod.kind) as? dev.visualpakku.core.Outcome.Ok)?.value
        }
        val change = when {
            cf != null -> Change.Resync(cf, tr("Add ${mod.file.name} from CurseForge", "${mod.file.name} von CurseForge hinzufügen"))
            useModrinth -> Change.Add(mod.modrinth!!, mod.kind)
            else -> Change.AddLocalFile(mod.file, mod.kind, mod.side)
        }
        changes.add(pack.id, change)
        val warning = mcVersion?.takeIf { mod.modrinthGameVersions.isNotEmpty() && it !in mod.modrinthGameVersions }?.let {
            tr("This file is for Minecraft ${mod.modrinthGameVersions.takeLast(2).joinToString()}. The newest version for $it is added instead.",
                "Diese Datei ist für Minecraft ${mod.modrinthGameVersions.takeLast(2).joinToString()}. Stattdessen wird die neueste Version für $it hinzugefügt.")
        }
        set(name, BrowseState.Added(mod, change.key, useModrinth && cf == null, warning, asCurseForge = cf != null))
    }

    fun addAnyway(item: BrowseItem) {
        val mod = (item.state as? BrowseState.NeedsDecision)?.mod ?: (item.state as? BrowseState.Undone)?.mod ?: return
        scope.launch { add(item.fileName, mod) }
    }

    fun undo(item: BrowseItem) {
        val s = item.state as? BrowseState.Added ?: return
        changes.remove(pack.id, s.changeKey)
        set(item.fileName, BrowseState.Undone(s.mod))
    }

    /** How many of this session's downloads are in the changes. */
    val addedCount: Int get() = _items.value.count { it.state is BrowseState.Added }

    /** The project already in the pack, by Modrinth/CurseForge slug or file name. */
    private fun existing(mod: DownloadedMod): String? {
        val slugs = buildSet {
            mod.modrinth?.slugs?.values?.forEach { add(it.lowercase()) }
            mod.curseForge?.slug?.let { add(it.lowercase()) }
        }
        return details.projects.firstOrNull { p ->
            p.slugs.values.any { it.lowercase() in slugs } || p.fileName == mod.file.name
        }?.name
    }

    private fun loaderName(l: String) = dev.visualpakku.core.model.Loader(l, "").displayName
}
