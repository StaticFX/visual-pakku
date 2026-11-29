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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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
    MODS, RESOURCES, GRAPH, GIT, EXPORT, SETTINGS;

    val label: String get() = when (this) {
        MODS -> tr("Mods", "Mods")
        RESOURCES -> tr("Resources", "Ressourcen")
        GRAPH -> tr("Dependencies", "Abhängigkeiten")
        GIT -> tr("Git", "Git")
        EXPORT -> tr("Export", "Export")
        SETTINGS -> tr("Settings", "Einstellungen")
    }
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
    val gitTab: @Composable () -> Unit = {},
    val onChangeIcon: () -> Unit = {},
    /** Compare a launcher instance with the pack: which files are missing there. */
    val onCheckInstance: () -> Unit = {},
    /** Set when the pack has a GitHub remote. */
    val onShare: (() -> Unit)? = null,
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
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (state) {
            PackState.NoSelection -> Welcome(actions)

            is PackState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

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
    // The detail panel is a drawer over the content, so the list keeps its width.
    Box(Modifier.fillMaxSize()) {
    PackContentMain(details, updates, busy, actions, meta, initialTab, selection, initialFilter)
    // Dim the list behind the drawer; clicking it closes the drawer.
    androidx.compose.animation.AnimatedVisibility(
        visible = selectedProject != null,
        enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
    ) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.32f))
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { selection.onSelect(null) })
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = selectedProject != null,
        modifier = Modifier.align(Alignment.CenterEnd),
        enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Emphasized)) { it } +
            androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(Motion.SHORT)) { it } +
            androidx.compose.animation.fadeOut(),
    ) {
        // keep showing the last project while sliding out
        var shown by remember { mutableStateOf(selectedProject) }
        if (selectedProject != null) shown = selectedProject
        shown?.let { p ->
            Surface(shadowElevation = 24.dp, color = MaterialTheme.colorScheme.surface) {
              Row {
                VerticalDivider(color = MaterialTheme.colorScheme.outline)
                ProjectDetailPanel(
                    p, details, meta[p.id], selection.graph,
                    onClose = { selection.onSelect(null) },
                    onSelect = { selection.onSelect(it) },
                    onAddDependency = selection.onAddDependency,
                )
              }
            }
        }
    }
    }
}

