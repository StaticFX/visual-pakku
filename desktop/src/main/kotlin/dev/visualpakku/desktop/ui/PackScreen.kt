package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.ui.studio.PackOutliner
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.border
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.layout.onPlaced
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.positionInParent
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.model.DependencyEdge
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.state.PackState
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import dev.visualpakku.core.configs.ConfigCatalog
import dev.visualpakku.core.configs.ConfigFile
import dev.visualpakku.core.git.GitStatus
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.issues.IssueDelta
import dev.visualpakku.core.issues.IssueSeverity
import dev.visualpakku.core.issues.PackIssue
import dev.visualpakku.core.library.PackIcon
import dev.visualpakku.core.listing.ProjectFacet
import dev.visualpakku.core.listing.ProjectFilter
import dev.visualpakku.core.listing.ProjectSort
import dev.visualpakku.core.listing.ProjectState
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.core.sync.InstanceDuplicate
import dev.visualpakku.core.sync.LoaderSync
import dev.visualpakku.desktop.state.LoaderInfo
import dev.visualpakku.desktop.state.Pending
import dev.visualpakku.desktop.theme.BlockMetrics
import dev.visualpakku.desktop.theme.PixelLabel
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.Spacing
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** A tab's icon, for the side navigation of a pack being built (the tab bar draws its own, with the loader's mark). */
private fun tabIcon(tab: PackTab, @Suppress("UNUSED_PARAMETER") loader: String?) = when (tab) {
    PackTab.MODS -> Icons.Package; PackTab.RESOURCES -> Icons.Layers; PackTab.GRAPH -> Icons.Link2
    PackTab.CONFIGS -> Icons.Settings; PackTab.KEYS -> Icons.Keyboard; PackTab.LOADER -> Icons.Box; PackTab.GIT -> Icons.Clock; else -> Icons.Settings
}

/** The mod list by on/off in the linked instance. */
private enum class SwitchFacet { ALL, ON, OFF }

private enum class PackTab {
    MODS, RESOURCES, GRAPH, CONFIGS, KEYS, LOADER, GIT, EXPORT, INSTANCE;

    val label: String get() = when (this) {
        MODS -> tr("Mods", "Mods")
        RESOURCES -> tr("Resources", "Ressourcen")
        GRAPH -> tr("Dependencies", "Abhängigkeiten")
        CONFIGS -> tr("Configs", "Configs")
        KEYS -> tr("Keybinds", "Keybinds")
        LOADER -> tr("Loader", "Loader")
        GIT -> tr("History", "Verlauf")
        EXPORT -> tr("Export", "Export")
        INSTANCE -> tr("Instance settings", "Instanz-Einstellungen")
    }

    /** Pages opened from the header, not tabs. */
    val hidden: Boolean get() = this == EXPORT || this == INSTANCE
}

/** Dependency data and selection for the pack screen. */
class PackSelection(
    val graph: DependencyGraph? = null,
    val issues: List<PackIssue>? = null,
    val selected: String? = null,
    val onSelect: (String?) -> Unit = {},
    val onAddDependency: (DependencyEdge) -> Unit = {},
    val pending: Pending = Pending(),
    /** Problems the staged changes would introduce/fix. */
    val pendingIssues: IssueDelta? = null,
    val onShowChanges: () -> Unit = {},
    /** When projects were added (git history), for sorting and display. */
    val addedDates: Map<String, Long> = emptyMap(),
    /** The pack's git state, shown in the header like "uncommitted changes". */
    val gitStatus: GitStatus? = null,
    /** Better sources found in the background (resync). */
    val sources: ResyncResult? = null,
    val onLinkSources: (List<ResyncFinding>) -> Unit = {},
    /** The launcher instance this pack was exported to last, and how far it is behind. */
    val launcherLink: LauncherLink? = null,
    /** What's still open before playing (git, cart, launcher). */
    val todo: List<PlayTodo> = emptyList(),
    /** Where the pack's changes are, from the game to GitHub. */
    val flow: PackFlowState? = null,
    val flowActions: PackFlowActions = PackFlowActions(),
    /** The Pakku settings of the project open in the detail panel. */
    val pakkuSettings: ((ProjectEntry) -> PakkuSettingsActions)? = null,
    /** Links a project to a platform project the user names; returns why it didn't work. */
    val onLinkLookup: suspend (ProjectEntry, Platform, String) -> String? = { _, _, _ -> null },
    val hasCurseForgeKey: Boolean = false,
    /** The page of what a background finding found. */
    val sourcePage: (ResyncFinding) -> String? = { null },
    /** Modrinth (and CurseForge, with a key) projects that might be this one, by name. */
    val onSearchSources: suspend (ProjectEntry) -> SourceSearch = { SourceSearch(emptyList()) },
    /** Mod ids per project from what's stored about their jars (for matching config files). */
    val configModIds: suspend () -> Map<String, Set<String>> = { emptyMap() },
    /** The linked instance's game folder, for configs only it has. */
    val instanceDir: Path? = null,
    /** A config file was taken into the pack (the instance comparison and Git status are stale). */
    val onConfigSaved: () -> Unit = {},
    /** Config edits in the change list: relative path → new text. */
    val configChanges: Map<String, String> = emptyMap(),
    /** Puts a config edit into the change list (text null: drops it). */
    val onConfigChange: (ConfigFile, String?, Int) -> Unit = { _, _, _ -> },
    /** The pack's loader version and what the mods require of it. */
    val loader: LoaderInfo? = null,
    /** A loader version in the changes, not applied yet. */
    val plannedLoader: String? = null,
    val onSetLoader: (String) -> Unit = {},
    /** Set when Studio shows this pack: its workspace (side navigation, modules) instead of the player view. */
    val studio: dev.visualpakku.desktop.ui.studio.StudioHost? = null,
    /** For previews/tests: the graph starts focused on this project. */
    val initialGraphFocus: String? = null,
    /** For previews/tests: the Configs tab starts on this project's file. */
    val initialConfigFocus: String? = null,
)

/**
 * Something to do before playing ("3 new commits on GitHub · Pull"). Either opens a tab of the pack
 * ([tab], e.g. "GIT") or runs [onClick].
 */
data class PlayTodo(
    val icon: ImageVector,
    val text: String,
    val action: String,
    val tab: String? = null,
    val onClick: (() -> Unit)? = null,
)

/** "Linked to Prism: My Instance · 3 changes not exported". [pending] null while comparing. */
data class LauncherLink(
    val launcher: LauncherKind, val instanceName: String, val pending: Int?,
    /** Mods, resource packs and shaders in the instance that aren't part of the pack (not disabled ones). */
    val untracked: List<String> = emptyList(),
    /** How each pack file looks in the instance, by project id and by file name. */
    val states: Map<String, ChangeKind> = emptyMap(),
    /** Files the pack put into the instance earlier but no longer has (removed on the next update). */
    val removed: List<String> = emptyList(),
    /** Mods that are in the instance's mods folder more than once. */
    val duplicates: List<InstanceDuplicate> = emptyList(),
    /** The instance runs another loader version than the pack's; counted in [pending]. */
    val loader: LoaderSync? = null,
)

