package dev.visualpakku.desktop.ui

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

private enum class PackTab {
    MODS, RESOURCES, GRAPH, CONFIGS, LOADER, GIT, EXPORT, INSTANCE;

    val label: String get() = when (this) {
        MODS -> tr("Mods", "Mods")
        RESOURCES -> tr("Resources", "Ressourcen")
        GRAPH -> tr("Dependencies", "Abhängigkeiten")
        CONFIGS -> tr("Configs", "Configs")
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
    val issues: List<dev.visualpakku.core.issues.PackIssue>? = null,
    val selected: String? = null,
    val onSelect: (String?) -> Unit = {},
    val onAddDependency: (DependencyEdge) -> Unit = {},
    val pending: dev.visualpakku.desktop.state.Pending = dev.visualpakku.desktop.state.Pending(),
    /** Problems the staged changes would introduce/fix. */
    val pendingIssues: dev.visualpakku.core.issues.IssueDelta? = null,
    val onShowChanges: () -> Unit = {},
    /** When projects were added (git history), for sorting and display. */
    val addedDates: Map<String, Long> = emptyMap(),
    /** The pack's git state, shown in the header like "uncommitted changes". */
    val gitStatus: dev.visualpakku.core.git.GitStatus? = null,
    /** Better sources found in the background (resync). */
    val sources: dev.visualpakku.core.resync.ResyncResult? = null,
    val onLinkSources: (List<dev.visualpakku.core.resync.ResyncFinding>) -> Unit = {},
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
    val onLinkLookup: suspend (ProjectEntry, dev.visualpakku.core.model.Platform, String) -> String? = { _, _, _ -> null },
    val hasCurseForgeKey: Boolean = false,
    /** Modrinth (and CurseForge, with a key) projects that might be this one, by name. */
    val onSearchSources: suspend (ProjectEntry) -> SourceSearch = { SourceSearch(emptyList()) },
    /** Mod ids per project from what's stored about their jars (for matching config files). */
    val configModIds: suspend () -> Map<String, Set<String>> = { emptyMap() },
    /** The linked instance's game folder, for configs only it has. */
    val instanceDir: java.nio.file.Path? = null,
    /** A config file was taken into the pack (the instance comparison and Git status are stale). */
    val onConfigSaved: () -> Unit = {},
    /** Config edits in the change list: relative path → new text. */
    val configChanges: Map<String, String> = emptyMap(),
    /** Puts a config edit into the change list (text null: drops it). */
    val onConfigChange: (dev.visualpakku.core.configs.ConfigFile, String?, Int) -> Unit = { _, _, _ -> },
    /** The pack's loader version and what the mods require of it. */
    val loader: dev.visualpakku.desktop.state.LoaderInfo? = null,
    /** A loader version in the changes, not applied yet. */
    val plannedLoader: String? = null,
    val onSetLoader: (String) -> Unit = {},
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
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val text: String,
    val action: String,
    val tab: String? = null,
    val onClick: (() -> Unit)? = null,
)

/** "Linked to Prism: Willy Brandtmeister · 3 changes not exported". [pending] null while comparing. */
data class LauncherLink(
    val launcher: dev.visualpakku.core.instances.LauncherKind, val instanceName: String, val pending: Int?,
    /** Mods, resource packs and shaders in the instance that aren't part of the pack (not disabled ones). */
    val untracked: List<String> = emptyList(),
    /** How each pack file looks in the instance, by project id and by file name. */
    val states: Map<String, dev.visualpakku.core.sync.ChangeKind> = emptyMap(),
    /** Files the pack put into the instance earlier but no longer has (removed on the next update). */
    val removed: List<String> = emptyList(),
    /** Mods that are in the instance's mods folder more than once. */
    val duplicates: List<dev.visualpakku.core.sync.InstanceDuplicate> = emptyList(),
    /** The instance runs another loader version than the pack's; counted in [pending]. */
    val loader: dev.visualpakku.core.sync.LoaderSync? = null,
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
    val onDropFile: (java.nio.file.Path) -> Unit = {},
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
    initialFilter: dev.visualpakku.core.listing.ProjectFilter? = null,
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

            is PackState.Success -> androidx.compose.animation.AnimatedContent(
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
    initialFilter: dev.visualpakku.core.listing.ProjectFilter? = null,
) {
    val selectedProject = selection.selected?.let(details::projectById)
    // left click opens a project's page, right click its menu; editing is a window over the screen
    var modrinthPage by remember { mutableStateOf<ProjectEntry?>(null) }
    var curseForgePage by remember { mutableStateOf<ProjectEntry?>(null) }
    var linking by remember { mutableStateOf<Pair<ProjectEntry, dev.visualpakku.core.model.Platform>?>(null) }
    var findingSources by remember { mutableStateOf<ProjectEntry?>(null) }
    val rows = actions.project.let { p ->
        ProjectActions(
            onSideChange = p.onSideChange, onRemove = p.onRemove, onUpdate = p.onUpdate, onSelect = p.onSelect, onLinkSource = p.onLinkSource, onPin = p.onPin,
            onOpenPage = { e ->
                when {
                    dev.visualpakku.core.model.Platform.MODRINTH in e.slugs -> modrinthPage = e
                    dev.visualpakku.core.model.Platform.CURSEFORGE in e.slugs -> curseForgePage = e
                    else -> selection.onSelect(e.id)
                }
            },
            onEdit = { e -> selection.onSelect(e.id) },
            onLinkTo = { e ->
                // the platform it doesn't have yet (Modrinth first)
                linking = e to (if (dev.visualpakku.core.model.Platform.MODRINTH in e.slugs) dev.visualpakku.core.model.Platform.CURSEFORGE else dev.visualpakku.core.model.Platform.MODRINTH)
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
    modrinthPage?.let { e -> ModrinthPageModal(e.slugs[dev.visualpakku.core.model.Platform.MODRINTH]!!, e.name, onClose = { modrinthPage = null }) }
    curseForgePage?.let { e ->
        val slug = e.slugs[dev.visualpakku.core.model.Platform.CURSEFORGE]!!
        CurseForgeOpenConfirm(e.name, "https://www.curseforge.com/minecraft/${dev.visualpakku.core.curseforge.CurseForgeBrowse.classSlug(e.kind)}/$slug") { curseForgePage = null }
    }
    findingSources?.let { e ->
        FindSourcesDialog(e, details,
            found = selection.sources?.findings?.firstOrNull { f ->
                when (f) { is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform -> f.localId == e.id; is dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform -> f.projectId == e.id }
            },
            onLinkFound = { f -> selection.onLinkSources(listOf(f)) },
            search = selection.onSearchSources,
            onLink = { pl, slug -> selection.onLinkLookup(e, pl, slug) },
            hasCurseForgeKey = selection.hasCurseForgeKey,
            onBrowseCurseForge = { actions.onFindOnCurseForge(e.name) },
            onLinkByHand = { findingSources = null; linking = e to (if (dev.visualpakku.core.model.Platform.MODRINTH in e.slugs) dev.visualpakku.core.model.Platform.CURSEFORGE else dev.visualpakku.core.model.Platform.MODRINTH) },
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
    initialFilter: dev.visualpakku.core.listing.ProjectFilter? = null,
    rows: ProjectActions = actions.project,
) {
    var tab by remember(details.summary.id) { mutableStateOf(initialTab?.let(PackTab::valueOf) ?: PackTab.MODS) }
    var listFilter by remember(details.summary.id) { mutableStateOf(initialFilter ?: dev.visualpakku.core.listing.ProjectFilter()) }
    var addOpen by remember { mutableStateOf(false) }
    val filter = listFilter.text
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var lastTyped by remember { mutableStateOf(0L) }

    // right click → "Show in dependency graph": the graph opens focused on that project; it isn't
    // selected (that would open its detail panel, like a left click)
    var graphFocus by remember(details.summary.id) { mutableStateOf(selection.initialGraphFocus) }
    // right click → "Edit config": the Configs tab with that mod's file; unsaved edits live as long as the pack is open
    var configFocus by remember(details.summary.id) { mutableStateOf(selection.initialConfigFocus) }
    val withConfigs by produceState(emptySet<String>(), details) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            dev.visualpakku.core.configs.ConfigCatalog.list(details.summary.id.path, details.projects, runCatching { selection.configModIds() }.getOrDefault(emptyMap()))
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
                listFilter = listFilter.copy(states = setOf(dev.visualpakku.core.listing.ProjectState.UPDATE_AVAILABLE))
            }, onOpenInstanceFolder = a.onOpenInstanceFolder,
            onInstallElsewhere = a.onInstallElsewhere, onPlay = a.onPlay, onFixDuplicates = a.onFixDuplicates,
            onInstanceSettings = a.onInstanceSettings?.let { { tab = PackTab.INSTANCE } },
            // saving and putting online happen in the History tab
            onSave = actions.onSaveVersion ?: { tab = PackTab.GIT }, onSetUpOnline = { tab = PackTab.GIT },
            // first a look at what was found, then linking what's ticked
            onLinkSources = { reviewSources = true },
        )
    }
    // everything above the list (cards, banner, tabs, toolbar) takes the height it needs and stays
    // put; the tab's content gets the rest, and only the list in it scrolls
    Column(Modifier.fillMaxSize().padding(horizontal = dev.visualpakku.desktop.theme.Spacing.pageH, vertical = dev.visualpakku.desktop.theme.Spacing.sm)) {
        val top: @Composable () -> Unit = { Column {
        var editInfo by remember { mutableStateOf(false) }
        if (reviewSources) {
            val open = selection.sources?.findings.orEmpty().filter { f ->
                val id = when (f) { is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform -> f.localId; is dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform -> f.projectId }
                id !in selection.pending.linking
            }
            SourcesReviewDialog(open, onLink = { picked -> selection.onLinkSources(picked); reviewSources = false }) { reviewSources = false }
        }
        var confirmDelete by remember { mutableStateOf(false) }
        val hasIcon = remember(details.summary.id, PackIcons.version) { dev.visualpakku.core.library.PackIcon.of(details.summary.id.path) != null }
        LinkedHeader(details, flow ?: PackFlowState(), flowActions, PackCardActions(
            onEditInfo = { editInfo = true }, onChangeIcon = actions.onChangeIcon,
            onExportFile = { tab = PackTab.EXPORT }, onOpenFolder = actions.onRevealFolder,
            onRemoveIcon = actions.onRemoveIcon.takeIf { hasIcon },
            onRemoveFromList = actions.onRemoveFromList, onDelete = { confirmDelete = true }))
        if (editInfo) EditInfoDialog(details, onSave = { n, v, a -> actions.onSaveInfo(n, v, a); editInfo = false }) { editInfo = false }
        if (confirmDelete) Modal({ confirmDelete = false }, width = 460.dp) {
            DialogTitle(tr("Delete this pack?", "Dieses Pack löschen?"),
                tr("The pack folder is moved to the trash. Copies on GitHub and in launchers are not touched.",
                    "Der Pack-Ordner wird in den Papierkorb verschoben. Kopien auf GitHub und in Launchern bleiben unberührt."))
            DialogButtons(tr("Move to trash", "In den Papierkorb"), { confirmDelete = false; actions.onDeletePack() }, { confirmDelete = false }, destructive = true)
        }
        Spacer(Modifier.height(dev.visualpakku.desktop.theme.Spacing.lg))
        flow?.let { AttentionBanner(details, it, flowActions, Modifier.padding(bottom = dev.visualpakku.desktop.theme.Spacing.md)) }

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
                FilterMenu(listFilter, { listFilter = it })
                SortMenu(listFilter.sort, hasDates = selection.addedDates.isNotEmpty()) { listFilter = listFilter.copy(sort = it) }
            }
            val right = @Composable { showChecked: Boolean ->
                UpdatesControl(updates, available.filterKeys { id -> current.any { it.id == id } && id !in selection.pending.updating },
                    showingOnly = dev.visualpakku.core.listing.ProjectState.UPDATE_AVAILABLE in listFilter.states,
                    onCheck = actions.onCheckUpdates, onUpdateAll = actions.onApplyUpdates,
                    onShowOnly = { only ->
                        listFilter = listFilter.copy(states = if (only) listFilter.states + dev.visualpakku.core.listing.ProjectState.UPDATE_AVAILABLE
                            else listFilter.states - dev.visualpakku.core.listing.ProjectState.UPDATE_AVAILABLE)
                    }, showChecked = showChecked)
                BlockButton(onClick = { addOpen = true }) {
                    IconLabel(Icons.Plus, if (tab == PackTab.MODS) tr("Add mods", "Mods hinzufügen") else tr("Add resources", "Ressourcen hinzufügen"))
                }
            }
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
            Spacer(Modifier.height(10.dp))
        }

        } }
        val filterContext = remember(available, selection.pending, selection.issues, selection.addedDates) {
            dev.visualpakku.core.listing.ProjectFilter.Context(
                updates = available.keys,
                pending = selection.pending.let { it.sides.keys + it.removed + it.updating + it.pins.keys },
                problems = selection.issues.orEmpty().filter { it.severity != dev.visualpakku.core.issues.IssueSeverity.INFO }.flatMap { it.entryIds }.toSet(),
                added = selection.addedDates,
            )
        }
        val filtering = filter.isNotBlank() || listFilter.activeCount > 0
        fun List<ProjectEntry>.filtered() = listFilter.apply(this, filterContext)
        val showDates = listFilter.sort != dev.visualpakku.core.listing.ProjectSort.NAME
        val sourceMap = remember(selection.sources) {
            selection.sources?.findings.orEmpty().associateBy { f ->
                when (f) { is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform -> f.localId; is dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform -> f.projectId }
            }
        }

        top()
        androidx.compose.animation.AnimatedContent(
            targetState = tab, modifier = Modifier.weight(1f),
            transitionSpec = { with(Motion) { fadeThrough(if (targetState.ordinal > initialState.ordinal) 1 else -1) } },
        ) { currentTab ->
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
        }
        }
    }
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
            CircularProgressIndicator(Modifier.size(14.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Checking …", "Suche …"), maxLines = 1)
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

private data class MenuEntry(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val onClick: () -> Unit)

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
            androidx.compose.material3.DropdownMenu(open, { open = false }) {
                header?.let {
                    Text(it, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
                menu.forEach { e ->
                    androidx.compose.material3.DropdownMenuItem(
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
                androidx.compose.foundation.Canvas(Modifier.size(16.dp)) { drawAppLogo(androidx.compose.ui.geometry.Offset.Zero, size.width) }
            }
            s.loaders.forEach { l ->
                fact(l.displayName, l.version) { if (PixelIcons.hasLoaderMark(l.name)) LoaderIcon(l.name, 18.dp) else AppIcon(Icons.Box, extra.muted, 16.dp) }
            }
            fact(tr("Platform", "Plattform"), s.target?.displayName ?: "?") {
                when (s.target) {
                    dev.visualpakku.core.model.PackTarget.MODRINTH -> PixelIcon(PixelIcons.Modrinth, 16.dp, color = extra.modrinth)
                    dev.visualpakku.core.model.PackTarget.CURSEFORGE -> PixelIcon(PixelIcons.CurseForge, 16.dp, color = extra.curseForge)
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
private fun LoaderVersionPicker(info: dev.visualpakku.desktop.state.LoaderInfo, planned: String?, onSet: (String) -> Unit) {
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
                        v == info.version -> tr("  ·  in the pack", "  ·  im Pack")
                        v == versions.firstOrNull() -> tr("  ·  newest", "  ·  neueste")
                        else -> ""
                    } + info.unmetBy(v).size.takeIf { it > 0 }?.let { n -> trn(n, "  ·  doesn't fit 1 mod", "  ·  doesn't fit $n mods", "  ·  passt zu 1 Mod nicht", "  ·  passt zu $n Mods nicht") }.orEmpty()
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
                Text(tr("$fit fits every mod.", "$fit passt zu allen Mods."), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted)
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
    val density = androidx.compose.ui.platform.LocalDensity.current
    // where each tab sits, for the indicator
    val spots = remember { mutableStateMapOf<PackTab, Pair<Float, Float>>() }
    val spot = spots[selected]
    // the first placement snaps; after that the bar slides
    val ax = remember { androidx.compose.animation.core.Animatable(0f) }
    val aw = remember { androidx.compose.animation.core.Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(spot) {
        val target = spot ?: return@LaunchedEffect
        if (!placed) { ax.snapTo(target.first); aw.snapTo(target.second); placed = true }
        else kotlinx.coroutines.coroutineScope {
            launch { ax.animateTo(target.first, androidx.compose.animation.core.tween(Motion.LONG, easing = Motion.Emphasized)) }
            launch { aw.animateTo(target.second, androidx.compose.animation.core.tween(Motion.LONG, easing = Motion.Emphasized)) }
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
                val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val ink by androidx.compose.animation.animateColorAsState(
                    if (active || hovered) MaterialTheme.colorScheme.onSurface else extra.muted, androidx.compose.animation.core.tween(Motion.SHORT))
                val tabFill by androidx.compose.animation.animateColorAsState(
                    if (active) extra.card else if (hovered) extra.card.copy(alpha = 0.6f) else Color.Transparent, androidx.compose.animation.core.tween(Motion.SHORT))
                Box(Modifier.height(40.dp).onPlaced { c -> spots[tab] = c.positionInParent().x to c.size.width.toFloat() },
                    contentAlignment = Alignment.Center) {
                    Row(
                        Modifier.fillMaxHeight().clip(RoundedCornerShape(topStart = dev.visualpakku.desktop.theme.Radii.sm, topEnd = dev.visualpakku.desktop.theme.Radii.sm))
                            .background(tabFill)
                            .drawBehind {
                                // the open tab: light top/left, dark right, no bottom edge so it joins the line
                                if (active) {
                                    val bw = dev.visualpakku.desktop.theme.BlockMetrics.bevelSmall.toPx() * 2
                                    drawRect(extra.bevelLight, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Size(size.width, bw))
                                    drawRect(extra.bevelLight, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Size(bw, size.height))
                                    drawRect(extra.bevelDark, androidx.compose.ui.geometry.Offset(size.width - bw, 0f), androidx.compose.ui.geometry.Size(bw, size.height))
                                }
                            }
                            .hoverable(interaction)
                            .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                            .clickable(interactionSource = interaction, indication = null) { onSelect(tab) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // the Loader tab wears the loader's own mark (NeoForge's fox, Fabric's roll, …)
                        if (tab == PackTab.LOADER && loaderName != null && PixelIcons.hasLoaderMark(loaderName)) LoaderIcon(loaderName, 16.dp, active = active, inactiveTint = ink)
                        else AppIcon(when (tab) {
                            PackTab.MODS -> Icons.Package; PackTab.RESOURCES -> Icons.Layers; PackTab.GRAPH -> Icons.Link2
                            PackTab.CONFIGS -> Icons.Settings; PackTab.LOADER -> Icons.Box; PackTab.GIT -> Icons.Clock; else -> Icons.Settings
                        }, if (active) MaterialTheme.colorScheme.primary else ink, 14.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(tab.label, style = dev.visualpakku.desktop.theme.PixelLabel, color = ink)
                        counts[tab]?.let {
                            Spacer(Modifier.width(7.dp))
                            Box(Modifier.clip(RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(extra.slot).padding(horizontal = 5.dp, vertical = 3.dp)) {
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
                .offset { androidx.compose.ui.unit.IntOffset(x.toInt(), 0) }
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
private fun PackLoading(id: dev.visualpakku.core.model.PackId, name: String?) {
    val extra = AppTheme.extra
    val title = name ?: id.path.fileName?.toString().orEmpty()
    Column(Modifier.fillMaxSize().padding(horizontal = dev.visualpakku.desktop.theme.Spacing.pageH, vertical = dev.visualpakku.desktop.theme.Spacing.sm)) {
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
                        MorphPackAvatar(id, title, 48.dp, dev.visualpakku.desktop.theme.Radii.sm, true)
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
                Modifier.size(64.dp).slot(corner = dev.visualpakku.desktop.theme.Radii.lg),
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
private fun WelcomeCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        modifier.height(150.dp).cardSurface(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick).padding(18.dp),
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
private fun FacetSelect(projects: List<ProjectEntry>, selected: dev.visualpakku.core.listing.ProjectFacet, onSelect: (dev.visualpakku.core.listing.ProjectFacet) -> Unit) {
    val options = dev.visualpakku.core.listing.ProjectFacet.entries
        .map { it to projects.count(it::matches) }
        .filter { (f, n) -> f == dev.visualpakku.core.listing.ProjectFacet.ALL || n > 0 || f == selected }
    fun label(f: dev.visualpakku.core.listing.ProjectFacet): String {
        val n = options.firstOrNull { it.first == f }?.second ?: 0
        return when (f) {
            dev.visualpakku.core.listing.ProjectFacet.ALL -> tr("All $n", "Alle $n")
            dev.visualpakku.core.listing.ProjectFacet.CLIENT -> "Client $n"
            dev.visualpakku.core.listing.ProjectFacet.SERVER -> "Server $n"
            dev.visualpakku.core.listing.ProjectFacet.NO_SIDE -> tr("Side unknown $n", "Seite unbekannt $n")
            dev.visualpakku.core.listing.ProjectFacet.LOCAL -> tr("Local $n", "Lokal $n")
        }
    }
    Select(selected, options.map { it.first }, ::label, onSelect, Modifier.width(150.dp))
}

/** "All 293 | Client 22 | Server 9 | No side 52 | Local 6" — counts and filter in one. */
@Composable
private fun Facets(projects: List<ProjectEntry>, selected: dev.visualpakku.core.listing.ProjectFacet, onSelect: (dev.visualpakku.core.listing.ProjectFacet) -> Unit) {
    val options = dev.visualpakku.core.listing.ProjectFacet.entries
        .map { it to projects.count(it::matches) }
        .filter { (f, n) -> f == dev.visualpakku.core.listing.ProjectFacet.ALL || n > 0 || f == selected }
    Segmented(options.map { it.first }, selected, color = { MaterialTheme.colorScheme.onSurface }, label = { f ->
        val n = options.first { it.first == f }.second
        when (f) {
            dev.visualpakku.core.listing.ProjectFacet.ALL -> tr("All $n", "Alle $n")
            dev.visualpakku.core.listing.ProjectFacet.CLIENT -> tr("Client $n", "Client $n")
            dev.visualpakku.core.listing.ProjectFacet.SERVER -> tr("Server $n", "Server $n")
            dev.visualpakku.core.listing.ProjectFacet.NO_SIDE -> tr("Side unknown $n", "Seite unbekannt $n")
            dev.visualpakku.core.listing.ProjectFacet.LOCAL -> tr("Local $n", "Lokal $n")
        }
    }, onSelect = onSelect)
}