@Composable
private fun PackContentMain(
    details: PackDetails, updates: UpdatesState, busy: Set<String>, actions: PackScreenActions,
    meta: Map<String, ProjectMeta>, initialTab: String?, selection: PackSelection,
    initialFilter: dev.visualpakku.core.listing.ProjectFilter? = null,
) {
    var tab by remember(details.summary.id) { mutableStateOf(initialTab?.let(PackTab::valueOf) ?: PackTab.MODS) }
    var listFilter by remember(details.summary.id) { mutableStateOf(initialFilter ?: dev.visualpakku.core.listing.ProjectFilter()) }
    val filter = listFilter.text

    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    val resources = details.projects.filter { it.kind != ProjectKind.MOD }
    val available = (updates as? UpdatesState.Checked)?.available.orEmpty()

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
        PackHeader(details, actions, selection.graph, selection.issues, selection.gitStatus, onOpenGit = { tab = PackTab.GIT },
            link = selection.launcherLink, onOpenExportTab = { tab = PackTab.EXPORT })
        Spacer(Modifier.height(18.dp))
        selection.flow?.let { f ->
            val a = selection.flowActions
            PackFlow(f, PackFlowActions(
                onLinkInstance = a.onLinkInstance, onCheckInstance = a.onCheckInstance, onTakeIntoPack = a.onTakeIntoPack,
                onExport = a.onExport, onReviewPlanned = a.onReviewPlanned, onShare = a.onShare, onGetNew = a.onGetNew,
                // saving and setting up online happen in the Git tab
                onSave = { tab = PackTab.GIT }, onSetUpOnline = { tab = PackTab.GIT },
            ))
            Spacer(Modifier.height(14.dp))
        } ?: PlayChecklist(selection.todo) { name -> tab = PackTab.valueOf(name) }
        IssueDeltaBanner(selection.pendingIssues, selection.onShowChanges)

        val tabDots = buildSet {
            selection.gitStatus?.let { if (it.changes.isNotEmpty() || it.ahead > 0) add(PackTab.GIT) }
            if ((selection.launcherLink?.pending ?: 0) > 0) add(PackTab.EXPORT)
        }
        TabBar(tab, counts = mapOf(PackTab.RESOURCES to resources.size).filterValues { it > 0 }, dots = tabDots) { tab = it }
        Spacer(Modifier.height(14.dp))
        if (tab == PackTab.MODS || tab == PackTab.RESOURCES) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(filter, { listFilter = listFilter.copy(text = it) }, tr("Filter mods", "Mods filtern"), Modifier.width(220.dp), leadingIcon = Icons.Search)
                // the quick facets replace the stats line: they show the counts and filter at once
                val current = if (tab == PackTab.MODS) mods else resources
                Facets(current, listFilter.facet) { listFilter = listFilter.copy(facet = it) }
                FilterMenu(listFilter, { listFilter = it })
                SortMenu(listFilter.sort, hasDates = selection.addedDates.isNotEmpty()) { listFilter = listFilter.copy(sort = it) }
                Spacer(Modifier.weight(1f))
                // loud only when there's something to do
                if (available.isNotEmpty()) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = actions.onOpenUpdates) {
                        AppIcon(Icons.HardDriveDownload, size = 16.dp); Spacer(Modifier.width(8.dp)); Text(tr("Updates", "Updates"))
                        Spacer(Modifier.width(8.dp)); Pill("${available.size}", MaterialTheme.colorScheme.secondary, filled = true)
                    }
                } else {
                    androidx.compose.material3.TextButton(onClick = actions.onOpenUpdates,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = AppTheme.extra.muted)) {
                        IconLabel(Icons.HardDriveDownload, if (updates == UpdatesState.Checking) tr("Checking …", "Suche …") else tr("Check for updates", "Nach Updates suchen"))
                    }
                }
            }
            ActiveFilters(listFilter) { listFilter = it }
            SourcesBanner(selection.sources, selection.pending, selection.onLinkSources)
            Spacer(Modifier.height(14.dp))
        }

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

        androidx.compose.animation.AnimatedContent(
            targetState = tab,
            transitionSpec = { with(Motion) { fadeThrough(if (targetState.ordinal > initialState.ordinal) 1 else -1) } },
        ) { currentTab ->
        when (currentTab) {
            PackTab.MODS -> ProjectList(
                details, mods.filtered(),
                if (!filtering) tr("This pack has no mods yet.", "Dieses Pack enthält noch keine Mods.") else tr("No matches.", "Keine Treffer."),
                available, busy, actions.project, meta, selection.selected, selection.pending,
                addedDates = selection.addedDates.takeIf { showDates },
                sources = sourceMap,
            )
            PackTab.RESOURCES -> ProjectList(
                details, resources.filtered(),
                if (!filtering) tr("No resource packs, shaders or data packs.", "Keine Resource Packs, Shader oder Data Packs.") else tr("No matches.", "Keine Treffer."),
                available, busy, actions.project, meta, selection.selected, selection.pending,
                addedDates = selection.addedDates.takeIf { showDates },
                sources = sourceMap,
            )
            PackTab.GRAPH -> GraphView(details, selection.graph, meta, selection.selected, selection.onSelect)
            PackTab.GIT -> actions.gitTab()
            PackTab.EXPORT -> actions.exportTab()
            PackTab.SETTINGS -> PackSettings(details, actions)
        }
        }
    }
}