/** Pack-level callbacks wired to the PackViewModel. */
class PackScreenActions(
    val onRetry: () -> Unit,
    val onOpenFolder: () -> Unit,
    val onCheckUpdates: () -> Unit,
    val onApplyUpdates: (Set<String>) -> Unit,
    val onAddLocalFile: () -> Unit,
    val onSaveInfo: (name: String, version: String, author: String) -> Unit,
    val onRevealFolder: () -> Unit,
    val onOpenSearch: () -> Unit,
    val onOpenSync: () -> Unit,
    val onOpenUpdates: () -> Unit = {},
    val onOpenIssues: () -> Unit = {},
    val project: ProjectActions,
    val onNewPack: () -> Unit = {},
    val onImport: () -> Unit = {},
    val exportTab: @Composable () -> Unit = {},
    /** Search curseforge.com in the browser and pick up the downloads. */
    val onBrowseCurseForge: () -> Unit = {},
    /** "Add mods → GitHub"; null hides it. */
    val gitHub: GitHubAdd? = null,
    /** The same, searching for [query] right away. */
    val onFindOnCurseForge: (String) -> Unit = {},
    /** Modrinth search in the app for [query]. */
    val onSearchFor: (String) -> Unit = {},
    val gitTab: @Composable () -> Unit = {},
    /** The linked instance's settings page. */
    val instanceTab: @Composable () -> Unit = {},
    /** The pack's Keys tab (the user's keybinds in its instance). */
    val keysTab: @Composable () -> Unit = {},
    val onChangeIcon: () -> Unit = {},
    /** Compare a launcher instance with the pack: which files are missing there. */
    val onCheckInstance: () -> Unit = {},
    /** Set when the pack has a GitHub remote. */
    val onShare: (() -> Unit)? = null,
    /** "Save version": the save wizard; null falls back to the History tab. */
    val onSaveVersion: (() -> Unit)? = null,
    val onRemoveFromList: () -> Unit = {},
    /** Export, but go to the launcher picker instead of the linked instance. */
    val onExportElsewhere: () -> Unit = {},
    /** A jar/zip dropped onto the list. */
    val onDropFile: (Path) -> Unit = {},
    val onDeletePack: () -> Unit = {},
    val onRemoveIcon: () -> Unit = {},
)

@Composable
fun PackScreen(
    state: PackState, updates: UpdatesState, busy: Set<String>, actions: PackScreenActions,
    meta: Map<String, ProjectMeta> = emptyMap(),
    /** For previews/tests: which tab to start on. */
    initialTab: String? = null,
    selection: PackSelection = PackSelection(),
    /** For previews/tests: start with this filter. */
    initialFilter: ProjectFilter? = null,
    /** The pack's name while it loads, so its header can already stand where it will be. */
    loadingName: String? = null,
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (state) {
            PackState.NoSelection -> Welcome(actions)

            is PackState.Loading -> PackLoading(state.id, loadingName)

            is PackState.Error -> CenteredMessage(tr("Pack could not be loaded", "Pack konnte nicht geladen werden"), state.message, icon = Icons.TriangleAlert) {
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onRetry) { IconLabel(Icons.RefreshCw, tr("Try again", "Erneut versuchen")) }
            }

            is PackState.Success -> AnimatedContent(
                targetState = state.details,
                transitionSpec = { with(Motion) { fadeThrough() } },
                contentKey = { it.summary.id },
            ) { details -> PackContent(details, updates, busy, actions, meta, initialTab, selection, initialFilter) }
        }
    }
}

@Composable
private fun PackContent(
    details: PackDetails, updates: UpdatesState, busy: Set<String>, actions: PackScreenActions,
    meta: Map<String, ProjectMeta>, initialTab: String?, selection: PackSelection,
    initialFilter: ProjectFilter? = null,
) {
    val selectedProject = selection.selected?.let(details::projectById)
    // left click opens a project's page, right click its menu; editing is a window over the screen
    var modrinthPage by remember { mutableStateOf<ProjectEntry?>(null) }
    var curseForgePage by remember { mutableStateOf<ProjectEntry?>(null) }
    var linking by remember { mutableStateOf<Pair<ProjectEntry, Platform>?>(null) }
    var findingSources by remember { mutableStateOf<ProjectEntry?>(null) }
    val rows = actions.project.let { p ->
        ProjectActions(
            onSideChange = p.onSideChange, onRemove = p.onRemove, onUpdate = p.onUpdate, onSelect = p.onSelect, onLinkSource = p.onLinkSource, onPin = p.onPin,
            onChooseVersion = p.onChooseVersion,
            onOpenPage = { e ->
                when {
                    Platform.MODRINTH in e.slugs -> modrinthPage = e
                    Platform.CURSEFORGE in e.slugs -> curseForgePage = e
                    else -> selection.onSelect(e.id)
                }
            },
            onEdit = { e -> selection.onSelect(e.id) },
            onLinkTo = { e ->
                // the platform it doesn't have yet (Modrinth first)
                linking = e to (if (Platform.MODRINTH in e.slugs) Platform.CURSEFORGE else Platform.MODRINTH)
            },
            onFindSources = { e -> findingSources = e },
        )
    }
    Box(Modifier.fillMaxSize()) {
    PackContentMain(details, updates, busy, actions, meta, initialTab, selection, initialFilter, rows)
    selectedProject?.let { p ->
        Modal({ selection.onSelect(null) }, width = 560.dp) {
            ProjectDetailPanel(
                p, details, meta[p.id], selection.graph,
                onClose = { selection.onSelect(null) },
                onSelect = { selection.onSelect(it) },
                onAddDependency = selection.onAddDependency,
                pakku = selection.pakkuSettings?.invoke(p),
                modifier = Modifier.heightIn(max = 640.dp),
                width = null,
            )
        }
    }
    modrinthPage?.let { e -> ModrinthPageModal(e.slugs[Platform.MODRINTH]!!, e.name, onClose = { modrinthPage = null }) }
    curseForgePage?.let { e ->
        val slug = e.slugs[Platform.CURSEFORGE]!!
        CurseForgeOpenConfirm(e.name, "https://www.curseforge.com/minecraft/${dev.visualpakku.core.curseforge.CurseForgeBrowse.classSlug(e.kind)}/$slug") { curseForgePage = null }
    }
    findingSources?.let { e ->
        FindSourcesDialog(e, details,
            found = selection.sources?.findings?.firstOrNull { f ->
                when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId == e.id; is ResyncFinding.AlsoOnPlatform -> f.projectId == e.id }
            },
            onLinkFound = { f -> selection.onLinkSources(listOf(f)) },
            search = selection.onSearchSources,
            onLink = { pl, slug -> selection.onLinkLookup(e, pl, slug) },
            hasCurseForgeKey = selection.hasCurseForgeKey,
            onBrowseCurseForge = { actions.onFindOnCurseForge(e.name) },
            foundPage = selection.sources?.findings?.firstOrNull { f ->
                when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId == e.id; is ResyncFinding.AlsoOnPlatform -> f.projectId == e.id }
            }?.let(selection.sourcePage),
            onLinkByHand = { findingSources = null; linking = e to (if (Platform.MODRINTH in e.slugs) Platform.CURSEFORGE else Platform.MODRINTH) },
            onClose = { findingSources = null })
    }
    linking?.let { (e, platform) ->
        LinkProjectDialog(e, platform, selection.hasCurseForgeKey,
            onLookup = { pl, input -> selection.onLinkLookup(e, pl, input) },
            onFindOnCurseForge = { actions.onFindOnCurseForge(e.name) },
            onClose = { linking = null })
    }
    }
}

