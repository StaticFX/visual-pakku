package dev.visualpakku.desktop.ui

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
)

/** "Linked to Prism: Willy Brandtmeister · 3 changes not exported". [pending] null while comparing. */
data class LauncherLink(val launcher: dev.visualpakku.core.instances.LauncherKind, val instanceName: String, val pending: Int?)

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
    val gitTab: @Composable () -> Unit = {},
    val onChangeIcon: () -> Unit = {},
    /** Set when the pack has a GitHub remote. */
    val onShare: (() -> Unit)? = null,
    val onRemoveFromList: () -> Unit = {},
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
        PackHeader(details, actions, selection.graph, selection.issues, selection.gitStatus, onOpenGit = { tab = PackTab.GIT }, link = selection.launcherLink)
        Spacer(Modifier.height(20.dp))
        IssueDeltaBanner(selection.pendingIssues, selection.onShowChanges)

        TabBar(tab, counts = mapOf(PackTab.MODS to mods.size, PackTab.RESOURCES to resources.size)) { tab = it }
        Spacer(Modifier.height(14.dp))
        if (tab == PackTab.MODS || tab == PackTab.RESOURCES) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(filter, { listFilter = listFilter.copy(text = it) }, tr("Filter …", "Filtern …"), Modifier.width(260.dp), leadingIcon = Icons.Search)
                FilterMenu(listFilter, { listFilter = it })
                SortMenu(listFilter.sort, hasDates = selection.addedDates.isNotEmpty()) { listFilter = listFilter.copy(sort = it) }
                Spacer(Modifier.weight(1f))
                if (available.isNotEmpty()) {
                    BlockButton(onClick = actions.onOpenUpdates) { IconLabel(Icons.ArrowUp, trn(available.size, "View 1 update", "View ${available.size} updates", "1 Update ansehen", "${available.size} Updates ansehen")) }
                } else {
                    BlockButton(variant = BlockVariant.Secondary, onClick = actions.onOpenUpdates) {
                        IconLabel(Icons.HardDriveDownload, if (updates == UpdatesState.Checking) tr("Checking …", "Suche …") else tr("Updates", "Updates"))
                    }
                }
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onAddLocalFile) { IconLabel(Icons.FilePlus, tr("Local file …", "Lokale Datei …")) }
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
    link: LauncherLink? = null,
) {
    val s = details.summary
    val extra = AppTheme.extra
    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    Row(verticalAlignment = Alignment.CenterVertically) {
        WithTooltip(tr("Change icon", "Icon ändern")) {
            Box(Modifier.hoverScale(1.05f).clip(RoundedCornerShape(16.dp)).clickable(onClick = actions.onChangeIcon)) {
                PackAvatar(s.id.path, s.name, size = 64.dp, corner = 16.dp)
            }
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(s.name, style = MaterialTheme.typography.headlineSmall)
                if (s.version.isNotBlank()) Text("v${s.version}", color = extra.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                s.mcVersions.forEach { Pill("Minecraft $it", MaterialTheme.colorScheme.onSurface) }
                s.loaders.forEach { Pill("${it.displayName} ${it.version}", MaterialTheme.colorScheme.primary) }
                s.targets.sortedBy { it.ordinal }.forEach { PlatformBadge(it) }
            }
            val client = mods.count { it.side == Side.CLIENT }
            val server = mods.count { it.side == Side.SERVER }
            val unknown = mods.count { it.side == null }
            val manual = details.projects.count { it.requiresManualDownload }
            val local = details.projects.count { it.isLocal }
            Text(
                buildList {
                    add(trn(mods.size, "1 mod", "${mods.size} mods", "1 Mod", "${mods.size} Mods"))
                    add(tr("$client client only", "$client nur Client"))
                    add(tr("$server server only", "$server nur Server"))
                    if (unknown > 0) add(tr("$unknown without side", "$unknown ohne Seitenangabe"))
                    if (local > 0) add(tr("$local local", "$local lokal"))
                    if (manual > 0) add(trn(manual, "1 manual download", "$manual manual downloads", "1 manueller Download", "$manual manuelle Downloads"))
                }.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = extra.muted,
            )
            GitStateChip(git, onOpenGit)
            LauncherLinkLine(link, actions.onOpenSync)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            issues?.filter { it.severity != dev.visualpakku.core.issues.IssueSeverity.INFO }?.takeIf { it.isNotEmpty() }?.let { list ->
                val worst = list.minOf { it.severity }
                val color = severityColor(worst)
                BlockButton(
                    variant = if (worst == dev.visualpakku.core.issues.IssueSeverity.ERROR) BlockVariant.Danger else BlockVariant.Secondary,
                    onClick = actions.onOpenIssues,
                ) { IconLabel(Icons.TriangleAlert, trn(list.size, "1 problem", "${list.size} problems", "1 Problem", "${list.size} Probleme")) }
            }
            actions.onShare?.let { share ->
                BlockButton(variant = BlockVariant.Secondary, onClick = share) {
                    PixelIcon(PixelIcons.GitHub, 16.dp); Spacer(Modifier.width(8.dp)); Text(tr("Share", "Teilen"))
                }
            }
            WithTooltip(tr("Export the pack into a launcher (Prism, CurseForge, Modrinth App, GDLauncher)", "Pack in einen Launcher exportieren (Prism, CurseForge, Modrinth App, GDLauncher)")) {
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onOpenSync) { IconLabel(Icons.Monitor, tr("Export to launcher …", "In Launcher exportieren …")) }
            }
            BlockButton(onClick = actions.onOpenSearch) { IconLabel(Icons.Plus, tr("Add mods", "Mods hinzufügen")) }
            PackMenu(actions)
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
private fun TabBar(selected: PackTab, counts: Map<PackTab, Int>, onSelect: (PackTab) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(AppTheme.extra.card).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PackTab.entries.forEach { tab ->
            val active = tab == selected
            val bg by androidx.compose.animation.animateColorAsState(
                if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                androidx.compose.animation.core.tween(Motion.SHORT),
            )
            Row(
                Modifier.clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tab.label, style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else AppTheme.extra.muted,
                )
                counts[tab]?.let {
                    Spacer(Modifier.width(6.dp))
                    Text("$it", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
                }
            }
        }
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

/** Git state in the pack header, like "uncommitted changes" in an editor. Click: open the Git tab. */
@Composable
private fun GitStateChip(git: dev.visualpakku.core.git.GitStatus?, onOpenGit: () -> Unit) {
    if (git == null) return
    val extra = AppTheme.extra
    val dirty = git.changes.size
    val (dot, text, action) = when {
        !git.isRepo || git.remoteUrl == null -> Triple(extra.subtle, tr("Not connected to GitHub", "Nicht mit GitHub verbunden"), tr("Connect", "Verbinden"))
        dirty > 0 || git.ahead > 0 -> Triple(extra.pending, buildList {
            if (dirty > 0) add(trn(dirty, "1 uncommitted change", "$dirty uncommitted changes", "1 Änderung nicht committet", "$dirty Änderungen nicht committet"))
            if (git.ahead > 0) add(tr("↑${git.ahead} to push", "↑${git.ahead} zu pushen"))
            if (git.behind > 0) add(tr("↓${git.behind} to pull", "↓${git.behind} zu holen"))
        }.joinToString(" · "), if (dirty > 0) tr("Commit & push", "Commit & Push") else tr("Push", "Push"))
        git.behind > 0 -> Triple(MaterialTheme.colorScheme.secondary, tr("↓${git.behind} new on GitHub", "↓${git.behind} neu auf GitHub"), tr("Pull", "Pull"))
        else -> Triple(MaterialTheme.colorScheme.primary, tr("Up to date on GitHub", "Auf GitHub aktuell"), null)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(dot))
        Text(text, style = MaterialTheme.typography.bodySmall, color = if (action == null) dot else MaterialTheme.colorScheme.onSurface)
        if (action != null) androidx.compose.material3.TextButton(onClick = onOpenGit, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(24.dp)) {
            Text(action, style = MaterialTheme.typography.labelMedium)
        }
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

/** Which launcher instance the pack is linked to, and whether it's behind. Click: export. */
@Composable
private fun LauncherLinkLine(link: LauncherLink?, onExport: () -> Unit) {
    val extra = AppTheme.extra
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (link == null) {
            Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(extra.subtle))
            Text(tr("Not exported to a launcher yet", "Noch in keinen Launcher exportiert"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            androidx.compose.material3.TextButton(onClick = onExport, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(24.dp)) {
                Text(tr("Export", "Exportieren"), style = MaterialTheme.typography.labelMedium)
            }
            return@Row
        }
        val behind = (link.pending ?: 0) > 0
        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (behind) extra.pending else launcherColor(link.launcher)))
        Text(
            tr("Linked to ${link.launcher.displayName}: ${link.instanceName}", "Verknüpft mit ${link.launcher.displayName}: ${link.instanceName}") +
                when {
                    link.pending == null -> ""
                    behind -> " · " + trn(link.pending, "1 change not exported", "${link.pending} changes not exported", "1 Änderung nicht exportiert", "${link.pending} Änderungen nicht exportiert")
                    else -> tr(" · up to date", " · aktuell")
                },
            style = MaterialTheme.typography.bodySmall, color = if (behind) MaterialTheme.colorScheme.onSurface else extra.muted,
        )
        if (behind) androidx.compose.material3.TextButton(onClick = onExport, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(24.dp)) {
            Text(tr("Show & export", "Anzeigen & exportieren"), style = MaterialTheme.typography.labelMedium)
        }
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