@Composable
private fun PackHeader(
    details: PackDetails, actions: PackScreenActions, graph: DependencyGraph?, issues: List<dev.visualpakku.core.issues.PackIssue>?,
    git: dev.visualpakku.core.git.GitStatus? = null, onOpenGit: () -> Unit = {},
    link: LauncherLink? = null, onOpenExportTab: () -> Unit = {},
) {
    val s = details.summary
    val extra = AppTheme.extra
    // Row A: identity + actions. Row B: quiet meta + status pills (only problems get color).
    Row(verticalAlignment = Alignment.Top) {
        WithTooltip(tr("Change icon", "Icon ändern")) {
            Box(Modifier.hoverScale(1.05f).clip(RoundedCornerShape(12.dp)).clickable(onClick = actions.onChangeIcon)) {
                PackAvatar(s.id.path, s.name, size = 48.dp, corner = 12.dp)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (s.version.isNotBlank()) Text("v${s.version}", color = extra.muted, style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Problems matter: a real button up front, set apart from the actions; the only red.
                    issues?.filter { it.severity != dev.visualpakku.core.issues.IssueSeverity.INFO }?.takeIf { it.isNotEmpty() }?.let { list ->
                        val errors = list.any { it.severity == dev.visualpakku.core.issues.IssueSeverity.ERROR }
                        BlockButton(variant = if (errors) BlockVariant.Danger else BlockVariant.Secondary, onClick = actions.onOpenIssues) {
                            AppIcon(Icons.TriangleAlert, if (errors) androidx.compose.material3.LocalContentColor.current else AppTheme.extra.warning, 16.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(trn(list.size, "1 problem", "${list.size} problems", "1 Problem", "${list.size} Probleme"),
                                color = if (errors) Color.Unspecified else AppTheme.extra.warning)
                        }
                        Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(24.dp).background(MaterialTheme.colorScheme.outline))
                    }
                    GitButton(git, actions, onOpenGit)
                    ExportButton(link, actions, onOpenExportTab)
                    SplitButton(
                        main = { IconLabel(Icons.Plus, tr("Add mods", "Mods hinzufügen")) },
                        onMain = actions.onOpenSearch,
                        menu = listOf(
                            MenuEntry(Icons.Search, tr("Search Modrinth / CurseForge", "Modrinth / CurseForge durchsuchen"), actions.onOpenSearch),
                            MenuEntry(Icons.ExternalLink, tr("Browse CurseForge in the browser", "CurseForge im Browser durchsuchen"), actions.onBrowseCurseForge),
                            MenuEntry(Icons.FilePlus, tr("Add a local file", "Lokale Datei hinzufügen"), actions.onAddLocalFile),
                        ),
                    )
                    PackMenu(actions)
                }
            }
            // quiet facts only: versions, platforms, the linked launcher instance
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val muted = MaterialTheme.typography.bodySmall
                Text((s.mcVersions.map { "Minecraft $it" } + s.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString("  ·  "), style = muted, color = extra.muted)
                s.targets.sortedBy { it.ordinal }.forEach { p ->
                    Text("  ·  ", style = muted, color = extra.subtle)
                    PixelIcon(PixelIcons.of(p), 12.dp, color = extra.muted)
                    Text(p.displayName, style = muted, color = extra.muted)
                }
                if (link != null) {
                    Text("  ·  ", style = muted, color = extra.subtle)
                    WithTooltip(tr("Linked launcher instance (last export)", "Verknüpfte Launcher-Instanz (letzter Export)")) {
                        Text(tr("→ ${link.launcher.displayName} “${link.instanceName}”", "→ ${link.launcher.displayName} „${link.instanceName}“"), style = muted, color = extra.muted,
                            modifier = Modifier.clickable(onClick = actions.onOpenSync))
                    }
                }
            }
        }
    }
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






@Composable
private fun PackSettings(details: PackDetails, actions: PackScreenActions) {
    val s = details.summary
    var name by remember(s) { mutableStateOf(s.name) }
    var version by remember(s) { mutableStateOf(s.version) }
    var author by remember(s) { mutableStateOf(s.author) }
    val changed = name != s.name || version != s.version || author != s.author

    Column(
        Modifier.centered(560.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            BlockButton(onClick = { actions.onSaveInfo(name, version, author) }, enabled = changed && name.isNotBlank()) { Text(tr("Save", "Speichern")) }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

        FieldLabel(tr("Icon", "Icon"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PackAvatar(s.id.path, s.name, 48.dp, 12.dp)
            Text(tr("Stored in the pack (.visualpakku/icon.png), so it's shared via git.", "Liegt im Pack (.visualpakku/icon.png) und wird über git mitgeteilt."),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            val hasIcon = remember(s.id, PackIcons.version) { dev.visualpakku.core.library.PackIcon.of(s.id.path) != null }
            if (hasIcon) TextButton(onClick = actions.onRemoveIcon) { Text(tr("Remove", "Entfernen")) }
            BlockButton(variant = BlockVariant.Secondary, onClick = actions.onChangeIcon) { IconLabel(Icons.FolderOpen, tr("Choose image …", "Bild wählen …")) }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

        FieldLabel(tr("Folder", "Ordner"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.id.value, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            TextButton(onClick = actions.onRevealFolder) { IconLabel(Icons.FolderOpen, tr("Open", "Öffnen")) }
        }
        FieldLabel("Minecraft & Loader")
        Text(
            "${s.mcVersions.joinToString()} · ${s.loaders.joinToString { "${it.displayName} ${it.version}" }} · ${s.target?.displayName ?: "?"}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(tr("Changing the version and loader of an existing pack is coming later.", "Version und Loader eines bestehenden Packs zu ändern kommt später."), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
    }
}

@Composable
private fun TabBar(selected: PackTab, counts: Map<PackTab, Int>, dots: Set<PackTab> = emptySet(), onSelect: (PackTab) -> Unit) {
    // underline tabs across the content width
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PackTab.entries.forEach { tab ->
                val active = tab == selected
                val line by androidx.compose.animation.animateColorAsState(
                    if (active) MaterialTheme.colorScheme.primary else Color.Transparent, androidx.compose.animation.core.tween(Motion.SHORT),
                )
                Column(Modifier.width(IntrinsicSize.Max).clip(RoundedCornerShape(6.dp)).clickable { onSelect(tab) }) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tab.label, style = MaterialTheme.typography.labelLarge, color = if (active) MaterialTheme.colorScheme.onSurface else AppTheme.extra.muted)
                        counts[tab]?.let { Spacer(Modifier.width(6.dp)); Text("$it", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle) }
                        if (tab in dots) { Spacer(Modifier.width(6.dp)); Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(AppTheme.extra.pending)) }
                    }
                    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp).background(line))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)))
    }
}