@Composable
private fun PackContentMain(
    details: PackDetails, updates: UpdatesState, busy: Set<String>, actions: PackScreenActions,
    meta: Map<String, ProjectMeta>, initialTab: String?, selection: PackSelection,
    initialFilter: ProjectFilter? = null,
    rows: ProjectActions = actions.project,
) {
    var tab by remember(details.summary.id) { mutableStateOf(initialTab?.takeUnless { it.startsWith("studio:") }?.let(PackTab::valueOf) ?: PackTab.MODS) }
    // a Studio tool's page (building only), e.g. "identity"
    var studioPage by remember(details.summary.id) { mutableStateOf(initialTab?.takeIf { it.startsWith("studio:") }?.removePrefix("studio:")) }
    var listFilter by remember(details.summary.id) { mutableStateOf(initialFilter ?: ProjectFilter()) }
    var addOpen by remember { mutableStateOf(false) }
    val filter = listFilter.text
    val searchFocus = remember { FocusRequester() }
    var lastTyped by remember { mutableStateOf(0L) }

    // right click → "Show in dependency graph": the graph opens focused on that project; it isn't
    // selected (that would open its detail panel, like a left click)
    var graphFocus by remember(details.summary.id) { mutableStateOf(selection.initialGraphFocus) }
    // right click → "Edit config": the Configs tab with that mod's file; unsaved edits live as long as the pack is open
    var configFocus by remember(details.summary.id) { mutableStateOf(selection.initialConfigFocus) }
    val withConfigs by produceState(emptySet<String>(), details) {
        value = withContext(Dispatchers.IO) {
            ConfigCatalog.list(details.summary.id.path, details.projects, runCatching { selection.configModIds() }.getOrDefault(emptyMap()))
                .mapNotNull { it.projectId }.toSet()
        }
    }
    val listRows = remember(rows, withConfigs) {
        rows.extended(
            showInGraph = { p -> graphFocus = p.id; tab = PackTab.GRAPH },
            editConfig = { p -> configFocus = p.id; tab = PackTab.CONFIGS },
            hasConfig = { p -> p.id in withConfigs },
        )
    }
    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    val resources = details.projects.filter { it.kind != ProjectKind.MOD }
    val available = (updates as? UpdatesState.Checked)?.available.orEmpty()

    // Studio: the project's dashboard, or one page opened from it full size (with a bar back)
    var studioDash by remember(details.summary.id) { mutableStateOf(initialTab == null) }
    val dashTick = selection.studio?.dashboardTick ?: 0
    var seenTick by remember(details.summary.id) { mutableStateOf(dashTick) }
    if (dashTick != seenTick) { seenTick = dashTick; studioDash = true }
    val openStudioKey: (String) -> Unit = { key ->
        studioDash = key == "studio:${dev.visualpakku.desktop.ui.studio.OVERVIEW_PAGE}"
        if (studioDash) Unit
        else if (key.startsWith("studio:")) studioPage = key.removePrefix("studio:") else { studioPage = null; tab = PackTab.valueOf(key) }
    }
    val loaderName = details.summary.loaders.firstOrNull()?.name
    val dashPages = if (selection.studio == null) emptyList() else PackTab.entries.filter { !it.hidden }.map { t ->
        val (status, attention) = when (t) {
            PackTab.MODS -> (trn(mods.size, "1 mod", "${mods.size} mods", "1 Mod", "${mods.size} Mods") +
                if (available.isNotEmpty()) " · " + trn(available.size, "1 update", "${available.size} updates", "1 Update", "${available.size} Updates") else "") to available.isNotEmpty()
            PackTab.RESOURCES -> trn(resources.size, "1 pack or shader", "${resources.size} packs and shaders", "1 Pack oder Shader", "${resources.size} Packs und Shader") to false
            PackTab.GRAPH -> tr("What needs what", "Was was braucht") to false
            PackTab.CONFIGS -> tr("Every mod's settings", "Die Einstellungen jeder Mod") to false
            PackTab.KEYS -> tr("Current, global, pack defaults", "Aktuell, global, Pack-Standard") to false
            PackTab.LOADER -> (details.summary.mcVersions.map { "Minecraft $it" } + details.summary.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString(" · ") to false
            PackTab.GIT -> tr("Saved versions, sharing", "Gesicherte Versionen, Teilen") to false
            else -> "" to false
        }
        dev.visualpakku.desktop.ui.studio.DashPage(t.name, tabIcon(t, loaderName), t.label, status, attention)
    } + dev.visualpakku.desktop.ui.studio.DashPage("studio:${dev.visualpakku.desktop.ui.studio.RELEASES_PAGE}", Icons.Upload, tr("Releases", "Veröffentlichungen"),
        selection.studio.releases?.releases?.firstOrNull()?.let { tr("${it.tag} in the library", "${it.tag} in der Bibliothek") } ?: tr("Not released yet", "Noch nicht veröffentlicht"))

    // the two sides of the link (see PackStatus.kt); the pack-tab actions are resolved here
    val flow = selection.flow
    var reviewSources by remember { mutableStateOf(false) }
    val flowActions = selection.flowActions.let { a ->
        PackFlowActions(
            onLinkInstance = a.onLinkInstance, onCheckInstance = a.onCheckInstance, onTakeIntoPack = a.onTakeIntoPack,
            onExport = a.onExport, onReviewPlanned = a.onReviewPlanned, onShare = a.onShare, onGetNew = a.onGetNew,
            onOpenProblems = a.onOpenProblems,
            // updates are handled in the list: show the mods that have one
            onOpenUpdates = {
                tab = PackTab.MODS
                listFilter = listFilter.copy(states = setOf(ProjectState.UPDATE_AVAILABLE))
            }, onOpenInstanceFolder = a.onOpenInstanceFolder,
            onInstallElsewhere = a.onInstallElsewhere, onPlay = a.onPlay, onFixDuplicates = a.onFixDuplicates,
            onInstanceSettings = a.onInstanceSettings?.let { { tab = PackTab.INSTANCE } },
            // saving and putting online happen in the History tab
            onSave = actions.onSaveVersion ?: { tab = PackTab.GIT }, onSetUpOnline = { tab = PackTab.GIT },
            // first a look at what was found, then linking what's ticked
            onLinkSources = { reviewSources = true },
        )
    }
    // Studio: the tabs (the pack, then each module) and where the Pack tab was last
    val studioModes = selection.studio?.let { st ->
        listOf(dev.visualpakku.desktop.ui.studio.StudioMode("pack", Icons.Box, tr("Pack", "Pack"))) + st.entries.filter { it.enabled }.map { e ->
            dev.visualpakku.desktop.ui.studio.StudioMode("studio:${e.id}", e.module.icon ?: Icons.Box, e.module.descriptor.name, locked = !e.ready)
        }
    }.orEmpty()
    val inPackTab = studioPage.let { it == null || it == dev.visualpakku.desktop.ui.studio.RELEASES_PAGE }
    val packKey = when { studioDash -> "studio:${dev.visualpakku.desktop.ui.studio.OVERVIEW_PAGE}"; studioPage == dev.visualpakku.desktop.ui.studio.RELEASES_PAGE -> "studio:${dev.visualpakku.desktop.ui.studio.RELEASES_PAGE}"; else -> tab.name }
    var lastPackKey by remember(details.summary.id) { mutableStateOf("studio:${dev.visualpakku.desktop.ui.studio.OVERVIEW_PAGE}") }
    if (inPackTab) lastPackKey = packKey
    val studioModeKey = if (inPackTab) "pack" else "studio:$studioPage"
    val onStudioMode: (String) -> Unit = { k -> if (k == "pack") openStudioKey(lastPackKey) else openStudioKey(k) }

    // everything above the list (cards, banner, tabs, toolbar) takes the height it needs and stays
    // put; the tab's content gets the rest, and only the list in it scrolls
    // Studio is an editor: edge to edge, its panels bring their own spacing
    Column(Modifier.fillMaxSize().then(if (selection.studio != null) Modifier else Modifier.padding(horizontal = Spacing.pageH, vertical = Spacing.sm))) {
        val top: @Composable () -> Unit = { Column {
        var editInfo by remember { mutableStateOf(false) }
        if (reviewSources) {
            val open = selection.sources?.findings.orEmpty().filter { f ->
                val id = when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId; is ResyncFinding.AlsoOnPlatform -> f.projectId }
                id !in selection.pending.linking
            }
            SourcesReviewDialog(open, pageOf = selection.sourcePage, onLink = { picked -> selection.onLinkSources(picked); reviewSources = false }) { reviewSources = false }
        }
        var confirmDelete by remember { mutableStateOf(false) }
        var modpackDialog by remember { mutableStateOf(false) }
        val hasIcon = remember(details.summary.id, PackIcons.version) { PackIcon.of(details.summary.id.path) != null }
        // in Studio: the project's own header; in the library: the pack and its launcher
        if (selection.studio != null) dev.visualpakku.desktop.ui.studio.StudioTitleBar(details, selection.studio, studioModes, studioModeKey, onStudioMode,
            onBack = selection.studio.onClose, onEditInfo = { editInfo = true }, onChangeIcon = actions.onChangeIcon)
        else LinkedHeader(details, flow ?: PackFlowState(), flowActions, PackCardActions(
            onEditInfo = { editInfo = true }, onChangeIcon = actions.onChangeIcon,
            onExportFile = { tab = PackTab.EXPORT }, onOpenFolder = actions.onRevealFolder,
            onRemoveIcon = actions.onRemoveIcon.takeIf { hasIcon },
            onRemoveFromList = actions.onRemoveFromList, onDelete = { confirmDelete = true },
            modpack = LocalBase.current?.name, onModpack = { modpackDialog = true }.takeIf { LocalModpackLinking.current != null }))
        if (modpackDialog) LocalBase.current?.let { b ->
            UnlinkDialog(b.name, onConfirm = { modpackDialog = false; b.onUnlink() }, onDismiss = { modpackDialog = false })
        } ?: LocalModpackLinking.current?.let { linking ->
            LinkModpackDialog(details.summary.name, details.summary.mcVersions.firstOrNull(), linking,
                onDone = { modpackDialog = false }, onDismiss = { modpackDialog = false })
        }
        if (editInfo) EditInfoDialog(details, onSave = { n, v, a -> actions.onSaveInfo(n, v, a); editInfo = false }) { editInfo = false }
        if (confirmDelete) Modal({ confirmDelete = false }, width = 460.dp) {
            DialogTitle(tr("Delete this pack?", "Dieses Pack löschen?"),
                tr("The pack folder is moved to the trash. Copies on GitHub and in launchers are not touched.",
                    "Der Pack-Ordner wird in den Papierkorb verschoben. Kopien auf GitHub und in Launchern bleiben unberührt."))
            DialogButtons(tr("Move to trash", "In den Papierkorb"), { confirmDelete = false; actions.onDeletePack() }, { confirmDelete = false }, destructive = true)
        }
        if (selection.studio == null) {
            Spacer(Modifier.height(Spacing.lg))
            flow?.let { AttentionBanner(details, it, flowActions, Modifier.padding(bottom = Spacing.md)) }
        }
        } }
        // the tab bar (playing), or the way back from a page opened from the header
        val navPart: @Composable () -> Unit = { Column {
        if (tab.hidden) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackLink(tr("Mods", "Mods")) { tab = PackTab.MODS }
                Spacer(Modifier.width(8.dp))
                Text(when (tab) {
                    PackTab.EXPORT -> tr("Export file", "Als Datei exportieren")
                    else -> tr("Instance settings", "Instanz-Einstellungen")
                }, style = MaterialTheme.typography.titleLarge)
            }
        } else TabBar(tab, counts = mapOf(PackTab.RESOURCES to resources.size).filterValues { it > 0 },
            loaderName = details.summary.loaders.firstOrNull()?.name) { tab = it }
        Spacer(Modifier.height(14.dp))
        } }
        // search, filters and "Add mods" above the lists
        val toolbarPart: @Composable () -> Unit = { Column {
        if (tab == PackTab.MODS || tab == PackTab.RESOURCES) {
            val current = if (tab == PackTab.MODS) mods else resources
            val search = @Composable { m: Modifier ->
                SearchField(filter, { lastTyped = System.currentTimeMillis(); listFilter = listFilter.copy(text = it) }, tr("Filter mods", "Mods filtern"),
                    m.focusRequester(searchFocus), leadingIcon = Icons.Search)
                // created anew while typing (the list rebuilt its header): take the focus back
                LaunchedEffect(Unit) { if (System.currentTimeMillis() - lastTyped < 2000) runCatching { searchFocus.requestFocus() } }
            }
            val facets = @Composable { asSelect: Boolean ->
                // the quick facets replace the stats line: they show the counts and filter at once
                if (asSelect) FacetSelect(current, listFilter.facet) { listFilter = listFilter.copy(facet = it) }
                else Facets(current, listFilter.facet) { listFilter = listFilter.copy(facet = it) }
            }
            val filters = @Composable {
                FilterMenu(listFilter, { listFilter = it }, states = if (tab == PackTab.MODS && LocalModSwitcher.current != null) ProjectState.entries
                    else ProjectState.entries - ProjectState.SWITCHED_OFF)
                SortMenu(listFilter.sort, hasDates = selection.addedDates.isNotEmpty()) { listFilter = listFilter.copy(sort = it) }
                // on/off in the linked instance, at a glance: All · On · Off (the same filter as in the menu)
                val switcher = LocalModSwitcher.current
                if (tab == PackTab.MODS && switcher != null) {
                    val states = current.mapNotNull { p -> p.fileName?.let { switcher.isOn(it) } }
                    val off = states.count { !it }
                    val shown = when (ProjectState.SWITCHED_OFF) {
                        in listFilter.states -> SwitchFacet.OFF
                        in listFilter.notStates -> SwitchFacet.ON
                        else -> SwitchFacet.ALL
                    }
                    Segmented(SwitchFacet.entries, shown, { f -> when (f) {
                        SwitchFacet.ALL -> tr("All", "Alle")
                        SwitchFacet.ON -> tr("On ${states.size - off}", "An ${states.size - off}")
                        SwitchFacet.OFF -> tr("Off $off", "Aus $off")
                    } }, { f ->
                        val rest = listFilter.copy(states = listFilter.states - ProjectState.SWITCHED_OFF, notStates = listFilter.notStates - ProjectState.SWITCHED_OFF)
                        listFilter = when (f) {
                            SwitchFacet.ALL -> rest
                            SwitchFacet.ON -> rest.copy(notStates = rest.notStates + ProjectState.SWITCHED_OFF)
                            SwitchFacet.OFF -> rest.copy(states = rest.states + ProjectState.SWITCHED_OFF)
                        }
                    }, color = { MaterialTheme.colorScheme.onSurface })
                }
            }
            val right = @Composable { showChecked: Boolean ->
                UpdatesControl(updates, available.filterKeys { id -> current.any { it.id == id } && id !in selection.pending.updating },
                    showingOnly = ProjectState.UPDATE_AVAILABLE in listFilter.states,
                    onCheck = actions.onCheckUpdates, onUpdateAll = actions.onApplyUpdates,
                    onShowOnly = { only ->
                        listFilter = listFilter.copy(states = if (only) listFilter.states + ProjectState.UPDATE_AVAILABLE
                            else listFilter.states - ProjectState.UPDATE_AVAILABLE)
                    }, showChecked = showChecked)
                BlockButton(onClick = { addOpen = true }) {
                    IconLabel(Icons.Plus, if (tab == PackTab.MODS) tr("Add mods", "Mods hinzufügen") else tr("Add resources", "Ressourcen hinzufügen"))
                }
            }
            // locked to its modpack: the toolbar is part of the locked section, like the list below it
            LockBlur(rememberLockState(LocalBase.current), Modifier.fillMaxWidth()) { Column {
            // one row when it fits; else filters on top, updates and "Add mods" below; very narrow: facets as a select
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val w = maxWidth
                // few controls: search, filter (incl. sides), sort; updates as one menu; add
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    search(Modifier.width(if (w >= 1100.dp) 300.dp else 220.dp)); filters()
                    Spacer(Modifier.weight(1f)); right(false)
                }
            }
            ActiveFilters(listFilter) { listFilter = it }
            // mods switched off in the instance (for debugging): how many, all back on
            if (tab == PackTab.MODS) ModSwitchBar { listFilter = listFilter.copy(states = listFilter.states + ProjectState.SWITCHED_OFF, notStates = listFilter.notStates - ProjectState.SWITCHED_OFF) }
            } }
            Spacer(Modifier.height(10.dp))
        }

        } }
        val switcherMods = LocalModSwitcher.current?.mods
        val filterContext = remember(available, selection.pending, selection.issues, selection.addedDates, switcherMods, mods) {
            ProjectFilter.Context(
                updates = available.keys,
                pending = selection.pending.let { it.sides.keys + it.removed + it.updating + it.pins.keys },
                problems = selection.issues.orEmpty().filter { it.severity != IssueSeverity.INFO }.flatMap { it.entryIds }.toSet(),
                added = selection.addedDates,
                switchedOff = switcherMods?.let { sw -> mods.filter { p -> p.fileName?.let { sw[it]?.on } == false }.map { it.id }.toSet() }.orEmpty(),
            )
        }
        val filtering = filter.isNotBlank() || listFilter.activeCount > 0
        fun List<ProjectEntry>.filtered() = listFilter.apply(this, filterContext)
        val showDates = listFilter.sort != ProjectSort.NAME
        val sourceMap = remember(selection.sources) {
            selection.sources?.findings.orEmpty().associateBy { f ->
                when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId; is ResyncFinding.AlsoOnPlatform -> f.projectId }
            }
        }

        val tabContent: @Composable (Modifier) -> Unit = { m ->
        AnimatedContent(
            targetState = tab, modifier = m,
            transitionSpec = { with(Motion) { fadeThrough(if (targetState.ordinal > initialState.ordinal) 1 else -1) } },
        ) { currentTab ->
        // the tabs that change the pack are locked while it's exactly its modpack
        val lockable = currentTab in setOf(PackTab.MODS, PackTab.RESOURCES, PackTab.CONFIGS, PackTab.LOADER)
        LockedSection(LocalBase.current.takeIf { lockable }) {
        when (currentTab) {
            PackTab.MODS -> ProjectList(
                details, mods.filtered(),
                if (!filtering) tr("This pack has no mods yet.", "Dieses Pack enthält noch keine Mods.") else tr("No matches.", "Keine Treffer."),
                available, busy, listRows, meta, selection.selected, selection.pending, header = null,
                addedDates = selection.addedDates.takeIf { showDates },
                sources = sourceMap,
                instance = instanceColumn(selection, ProjectKind.MOD),
            )
            PackTab.RESOURCES -> ProjectList(
                details, resources.filtered(),
                if (!filtering) tr("No resource packs, shaders or data packs.", "Keine Resource Packs, Shader oder Data Packs.") else tr("No matches.", "Keine Treffer."),
                available, busy, listRows, meta, selection.selected, selection.pending, header = null,
                addedDates = selection.addedDates.takeIf { showDates },
                sources = sourceMap,
                instance = instanceColumn(selection, null),
            )
            PackTab.GRAPH -> Column { GraphView(details, selection.graph, meta, selection.selected, selection.onSelect, focus = graphFocus) }
            PackTab.CONFIGS -> ConfigsTab(details.summary.id.path, details.projects, selection.configChanges, selection.onConfigChange,
                selection.onShowChanges, details, meta, selection.configModIds, configFocus, selection.instanceDir, onSaved = selection.onConfigSaved)
            PackTab.GIT -> Column { actions.gitTab() }
            PackTab.EXPORT -> Column { actions.exportTab() }
            PackTab.LOADER -> Column { LoaderTab(details, selection) }
            PackTab.INSTANCE -> Column { actions.instanceTab() }
            PackTab.KEYS -> Column { actions.keysTab() }
        }
        }
        }
        }

        top()
        val studio = selection.studio
        if (studio != null) {
            val modulePage = studioPage
            Box(Modifier.weight(1f).onPreviewKeyEvent { e ->
                // ⌘Z / Ctrl+Z undoes the last edit (text fields keep their own undo)
                if (e.type == KeyEventType.KeyDown && e.key == Key.Z && (e.isMetaPressed || e.isCtrlPressed) && !e.isShiftPressed
                    && studio.edits.isNotEmpty()) { studio.onUndo(); true } else false
            }) {
                if (inPackTab) dev.visualpakku.desktop.ui.studio.EditorLayout(left = { PackOutliner(dashPages, packKey, openStudioKey) }, grid = false) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 14.dp)) {
                        when {
                            studioDash -> dev.visualpakku.desktop.ui.studio.StudioOverview(studio, openStudioKey)
                            modulePage != null -> dev.visualpakku.desktop.ui.studio.StudioPage(modulePage, studio)
                            else -> {
                                if (tab.hidden) navPart()
                                toolbarPart()
                                tabContent(Modifier.weight(1f))
                            }
                        }
                    }
                }
                else dev.visualpakku.desktop.ui.studio.ModuleWorkspace(modulePage!!, studio)
            }
            dev.visualpakku.desktop.ui.studio.StudioStatusBar(details, studio)
        } else {
            navPart()
            toolbarPart()
            tabContent(Modifier.weight(1f))
        }
    }
    LocalModSwitcher.current?.let { ModSwitchDialog(it) }
    // drawn last, so it lies over the list
    if (addOpen) AddModsWizard(onClose = { addOpen = false }, onModrinth = { addOpen = false; actions.onOpenSearch() },
        onCurseForge = { addOpen = false; actions.onBrowseCurseForge() }, onLocalFile = { addOpen = false; actions.onAddLocalFile() },
        gitHub = actions.gitHub, mcVersion = details.summary.mcVersions.firstOrNull(), loader = details.summary.loaders.firstOrNull()?.name)
}

