package dev.visualpakku.desktop.ui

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

private enum class PackTab(val label: String) { MODS("Mods"), RESOURCES("Ressourcen"), GRAPH("Abhängigkeiten"), GIT("Git"), EXPORT("Export"), SETTINGS("Einstellungen") }

/** Dependency data and selection for the pack screen. */
class PackSelection(
    val graph: DependencyGraph? = null,
    val issues: List<dev.visualpakku.core.issues.PackIssue>? = null,
    val selected: String? = null,
    val onSelect: (String?) -> Unit = {},
    val onAddDependency: (DependencyEdge) -> Unit = {},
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
    val gitTab: @Composable () -> Unit = {},
)

@Composable
fun PackScreen(
    state: PackState, updates: UpdatesState, busy: Set<String>, actions: PackScreenActions,
    meta: Map<String, ProjectMeta> = emptyMap(),
    /** For previews/tests: which tab to start on. */
    initialTab: String? = null,
    selection: PackSelection = PackSelection(),
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (state) {
            PackState.NoSelection -> Welcome(actions)

            is PackState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

            is PackState.Error -> CenteredMessage("Pack konnte nicht geladen werden", state.message, icon = Icons.TriangleAlert) {
                OutlinedButton(modifier = Modifier.hoverScale(1.03f), onClick = actions.onRetry) { IconLabel(Icons.RefreshCw, "Erneut versuchen") }
            }

            is PackState.Success -> androidx.compose.animation.AnimatedContent(
                targetState = state.details,
                transitionSpec = { with(Motion) { fadeThrough() } },
                contentKey = { it.summary.id },
            ) { details -> PackContent(details, updates, busy, actions, meta, initialTab, selection) }
        }
    }
}