/** First-run / nothing-selected screen with the three ways to get a pack. */
@Composable
private fun Welcome(actions: PackScreenActions) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Box, MaterialTheme.colorScheme.primary, 32.dp) }
            Text(tr("Welcome", "Willkommen"), style = MaterialTheme.typography.headlineSmall)
            Text(
                tr("Manage modpacks for Modrinth and CurseForge and sync them into your launcher.", "Verwalte Modpacks für Modrinth und CurseForge und synchronisiere sie in deinen Launcher."),
                color = AppTheme.extra.muted, style = MaterialTheme.typography.bodyMedium,
            )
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
    Column(
        modifier.height(150.dp).hoverScale(1.03f).clip(MaterialTheme.shapes.large).background(AppTheme.extra.card).clickable(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIcon(icon, MaterialTheme.colorScheme.primary, 22.dp)
        Spacer(Modifier.weight(1f))
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}


/** "3 mods have a better source  [Link all]" above the list. */
@Composable
private fun SourcesBanner(sources: dev.visualpakku.core.resync.ResyncResult?, pending: dev.visualpakku.desktop.state.Pending, onLink: (List<dev.visualpakku.core.resync.ResyncFinding>) -> Unit) {
    val open = sources?.findings.orEmpty().filter { f ->
        val id = when (f) { is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform -> f.localId; is dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform -> f.projectId }
        id !in pending.linking
    }
    if (open.isEmpty()) return
    val extra = AppTheme.extra
    val color = MaterialTheme.colorScheme.secondary
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(MaterialTheme.shapes.medium).background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.35f), MaterialTheme.shapes.medium).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Link2, color, 16.dp)
            Text(trn(open.size, "1 mod has a better source", "${open.size} mods have a better source", "1 Mod hat eine bessere Quelle", "${open.size} Mods haben eine bessere Quelle"),
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = { onLink(open) }) { IconLabel(Icons.Pickaxe, tr("Link all", "Alle verknüpfen")) }
        }
        val switches = open.any { it is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform && it.switchesTarget }
        val hint = buildList {
            add(tr("Local files that are on Modrinth or CurseForge become normal projects (updates, dependencies, server pack).",
                "Lokale Dateien, die es auf Modrinth oder CurseForge gibt, werden normale Projekte (Updates, Abhängigkeiten, Server-Pack)."))
            if (switches) add(tr("The pack will target Modrinth + CurseForge.", "Das Pack zielt dann auf Modrinth + CurseForge."))
        }.joinToString(" ")
        Text(hint, style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(start = 26.dp))
        sources?.notes?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(start = 26.dp)) }
    }
}