/** The launcher column of the list, for the mods tab ([kind] MOD) or the resources tab (null). */
private fun instanceColumn(selection: PackSelection, kind: ProjectKind?): InstanceColumn? {
    val link = selection.launcherLink ?: return null
    fun mine(path: String) = if (kind == ProjectKind.MOD) path.startsWith("mods/") else !path.startsWith("mods/")
    return InstanceColumn(
        launcher = link.launcher.displayName.substringBefore(' '),
        states = if (link.pending == null) null else link.states,
        extra = link.untracked.filter(::mine), removed = link.removed.filter(::mine),
        duplicateOf = link.duplicates.flatMap { d -> d.files.map { f -> f to d.modId } }.toMap(),
        onFixDuplicates = selection.flowActions.onFixDuplicates,
        onReview = selection.flowActions.onTakeIntoPack, onUpdate = selection.flowActions.onExport,
    )
}

/**
 * Mod updates as one control: "Check for updates" until checked; then "38 updates" (opens the
 * update manager) with an attached ▾ for showing only those and checking again.
 */
@Composable
private fun UpdatesControl(
    state: UpdatesState, available: Map<String, AvailableUpdate>, showingOnly: Boolean,
    onCheck: () -> Unit, onUpdateAll: (Set<String>) -> Unit, onShowOnly: (Boolean) -> Unit,
    @Suppress("UNUSED_PARAMETER") showChecked: Boolean = true,
) {
    when {
        state == UpdatesState.Checking -> BlockButton(variant = BlockVariant.Secondary, enabled = false, onClick = {}) {
            CheckingIndicator(14.dp); Spacer(Modifier.width(8.dp)); Text(tr("Checking …", "Prüfe …"), maxLines = 1)
        }
        state is UpdatesState.NotChecked -> BlockButton(variant = BlockVariant.Secondary, onClick = onCheck) { IconLabel(Icons.RefreshCw, tr("Check for updates", "Nach Updates suchen")) }
        else -> {
            // "38 updates" opens the update manager; the attached ▾ has the rest
            val n = available.size
            val at = (state as? UpdatesState.Checked)?.checkedAt
            SplitButton(
                main = {
                    AppIcon(if (n > 0) Icons.ArrowUp else Icons.Check, MaterialTheme.colorScheme.primary, 15.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(if (n > 0) trn(n, "1 update", "$n updates", "1 Update", "$n Updates") else tr("Up to date", "Aktuell"), maxLines = 1)
                },
                onMain = { if (n > 0) onUpdateAll(available.keys) else onCheck() },
                menu = buildList {
                    if (n > 0) add(MenuEntry(Icons.Search, if (showingOnly) tr("Show all mods", "Alle Mods zeigen") else tr("Show only these", "Nur diese zeigen")) { onShowOnly(!showingOnly) })
                    add(MenuEntry(Icons.RefreshCw, tr("Check again", "Erneut suchen"), onCheck))
                },
                variant = BlockVariant.Secondary,
                mainTooltip = if (n > 0) tr("Open the update manager", "Update-Manager öffnen") else tr("Check again", "Erneut suchen"),
                header = at?.let { tr("Checked ", "Gesucht ") + ago(it) },
            )
        }
    }
}

/** "checked 2 h ago ⟳": when the list was last checked, and checking again. */
@Composable
private fun CheckedAgo(state: UpdatesState, onCheck: () -> Unit, showText: Boolean = true) {
    val at = (state as? UpdatesState.Checked)?.checkedAt
    if (at != null && showText) Text(tr("checked ", "gesucht ") + ago(at), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
    IconAction(Icons.RefreshCw, tr("Check again", "Erneut suchen"), onClick = onCheck)
}

private data class MenuEntry(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** A block button with an attached ▾ that opens more options. */
@Composable
private fun SplitButton(
    main: @Composable RowScope.() -> Unit, onMain: () -> Unit, menu: List<MenuEntry>,
    variant: BlockVariant = BlockVariant.Primary, mainTooltip: String? = null,
    /** Pending count shown on the button (amber), e.g. changes to push. */
    badge: Int? = null,
    /** State summary shown at the top of the menu. */
    header: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    val content: @Composable RowScope.() -> Unit = {
        main()
        if (badge != null && badge > 0) { Spacer(Modifier.width(8.dp)); Pill("$badge", AppTheme.extra.pending, filled = true) }
    }
    // flush: chevron joined to the main part so it reads as one control
    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        if (mainTooltip != null) WithTooltip(mainTooltip) { BlockButton(variant = variant, onClick = onMain, content = content) }
        else BlockButton(variant = variant, onClick = onMain, content = content)
        Box {
            BlockButton(variant = variant, onClick = { open = true }, horizontalPadding = 7.dp) { AppIcon(Icons.ChevronDown, size = 14.dp) }
            DropdownMenu(open, { open = false }) {
                header?.let {
                    Text(it, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
                menu.forEach { e ->
                    DropdownMenuItem(
                        text = { Text(e.label) }, leadingIcon = { AppIcon(e.icon, size = 16.dp) },
                        onClick = { open = false; e.onClick() },
                    )
                }
            }
        }
    }
}






/** The pack's name, version and author, edited in a small dialog from the pack card's menu. */
@Composable
private fun EditInfoDialog(details: PackDetails, onSave: (String, String, String) -> Unit, onClose: () -> Unit) {
    val s = details.summary
    var name by remember(s) { mutableStateOf(s.name) }
    var version by remember(s) { mutableStateOf(s.version) }
    var author by remember(s) { mutableStateOf(s.author) }
    val changed = name != s.name || version != s.version || author != s.author
    Modal(onClose, width = 480.dp) {
        DialogTitle(tr("Name and version", "Name und Version"))
        FieldLabel(tr("Name", "Name"))
        TextInput(name, { name = it })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Version", "Version")); TextInput(version, { version = it }, placeholder = "1.0.0")
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Author", "Autor")); TextInput(author, { author = it })
            }
        }
        DialogButtons(tr("Save", "Speichern"), { onSave(name.trim(), version.trim(), author.trim()) }, onClose, enabled = changed && name.isNotBlank())
    }
}

/** What the pack runs on: Minecraft, the loader and its version, the platform. The loader version can be changed here. */
@Composable
private fun LoaderTab(details: PackDetails, selection: PackSelection) {
    val s = details.summary
    val extra = AppTheme.extra
    Column(Modifier.centered(560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // every row has its mark in one column, so the labels line up
            @Composable fun fact(label: String, value: String, mark: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(170.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { mark() }
                    Text(label, color = extra.muted)
                }
                Text(value, fontWeight = FontWeight.Medium)
            }
            fact("Minecraft", s.mcVersions.joinToString().ifEmpty { "?" }) {
                Canvas(Modifier.size(16.dp)) { drawAppLogo(Offset.Zero, size.width) }
            }
            s.loaders.forEach { l ->
                fact(l.displayName, l.version) { if (PixelIcons.hasLoaderMark(l.name)) LoaderIcon(l.name, 18.dp) else AppIcon(Icons.Box, extra.muted, 16.dp) }
            }
            fact(tr("Platform", "Plattform"), s.target?.displayName ?: "?") {
                when (s.target) {
                    PackTarget.MODRINTH -> PixelIcon(PixelIcons.Modrinth, 16.dp, color = extra.modrinth)
                    PackTarget.CURSEFORGE -> PixelIcon(PixelIcons.CurseForge, 16.dp, color = extra.curseForge)
                    else -> AppIcon(Icons.Layers, extra.muted, 16.dp)
                }
            }
        }
        selection.loader?.let { LoaderVersionPicker(it, selection.plannedLoader, selection.onSetLoader) }
    }
}

/**
 * The pack's loader version: pick another one (it goes into the changes). Versions that don't fit a
 * mod's jar are marked; the newest that fits all is offered.
 */
@Composable
private fun LoaderVersionPicker(info: LoaderInfo, planned: String?, onSet: (String) -> Unit) {
    val extra = AppTheme.extra
    val current = planned ?: info.version
    var choice by remember(current) { mutableStateOf(current) }
    val versions = info.versions
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (PixelIcons.hasLoaderMark(info.displayName)) LoaderIcon(info.displayName, 18.dp)
            Text(tr("${info.displayName} version", "${info.displayName}-Version"), Modifier.weight(1f), fontWeight = FontWeight.Medium)
            if (planned != null) Pill(tr("$planned planned", "$planned geplant"), MaterialTheme.colorScheme.secondary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (versions == null) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(tr("Loading the ${info.displayName} versions …", "Lade die ${info.displayName}-Versionen …"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            } else {
                Select(choice, (listOf(info.version) + versions).distinct(), { v ->
                    v + when {
                        v == info.version -> tr("  ·  Current", "  ·  Aktuell")
                        v == versions.firstOrNull() -> tr("  ·  Latest", "  ·  Neueste")
                        else -> ""
                    } + info.unmetBy(v).size.takeIf { it > 0 }?.let { n -> trn(n, "  ·  1 conflict", "  ·  $n conflicts", "  ·  1 Konflikt", "  ·  $n Konflikte") }.orEmpty()
                }, { choice = it }, Modifier.weight(1f))
                BlockButton(enabled = choice != current, onClick = { onSet(choice) }) { Text(tr("Plan", "Einplanen")) }
            }
        }
        val unmet = info.unmetBy(choice)
        if (unmet.isNotEmpty()) {
            val names = unmet.map { it.name }.distinct()
            val who = names.take(3).joinToString() + if (names.size > 3) tr(" and ${names.size - 3} more", " und ${names.size - 3} weitere") else ""
            WarningText(if (names.size == 1) tr("$who needs ${info.displayName} ${unmet[0].range}.", "$who braucht ${info.displayName} ${unmet[0].range}.")
                else tr("$who need another ${info.displayName} version.", "$who brauchen eine andere ${info.displayName}-Version."))
        }
        info.fitting?.takeIf { it != choice && unmet.isNotEmpty() }?.let { fit ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("$fit has no conflicts.", "$fit hat keine Konflikte."), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                TextLink(tr("Choose $fit", "$fit wählen"), { choice = fit })
            }
        }
        if (info.needs.isEmpty()) Text(tr("No mod checked so far asks for a particular version. Check for updates once to check all mods.",
                "Bisher verlangt kein geprüfter Mod eine bestimmte Version. Suche einmal nach Updates, damit alle Mods geprüft werden."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}

/**
 * Tabs on a baseline: pixel icon and pixel label; the open one is a raised block tab joined to the
 * line, with a grass-green bar beneath it that slides over to the tab you pick.
 */
@Composable
private fun TabBar(selected: PackTab, counts: Map<PackTab, Int>, dots: Set<PackTab> = emptySet(),
                   loaderName: String? = null, onSelect: (PackTab) -> Unit) {
    val extra = AppTheme.extra
    val density = LocalDensity.current
    // where each tab sits, for the indicator
    val spots = remember { mutableStateMapOf<PackTab, Pair<Float, Float>>() }
    val spot = spots[selected]
    // the first placement snaps; after that the bar slides
    val ax = remember { Animatable(0f) }
    val aw = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(spot) {
        val target = spot ?: return@LaunchedEffect
        if (!placed) { ax.snapTo(target.first); aw.snapTo(target.second); placed = true }
        else coroutineScope {
            launch { ax.animateTo(target.first, tween(Motion.LONG, easing = Motion.Emphasized)) }
            launch { aw.animateTo(target.second, tween(Motion.LONG, easing = Motion.Emphasized)) }
        }
    }
    val x = ax.value
    val w = aw.value
    Box(Modifier.fillMaxWidth()) {
        // the baseline the tabs stand on
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            PackTab.entries.filter { !it.hidden }.forEach { tab ->
                val active = tab == selected
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val ink by animateColorAsState(
                    if (active || hovered) MaterialTheme.colorScheme.onSurface else extra.muted, tween(Motion.SHORT))
                val tabFill by animateColorAsState(
                    if (active) extra.card else if (hovered) extra.card.copy(alpha = 0.6f) else Color.Transparent, tween(Motion.SHORT))
                Box(Modifier.height(40.dp).onPlaced { c -> spots[tab] = c.positionInParent().x to c.size.width.toFloat() },
                    contentAlignment = Alignment.Center) {
                    Row(
                        Modifier.fillMaxHeight().clip(RoundedCornerShape(topStart = Radii.sm, topEnd = Radii.sm))
                            .background(tabFill)
                            .drawBehind {
                                // the open tab: light top/left, dark right, no bottom edge so it joins the line
                                if (active) {
                                    val bw = BlockMetrics.bevelSmall.toPx() * 2
                                    drawRect(extra.bevelLight, Offset.Zero, Size(size.width, bw))
                                    drawRect(extra.bevelLight, Offset.Zero, Size(bw, size.height))
                                    drawRect(extra.bevelDark, Offset(size.width - bw, 0f), Size(bw, size.height))
                                }
                            }
                            .hoverable(interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Tab) { onSelect(tab) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // the Loader tab wears the loader's own mark (NeoForge's fox, Fabric's roll, …)
                        if (tab == PackTab.LOADER && loaderName != null && PixelIcons.hasLoaderMark(loaderName)) LoaderIcon(loaderName, 16.dp, active = active, inactiveTint = ink)
                        else AppIcon(when (tab) {
                            PackTab.MODS -> Icons.Package; PackTab.RESOURCES -> Icons.Layers; PackTab.GRAPH -> Icons.Link2
                            PackTab.CONFIGS -> Icons.Settings; PackTab.KEYS -> Icons.Keyboard; PackTab.LOADER -> Icons.Box; PackTab.GIT -> Icons.Clock; else -> Icons.Settings
                        }, if (active) MaterialTheme.colorScheme.primary else ink, 14.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(tab.label, style = PixelLabel, color = ink)
                        counts[tab]?.let {
                            Spacer(Modifier.width(7.dp))
                            Box(Modifier.clip(RoundedCornerShape(Radii.sm)).background(extra.slot).padding(horizontal = 5.dp, vertical = 3.dp)) {
                                PixelCount("$it", extra.muted)
                            }
                        }
                        if (tab in dots) { Spacer(Modifier.width(6.dp)); Box(Modifier.size(6.dp).background(extra.pending)) }
                    }
                }
            }
        }
        if (placed) Box(
            Modifier.align(Alignment.BottomStart)
                .offset { IntOffset(x.toInt(), 0) }
                .width(with(density) { w.toDp() }).height(2.dp)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

/**
 * The pack while it loads: its header card already stands where it will be (so the card from the
 * home page has somewhere to morph to), the rest is a spinner.
 */
@Composable
private fun PackLoading(id: PackId, name: String?) {
    val extra = AppTheme.extra
    val title = name ?: id.path.fileName?.toString().orEmpty()
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.pageH, vertical = Spacing.sm)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // the same width the header gives its pack card
            val cardW = if (maxWidth < 940.dp) maxWidth else {
                val gap = (maxWidth - 1080.dp).coerceIn(150.dp, 200.dp)
                minOf(540.dp, (maxWidth - gap) / 2)
            }
            Box(Modifier.width(cardW).height(176.dp)
                .sharedContainer(MorphKeys.packCard(id.value), MaterialTheme.shapes.large)
                .panel(extra.card)) {
                Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp)) {
                    Box(Modifier.height(24.dp))
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MorphPackAvatar(id, title, 48.dp, Radii.sm, true)
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.sharedPiece(MorphKeys.packName(id.value), text = true))
                    }
                }
            }
        }
        LoadingState(tr("Loading the pack …", "Lade das Pack …"))
    }
}

/** First-run / nothing-selected screen with the three ways to get a pack. */
@Composable
private fun Welcome(actions: PackScreenActions) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(64.dp).slot(corner = Radii.lg),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Box, MaterialTheme.colorScheme.primary, 32.dp) }
            Text(tr("Welcome", "Willkommen"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WelcomeCard(Icons.Plus, tr("New pack", "Neues Pack"), tr("Create an empty pack for a Minecraft version", "Leeres Pack für eine Minecraft-Version anlegen"), Modifier.weight(1f), actions.onNewPack)
                WelcomeCard(Icons.FolderInput, tr("Import", "Importieren"), tr("From a launcher instance or .mrpack", "Aus Launcher-Instanz oder .mrpack"), Modifier.weight(1f), actions.onImport)
                WelcomeCard(Icons.FolderOpen, tr("Pakku folder", "Pakku-Ordner"), tr("Open an existing Pakku pack", "Bestehendes Pakku-Pack öffnen"), Modifier.weight(1f), actions.onOpenFolder)
            }
        }
    }
}