@Composable
private fun PackContent(
    details: PackDetails, updates: UpdatesState, busy: Set<String>, actions: PackScreenActions,
    meta: Map<String, ProjectMeta>, initialTab: String?, selection: PackSelection,
) {
    val selectedProject = selection.selected?.let(details::projectById)
    // The detail panel is a drawer over the content, so the list keeps its width.
    Box(Modifier.fillMaxSize()) {
    PackContentMain(details, updates, busy, actions, meta, initialTab, selection)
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
) {
    var tab by remember(details.summary.id) { mutableStateOf(initialTab?.let(PackTab::valueOf) ?: PackTab.MODS) }
    var filter by remember(details.summary.id) { mutableStateOf("") }

    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    val resources = details.projects.filter { it.kind != ProjectKind.MOD }
    val available = (updates as? UpdatesState.Checked)?.available.orEmpty()

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
        PackHeader(details, actions, selection.graph, selection.issues)
        Spacer(Modifier.height(20.dp))

        TabBar(tab, counts = mapOf(PackTab.MODS to mods.size, PackTab.RESOURCES to resources.size)) { tab = it }
        Spacer(Modifier.height(14.dp))
        if (tab == PackTab.MODS || tab == PackTab.RESOURCES) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(filter, { filter = it }, "Filtern …", Modifier.width(260.dp), leadingIcon = Icons.Search)
                Spacer(Modifier.weight(1f))
                if (available.isNotEmpty()) {
                    Button(modifier = Modifier.hoverScale(1.03f), onClick = actions.onOpenUpdates) { IconLabel(Icons.ArrowUp, "${available.size} Updates ansehen") }
                } else {
                    OutlinedButton(modifier = Modifier.hoverScale(1.03f), onClick = actions.onOpenUpdates) {
                        IconLabel(Icons.HardDriveDownload, if (updates == UpdatesState.Checking) "Suche …" else "Updates")
                    }
                }
                OutlinedButton(modifier = Modifier.hoverScale(1.03f), onClick = actions.onAddLocalFile) { IconLabel(Icons.FilePlus, "Lokale Datei …") }
            }
            Spacer(Modifier.height(14.dp))
        }

        fun List<ProjectEntry>.filtered() =
            if (filter.isBlank()) this
            else filter { p -> p.name.contains(filter, ignoreCase = true) || p.slugs.values.any { it.contains(filter, true) } }

        androidx.compose.animation.AnimatedContent(
            targetState = tab,
            transitionSpec = { with(Motion) { fadeThrough(if (targetState.ordinal > initialState.ordinal) 1 else -1) } },
        ) { currentTab ->
        when (currentTab) {
            PackTab.MODS -> ProjectList(
                details, mods.filtered(),
                if (filter.isBlank()) "Dieses Pack enthält noch keine Mods." else "Keine Treffer.",
                available, busy, actions.project, meta, selection.selected,
            )
            PackTab.RESOURCES -> ProjectList(
                details, resources.filtered(),
                if (filter.isBlank()) "Keine Resource Packs, Shader oder Data Packs." else "Keine Treffer.",
                available, busy, actions.project, meta, selection.selected,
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
private fun PackHeader(details: PackDetails, actions: PackScreenActions, graph: DependencyGraph?, issues: List<dev.visualpakku.core.issues.PackIssue>?) {
    val s = details.summary
    val extra = AppTheme.extra
    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    Row(verticalAlignment = Alignment.CenterVertically) {
        InitialsAvatar(s.name, size = 64.dp, corner = 16.dp)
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
                    add("${mods.size} Mods")
                    add("$client nur Client")
                    add("$server nur Server")
                    if (unknown > 0) add("$unknown ohne Seitenangabe")
                    if (local > 0) add("$local lokal")
                    if (manual > 0) add("$manual manueller Download")
                }.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = extra.muted,
            )

        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            issues?.filter { it.severity != dev.visualpakku.core.issues.IssueSeverity.INFO }?.takeIf { it.isNotEmpty() }?.let { list ->
                val worst = list.minOf { it.severity }
                val color = severityColor(worst)
                OutlinedButton(
                    modifier = Modifier.hoverScale(1.03f), onClick = actions.onOpenIssues,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
                    border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.6f)),
                ) { IconLabel(Icons.TriangleAlert, "${list.size} Problem${if (list.size == 1) "" else "e"}") }
            }
            OutlinedButton(modifier = Modifier.hoverScale(1.03f), onClick = actions.onOpenSync) { IconLabel(Icons.RefreshCw, "Synchronisieren …") }
            Button(modifier = Modifier.hoverScale(1.03f), onClick = actions.onOpenSearch) { IconLabel(Icons.Plus, "Hinzufügen") }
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
        Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FieldLabel("Name")
        TextInput(name, { name = it })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("Version"); TextInput(version, { version = it }, placeholder = "1.0.0")
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("Autor"); TextInput(author, { author = it })
            }
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            Button(modifier = Modifier.hoverScale(1.03f), onClick = { actions.onSaveInfo(name, version, author) }, enabled = changed && name.isNotBlank()) { Text("Speichern") }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

        FieldLabel("Ordner")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.id.value, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            TextButton(onClick = actions.onRevealFolder) { IconLabel(Icons.FolderOpen, "Öffnen") }
        }
        FieldLabel("Minecraft & Loader")
        Text(
            "${s.mcVersions.joinToString()} · ${s.loaders.joinToString { "${it.displayName} ${it.version}" }} · ${s.target?.displayName ?: "?"}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("Version und Loader eines bestehenden Packs zu ändern kommt später.", style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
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
            Text("Willkommen", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Verwalte Modpacks für Modrinth und CurseForge und synchronisiere sie in deinen Launcher.",
                color = AppTheme.extra.muted, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WelcomeCard(Icons.Plus, "Neues Pack", "Leeres Pack für eine Minecraft-Version anlegen", Modifier.weight(1f), actions.onNewPack)
                WelcomeCard(Icons.FolderInput, "Importieren", "Aus Launcher-Instanz oder .mrpack", Modifier.weight(1f), actions.onImport)
                WelcomeCard(Icons.FolderOpen, "Pakku-Ordner", "Bestehendes Pakku-Pack öffnen", Modifier.weight(1f), actions.onOpenFolder)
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