/** "⋯" in the top-right corner: less frequent and destructive actions. */
@Composable
private fun PackMenu(actions: PackScreenActions) {
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Box {
        WithTooltip(tr("More", "Mehr")) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { open = true }) { AppIcon(Icons.Ellipsis, size = 16.dp) }
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) },
                    onClick = { open = false; onClick() },
                )
            item(Icons.ListChecks, tr("Check an instance …", "Instanz prüfen …"), onClick = actions.onCheckInstance)
            item(Icons.FolderOpen, tr("Open pack folder", "Pack-Ordner öffnen"), onClick = actions.onRevealFolder)
            item(Icons.Box, tr("Change icon …", "Icon ändern …"), onClick = actions.onChangeIcon)
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.X, tr("Remove from list", "Aus der Liste entfernen"), AppTheme.extra.muted, actions.onRemoveFromList)
            item(Icons.Trash2, tr("Delete pack …", "Pack löschen …"), MaterialTheme.colorScheme.error) { confirmDelete = true }
        }
    }
    if (confirmDelete) Modal({ confirmDelete = false }, width = 460.dp) {
        Text(tr("Delete this pack?", "Dieses Pack löschen?"), style = MaterialTheme.typography.titleLarge)
        Text(tr("The pack folder is moved to the trash. Copies on GitHub and in launchers are not touched.",
            "Der Pack-Ordner wird in den Papierkorb verschoben. Kopien auf GitHub und in Launchern bleiben unberührt."), color = AppTheme.extra.muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { confirmDelete = false }) { Text(tr("Cancel", "Abbrechen")) }
            Spacer(Modifier.width(8.dp))
            BlockButton(variant = BlockVariant.Danger, onClick = { confirmDelete = false; actions.onDeletePack() }) { IconLabel(Icons.Trash2, tr("Move to trash", "In den Papierkorb")) }
        }
    }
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
            dev.visualpakku.core.listing.ProjectFacet.NO_SIDE -> tr("No side $n", "Ohne Seite $n")
            dev.visualpakku.core.listing.ProjectFacet.LOCAL -> tr("Local $n", "Lokal $n")
        }
    }, onSelect = onSelect)
}

/** Git as one button: quiet "GitHub ✓" when clean, "↑ Commit & push" with a count when there's work. */
@Composable
private fun GitButton(git: dev.visualpakku.core.git.GitStatus?, actions: PackScreenActions, onOpenGit: () -> Unit) {
    val share = actions.onShare
    val shareEntry = share?.let { MenuEntry(Icons.Link2, tr("Share …", "Teilen …"), it) }
    when {
        git == null -> Unit
        !git.isRepo || git.remoteUrl == null -> SplitButton(
            main = { PixelIcon(PixelIcons.GitHub, 16.dp); Spacer(Modifier.width(8.dp)); Text(tr("Connect GitHub", "Mit GitHub verbinden")) },
            onMain = onOpenGit, variant = BlockVariant.Secondary,
            header = tr("Not on GitHub yet", "Noch nicht auf GitHub"),
            menu = listOf(MenuEntry(Icons.GitBranch, tr("Open Git tab", "Git-Tab öffnen"), onOpenGit)),
        )
        else -> {
            val dirty = git.changes.size
            val pending = dirty + git.ahead
            val summary = buildList {
                if (dirty > 0) add(trn(dirty, "1 uncommitted change", "$dirty uncommitted changes", "1 Änderung nicht committet", "$dirty Änderungen nicht committet"))
                if (git.ahead > 0) add(tr("${git.ahead} to push", "${git.ahead} zu pushen"))
                if (git.behind > 0) add(tr("${git.behind} to pull", "${git.behind} zu holen"))
            }.joinToString(" · ").ifEmpty { tr("Up to date with ${git.branch ?: "GitHub"}", "Aktuell mit ${git.branch ?: "GitHub"}") }
            SplitButton(
                main = {
                    if (pending > 0) IconLabel(Icons.Upload, if (dirty > 0) tr("Commit & push", "Commit & Push") else tr("Push", "Push"))
                    else { PixelIcon(PixelIcons.GitHub, 16.dp); Spacer(Modifier.width(8.dp)); Text(tr("GitHub ✓", "GitHub ✓")) }
                },
                onMain = if (pending > 0 || shareEntry == null) onOpenGit else share!!,
                variant = BlockVariant.Secondary, badge = pending.takeIf { it > 0 }, header = summary,
                menu = listOfNotNull(
                    MenuEntry(Icons.Upload, if (dirty > 0) tr("Commit & push", "Commit & Push") else tr("Push / pull", "Push / Pull"), onOpenGit).takeIf { pending > 0 || git.behind > 0 },
                    shareEntry,
                    MenuEntry(Icons.GitBranch, tr("Open Git tab", "Git-Tab öffnen"), onOpenGit),
                ),
            )
        }
    }
}