@Composable
private fun WelcomeCard(icon: ImageVector, title: String, body: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.height(150.dp).cardSurface(interaction).clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIcon(icon, MaterialTheme.colorScheme.primary, 22.dp)
        Spacer(Modifier.weight(1f))
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}



/** The facets as one select, for narrow windows: "All 302 ▾". */
@Composable
private fun FacetSelect(projects: List<ProjectEntry>, selected: ProjectFacet, onSelect: (ProjectFacet) -> Unit) {
    val options = ProjectFacet.entries
        .map { it to projects.count(it::matches) }
        .filter { (f, n) -> f == ProjectFacet.ALL || n > 0 || f == selected }
    fun label(f: ProjectFacet): String {
        val n = options.firstOrNull { it.first == f }?.second ?: 0
        return when (f) {
            ProjectFacet.ALL -> tr("All $n", "Alle $n")
            ProjectFacet.CLIENT -> "Client $n"
            ProjectFacet.SERVER -> "Server $n"
            ProjectFacet.NO_SIDE -> tr("Side unknown $n", "Seite unbekannt $n")
            ProjectFacet.LOCAL -> tr("Local $n", "Lokal $n")
        }
    }
    Select(selected, options.map { it.first }, ::label, onSelect, Modifier.width(150.dp))
}

/** "All 293 | Client 22 | Server 9 | No side 52 | Local 6" — counts and filter in one. */
@Composable
private fun Facets(projects: List<ProjectEntry>, selected: ProjectFacet, onSelect: (ProjectFacet) -> Unit) {
    val options = ProjectFacet.entries
        .map { it to projects.count(it::matches) }
        .filter { (f, n) -> f == ProjectFacet.ALL || n > 0 || f == selected }
    Segmented(options.map { it.first }, selected, color = { MaterialTheme.colorScheme.onSurface }, label = { f ->
        val n = options.first { it.first == f }.second
        when (f) {
            ProjectFacet.ALL -> tr("All $n", "Alle $n")
            ProjectFacet.CLIENT -> tr("Client $n", "Client $n")
            ProjectFacet.SERVER -> tr("Server $n", "Server $n")
            ProjectFacet.NO_SIDE -> tr("Side unknown $n", "Seite unbekannt $n")
            ProjectFacet.LOCAL -> tr("Local $n", "Lokal $n")
        }
    }, onSelect = onSelect)
}