/** Export carries the launcher state: "Export to Prism ③" when the linked instance is behind. */
@Composable
private fun ExportButton(link: LauncherLink?, actions: PackScreenActions, onOpenExportTab: () -> Unit) {
    val behind = (link?.pending ?: 0) > 0
    SplitButton(
        main = { IconLabel(Icons.Monitor, if (behind) tr("Export to ${link!!.launcher.displayName}", "Nach ${link!!.launcher.displayName} exportieren") else tr("Export", "Exportieren")) },
        onMain = actions.onOpenSync,
        variant = BlockVariant.Secondary,
        badge = link?.pending?.takeIf { it > 0 },
        header = when {
            link == null -> tr("Not exported to a launcher yet", "Noch in keinen Launcher exportiert")
            link.pending == null -> tr("${link.launcher.displayName} · ${link.instanceName}", "${link.launcher.displayName} · ${link.instanceName}")
            behind -> trn(link.pending, "${link.launcher.displayName} · 1 change not exported", "${link.launcher.displayName} · ${link.pending} changes not exported",
                "${link.launcher.displayName} · 1 Änderung nicht exportiert", "${link.launcher.displayName} · ${link.pending} Änderungen nicht exportiert")
            else -> tr("${link.launcher.displayName} · up to date", "${link.launcher.displayName} · aktuell")
        },
        menu = listOf(
            MenuEntry(Icons.Monitor, tr("Export to another launcher", "In anderen Launcher exportieren"), actions.onExportElsewhere),
            MenuEntry(Icons.Upload, tr("Export as file (.mrpack, CurseForge zip, server pack)", "Als Datei exportieren (.mrpack, CurseForge-Zip, Server-Pack)"), onOpenExportTab),
        ),
    )
}

/** "Before you play": everything that's still open, each with its one-click action. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlayChecklist(todo: List<PlayTodo>, onTab: (String) -> Unit) {
    androidx.compose.animation.AnimatedVisibility(todo.isNotEmpty(), enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
        val extra = AppTheme.extra
        val accent = MaterialTheme.colorScheme.secondary
        Column {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(accent.copy(alpha = 0.09f))
                    .border(1.dp, accent.copy(alpha = 0.25f), MaterialTheme.shapes.large).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(Icons.ListChecks, accent, 18.dp)
                    Text(tr("Before you play", "Vor dem Spielen"), fontWeight = FontWeight.SemiBold)
                }
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    todo.forEach { item ->
                        Row(
                            Modifier.clip(MaterialTheme.shapes.medium).background(extra.card).padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppIcon(item.icon, extra.muted, 14.dp)
                            Text(item.text, style = MaterialTheme.typography.bodySmall)
                            androidx.compose.material3.TextButton(
                                onClick = { item.tab?.let(onTab) ?: item.onClick?.invoke() },
                                contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(30.dp),
                            ) { Text(item.action, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
