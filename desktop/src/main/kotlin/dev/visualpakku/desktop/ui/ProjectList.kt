package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Callbacks for actions on a single project card. */
class ProjectActions(
    val onSideChange: (ProjectEntry, Side) -> Unit,
    val onRemove: (ProjectEntry) -> Unit,
    val onUpdate: (ProjectEntry) -> Unit,
    val onSelect: (ProjectEntry) -> Unit = {},
    /** Stage "link this local file / project to the platform source that was found". */
    val onLinkSource: (dev.visualpakku.core.resync.ResyncFinding) -> Unit = {},
    /** Left click: the project's page (Modrinth in the app, CurseForge in the browser). */
    val onOpenPage: ((ProjectEntry) -> Unit)? = null,
    /** Right click menu. */
    val onEdit: (ProjectEntry) -> Unit = {},
    val onFindOnModrinth: (ProjectEntry) -> Unit = {},
    val onFindOnCurseForge: (ProjectEntry) -> Unit = {},
    val onLinkTo: (ProjectEntry, dev.visualpakku.core.model.Platform) -> Unit = { _, _ -> },
    /** Pin (true) or unpin the version: pinned mods are skipped by updates. */
    val onPin: ((ProjectEntry, Boolean) -> Unit)? = null,
    /** Opens the Dependencies tab focused on this project; null hides the menu item. */
    val onShowInGraph: ((ProjectEntry) -> Unit)? = null,
    /** Opens the Configs tab on this project's config file; shown when [hasConfig]. */
    val onEditConfig: ((ProjectEntry) -> Unit)? = null,
    val hasConfig: (ProjectEntry) -> Boolean = { false },
) {
    /** The same actions plus the ones the pack screen adds: the graph and the config editor. */
    fun extended(showInGraph: (ProjectEntry) -> Unit, editConfig: (ProjectEntry) -> Unit, hasConfig: (ProjectEntry) -> Boolean) =
        ProjectActions(onSideChange, onRemove, onUpdate, onSelect, onLinkSource, onOpenPage, onEdit,
            onFindOnModrinth, onFindOnCurseForge, onLinkTo, onPin, showInGraph, editConfig, hasConfig)
}

/**
 * The launcher side of the list: how each pack file looks in the linked instance, and what the
 * instance has that the pack doesn't. [states] null while comparing.
 */
class InstanceColumn(
    val launcher: String,
    val states: Map<String, dev.visualpakku.core.sync.ChangeKind>?,
    val extra: List<String>,
    val removed: List<String>,
    val onReview: () -> Unit,
    val onUpdate: () -> Unit,
    /** Files in the instance that are a second copy of a mod: path -> mod id. */
    val duplicateOf: Map<String, String> = emptyMap(),
    val onFixDuplicates: () -> Unit = {},
) {
    fun stateOf(p: ProjectEntry): dev.visualpakku.core.sync.ChangeKind? =
        states?.let { it[p.id] ?: p.fileName?.let { f -> it["file:$f"] } }
}

private data class Section(val title: String, val hint: String?, val projects: List<ProjectEntry>)

/**
 * Projects grouped into: what the user picked, what came in as a dependency, and local files.
 * "Dependency" = something else in the pack requires it.
 */
private fun sections(projects: List<ProjectEntry>, withUpdate: Set<String> = emptySet()): List<Section> {
    // after a check, mods with an update come first in their own section
    val updating = projects.filter { it.id in withUpdate }
    val rest = projects - updating.toSet()
    val local = rest.filter { it.isLocal }
    val deps = rest.filter { !it.isLocal && it.dependentIds.isNotEmpty() }
    val main = rest - local.toSet() - deps.toSet()
    return listOf(
        Section(tr("Updates available", "Updates verfügbar"), null, updating),
        Section(tr("Added", "Hinzugefügt"), null, main),
        Section(tr("Dependencies", "Abhängigkeiten"), tr("Needed by other projects in the pack", "Werden von anderen Projekten im Pack gebraucht"), deps),
        Section(tr("Local files", "Lokale Dateien"), tr("Added manually, e.g. from CurseForge", "Manuell hinzugefügt, z. B. von CurseForge"), local),
    ).filter { it.projects.isNotEmpty() }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProjectList(
    details: PackDetails,
    projects: List<ProjectEntry>,
    emptyText: String,
    updates: Map<String, AvailableUpdate>,
    busy: Set<String>,
    actions: ProjectActions,
    meta: Map<String, ProjectMeta> = emptyMap(),
    selected: String? = null,
    pending: dev.visualpakku.desktop.state.Pending = dev.visualpakku.desktop.state.Pending(),
    /** Shown on each card when sorting by date. */
    addedDates: Map<String, Long>? = null,
    /** Better sources found in the background, keyed by entry id. */
    sources: Map<String, dev.visualpakku.core.resync.ResyncFinding> = emptyMap(),
    /** The linked instance's side; null when the pack isn't linked. */
    instance: InstanceColumn? = null,
    /** Content above the list that scrolls with it (the pack header, tabs, toolbar). */
    header: (@Composable () -> Unit)? = null,
) {
    val empty = projects.isEmpty() && instance?.extra.isNullOrEmpty()
    if (empty && header == null) { CenteredMessage(emptyText, icon = Icons.Package); return }
    val grouped = sections(projects, projects.filter { updates[it.id] != null && it.id !in pending.updating }.map { it.id }.toSet())
    // room for "Update" buttons only when some row has one
    androidx.compose.foundation.layout.BoxWithConstraints {
    val narrow = maxWidth < 860.dp
    val cols = if (narrow) ListColumns(124.dp, 64.dp, 112.dp) else ListColumns(168.dp, 132.dp, 136.dp)
    val slot = if (projects.any { updates[it.id] != null && it.id !in pending.updating }) cols.update else 0.dp
    androidx.compose.runtime.CompositionLocalProvider(LocalUpdateSlot provides slot, LocalListColumns provides cols) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 80.dp),
    ) {
        // one list for every state: the header (with the search field) stays the same item, so
        // typing never moves it to a new place and the field keeps its focus
        header?.let { h -> item(key = "header") { h() } }
        if (empty) item(key = "empty") { CenteredMessage(emptyText, icon = Icons.Package) }
        grouped.forEachIndexed { index, section ->
            if (grouped.size > 1 || index > 0) item(key = "section:${section.title}") {
                Box(Modifier.animateItem()) { SectionHeader(section, first = false) }
            }
            items(section.projects, key = { it.id }) {
                ProjectCard(it, details, updates[it.id], it.id in busy, actions, meta[it.id], Modifier.animateItem(), it.id == selected, pending,
                    addedAt = addedDates?.let { d -> d[it.id] ?: -1L }, source = sources[it.id], instance = instance)
            }
        }
        // what the instance has beyond the pack
        if (instance != null && (instance.extra.isNotEmpty() || instance.removed.isNotEmpty())) {
            item(key = "section:launcher-only") {
                Row(Modifier.padding(top = 14.dp, bottom = 2.dp, start = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Only in ${instance.launcher}", "Nur in ${instance.launcher}").uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.warning)
                    Text("${instance.extra.size + instance.removed.size}", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
                    Text(tr("In the instance, not in the pack", "In der Instanz, nicht im Pack"), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
                }
            }
            items(instance.extra, key = { "extra:$it" }) { LauncherOnlyRow(it, removed = false, instance) }
            items(instance.removed, key = { "removed:$it" }) { LauncherOnlyRow(it, removed = true, instance) }
        }
    }
    }
    }
}

@Composable
private fun SectionHeader(section: Section, first: Boolean) {
    Row(
        Modifier.padding(top = if (first) 0.dp else 18.dp, bottom = 6.dp, start = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(section.title.uppercase(), style = dev.visualpakku.desktop.theme.PixelSection, color = AppTheme.extra.muted)
        Text("${section.projects.size}", style = dev.visualpakku.desktop.theme.PixelSection, color = AppTheme.extra.subtle)
        section.hint?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle) }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ProjectCard(
    project: ProjectEntry,
    details: PackDetails,
    update: AvailableUpdate?,
    busy: Boolean,
    actions: ProjectActions,
    meta: ProjectMeta?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    pending: dev.visualpakku.desktop.state.Pending = dev.visualpakku.desktop.state.Pending(),
    /** Epoch seconds added; -1 = not in git history yet; null = don't show. */
    addedAt: Long? = null,
    source: dev.visualpakku.core.resync.ResyncFinding? = null,
    instance: InstanceColumn? = null,
) {
    // A flat row: one line in the normal case, a second only for something to act on.
    val willRemove = project.id in pending.removed
    val willUpdate = project.id in pending.updating
    val pendingSide = pending.sides[project.id]
    val pendingPin = pending.pins[project.id]
    val problem = project.id in pending.problemIds && !willRemove
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val extra = AppTheme.extra
    val bg by androidx.compose.animation.animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
            hovered -> extra.cardHover
            else -> Color.Transparent
        },
        androidx.compose.animation.core.tween(Motion.SHORT),
    )
    // one marker for a staged change, in the gutter
    val (glyph, glyphColor) = when {
        willRemove -> "−" to MaterialTheme.colorScheme.error
        pendingSide != null || willUpdate || pendingPin != null -> "~" to extra.pending
        else -> "" to Color.Transparent
    }

    var menu by remember { mutableStateOf(false) }
    var menuX by remember { mutableStateOf(0.dp) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().morphSource().clip(androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.md)).background(bg)
                .hoverable(interaction)
                // right click: the project's menu, where the pointer is
                .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press) { e ->
                    if (e.buttons.isSecondaryPressed) {
                        menuX = with(density) { e.changes.first().position.x.toDp() }
                        menu = true
                    }
                }
                .clickable(interactionSource = interaction, indication = null) { (actions.onOpenPage ?: actions.onSelect)(project) }
                .alpha(if (busy) 0.6f else if (willRemove) 0.55f else 1f)
                .padding(start = 4.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(glyph, color = glyphColor, fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
            ProjectIcon(meta?.iconUrl, project.name, size = 36.dp, corner = dev.visualpakku.desktop.theme.Radii.md)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (willRemove) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f, fill = false))
                    Text(meta?.versionNumber ?: project.fileName ?: "", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                    project.releaseType?.takeIf { it != "release" }?.let { Pill(it, extra.muted) }
                    if (project.kind != ProjectKind.MOD) Text(kindLabel(project.kind), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    if (project.isLocal) Text(tr("local file", "lokale Datei"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    else if (details.summary.targets.size == 1) project.slugs.keys.firstOrNull()?.takeIf { it !in details.summary.targets }?.let { p ->
                        WithTooltip(tr("From ${p.displayName}", "Von ${p.displayName}")) { PixelIcon(PixelIcons.of(p), 12.dp, color = extra.muted) }
                    }
                    if (project.pinned && actions.onPin == null) WithTooltip(tr("Version pinned: skipped by updates", "Version festgehalten: wird bei Updates übersprungen")) { AppIcon(Icons.Pin, extra.muted, 12.dp) }
                    // only what differs from the usual: a side other than both, a state in the launcher
                    SideText(project, busy || willRemove, actions, pendingSide, showDefault = hovered)
                    if (instance != null) InstanceState(instance, instance.stateOf(project), willRemove)
                    addedAt?.let {
                        Text(
                            if (it < 0) tr("new", "neu")
                            else java.time.format.DateTimeFormatter.ofPattern(tr("MMM d, yyyy", "d. MMM yyyy"))
                                .withLocale(java.util.Locale.forLanguageTag(dev.visualpakku.desktop.i18n.I18n.language.code))
                                .format(java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault())),
                            style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1,
                        )
                    }
                }
                // second line only when there's something to act on
                if (source != null) SourceSuggestion(source, linking = project.id in pending.linking) { actions.onLinkSource(source) }
                if (update != null && !willUpdate) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("↑ ${update.newFile ?: "new version"}", "↑ ${update.newFile ?: "neue Version"}"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    UpdateFit(project.id)
                }
                if (project.blockedOnCurseForge && project.requiresManualDownload) Text(
                    tr("CurseForge blocks third-party downloads: download it by hand", "CurseForge sperrt Downloads durch Drittanbieter: bitte manuell laden"),
                    style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            if (problem) WithTooltip(tr("Your planned changes cause a problem here.", "Deine geplanten Änderungen verursachen hier ein Problem.")) {
                AppIcon(Icons.TriangleAlert, extra.warning, 14.dp)
            }
            Spacer(Modifier.width(8.dp))
            // fixed slots, so rows stay aligned
            Box(Modifier.width(LocalUpdateSlot.current), contentAlignment = Alignment.CenterEnd) {
                if (update != null && !willUpdate && !willRemove) WithTooltip(tr("Update to ${update.newFile ?: "the new version"}", "Auf ${update.newFile ?: "die neue Version"} aktualisieren")) {
                    BlockButton(variant = BlockVariant.Secondary, enabled = !busy, onClick = { actions.onUpdate(project) }) { IconLabel(Icons.ArrowUp, tr("Update", "Aktualisieren")) }
                }
            }
            Spacer(Modifier.width(4.dp))
            actions.onPin?.let { pin ->
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    // a planned pin / unpin shows as if done, in the pending colour
                    val planned = pending.pins[project.id]
                    val pinned = planned ?: project.pinned
                    if (!willRemove) {
                        if (pinned) IconAction(Icons.Pin, tr("Version pinned: skipped by updates. Click to unpin.",
                            "Version festgehalten: wird bei Updates übersprungen. Klicken zum Lösen."), if (planned != null) extra.pending else extra.warning) { pin(project, false) }
                        else IconAction(Icons.Pin, tr("Pin this version: updates skip it", "Diese Version festhalten: Updates überspringen sie"),
                            if (hovered) extra.muted else extra.subtle.copy(alpha = 0.6f)) { pin(project, true) }
                    }
                }
            }
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (willRemove) IconAction(Icons.Undo2, tr("Keep (undo removal)", "Behalten (Entfernen rückgängig)"), extra.pending) { actions.onRemove(project) }
                else if (!busy) IconAction(Icons.Trash2, tr("Remove", "Entfernen"), if (hovered) MaterialTheme.colorScheme.error else extra.subtle) { actions.onRemove(project) }
            }
        }
        // rows are told apart by spacing and hover, not lines
        Spacer(Modifier.height(2.dp))
    }
    ProjectMenu(project, menu, menuX, actions) { menu = false }
    }
}

/** Right click on a project: open its page, edit its settings, find or link it on a platform, remove it. */
@Composable
private fun ProjectMenu(project: ProjectEntry, open: Boolean, x: androidx.compose.ui.unit.Dp, actions: ProjectActions, onDismiss: () -> Unit) {
    androidx.compose.material3.DropdownMenu(open, onDismiss, offset = androidx.compose.ui.unit.DpOffset(x, 0.dp)) {
        @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
            androidx.compose.material3.DropdownMenuItem(text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) }, onClick = { onDismiss(); onClick() })
        val platforms = project.slugs.keys
        if (dev.visualpakku.core.model.Platform.MODRINTH in platforms || dev.visualpakku.core.model.Platform.CURSEFORGE in platforms)
            item(Icons.ExternalLink, tr("Open page", "Seite öffnen")) { actions.onOpenPage?.invoke(project) }
        item(Icons.Settings, tr("Edit…", "Bearbeiten…")) { actions.onEdit(project) }
        actions.onShowInGraph?.let { show -> item(Icons.Link2, tr("Show in dependency graph", "Im Abhängigkeitsgraph zeigen")) { show(project) } }
        actions.onEditConfig?.takeIf { actions.hasConfig(project) }?.let { edit -> item(Icons.Settings, tr("Edit config", "Config bearbeiten")) { edit(project) } }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (dev.visualpakku.core.model.Platform.MODRINTH !in platforms) {
            item(Icons.Search, tr("Find on Modrinth", "Auf Modrinth suchen")) { actions.onFindOnModrinth(project) }
            item(Icons.Link2, tr("Link to a Modrinth project…", "Mit Modrinth-Projekt verknüpfen…")) { actions.onLinkTo(project, dev.visualpakku.core.model.Platform.MODRINTH) }
        }
        if (dev.visualpakku.core.model.Platform.CURSEFORGE !in platforms) {
            item(Icons.Search, tr("Find on CurseForge", "Auf CurseForge suchen")) { actions.onFindOnCurseForge(project) }
            item(Icons.Link2, tr("Link to a CurseForge project…", "Mit CurseForge-Projekt verknüpfen…")) { actions.onLinkTo(project, dev.visualpakku.core.model.Platform.CURSEFORGE) }
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        item(Icons.Trash2, tr("Remove", "Entfernen"), MaterialTheme.colorScheme.error) { actions.onRemove(project) }
    }
}

/** Column widths shrink on narrow windows, so names keep their room. */
private class ListColumns(val instance: androidx.compose.ui.unit.Dp, val side: androidx.compose.ui.unit.Dp, val update: androidx.compose.ui.unit.Dp)
private val LocalListColumns = androidx.compose.runtime.compositionLocalOf { ListColumns(168.dp, 132.dp, 136.dp) }
private val InstanceColumnWidth: androidx.compose.ui.unit.Dp @Composable get() = LocalListColumns.current.instance
private val SideColumnWidth: androidx.compose.ui.unit.Dp @Composable get() = LocalListColumns.current.side
/** Room for the "Update" button, so rows stay aligned with and without one. */
private val UpdateSlotWide = 136.dp
private val LocalUpdateSlot = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** Whether the available updates fit the mods around them (from the pack's view model). */
val LocalCompat = androidx.compose.runtime.compositionLocalOf<dev.visualpakku.desktop.state.CompatState> { dev.visualpakku.desktop.state.CompatState.Idle }

/** Opens the update manager with these updates selected. */
val LocalOpenUpdates = androidx.compose.runtime.compositionLocalOf<(Set<String>) -> Unit> { {} }

/** Under an update: a red tag when it breaks other mods, amber when updating another mod with it fixes that. */
@Composable
private fun UpdateFit(projectId: String) {
    val report = (LocalCompat.current as? dev.visualpakku.desktop.state.CompatState.Ready)?.report ?: return
    val issues = report.perUpdate[projectId] ?: return
    val extra = AppTheme.extra
    val together = issues.all { it.fixedByAlsoUpdating != null }
    val text = when {
        together -> {
            val others = issues.map { i -> if (i.fixedByAlsoUpdating == i.dependentProject) i.dependentName else i.providerName ?: i.modId }.distinct().joinToString()
            tr("Update together with $others", "Zusammen mit $others aktualisieren")
        }
        issues.size == 1 && issues[0].dependentProject == projectId -> tr("Needs ${issues[0].providerName ?: issues[0].modId} ${describeRange(issues[0].range)}", "Braucht ${issues[0].providerName ?: issues[0].modId} ${describeRange(issues[0].range)}")
        issues.size == 1 -> tr("Breaks ${issues[0].dependentName}", "Bricht ${issues[0].dependentName}")
        else -> dev.visualpakku.desktop.i18n.trn(issues.size, "Breaks 1 mod", "Breaks ${issues.size} mods", "Bricht 1 Mod", "Bricht ${issues.size} Mods")
    }
    val open = LocalOpenUpdates.current
    // one click to the update manager, with the update that fixes it already selected
    val pick = setOf(projectId) + issues.mapNotNull { it.fixedByAlsoUpdating }
    WithTooltip(issues.joinToString("\n") { describeIssue(it, setOf(projectId)) }) {
        Box(Modifier.clip(MaterialTheme.shapes.extraSmall).pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand).clickable { open(pick) }) {
            Pill(text, if (together) extra.warning else MaterialTheme.colorScheme.error)
        }
    }
}

/** "Name … | In GDLauncher | Side" above a linked pack's list. */
@Composable
private fun ColumnHeader(instance: InstanceColumn?) {
    // a header strip of its own: darker band, hard bottom edge, caps labels, so it never reads as a row
    val extra = AppTheme.extra
    val style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp, fontWeight = FontWeight.SemiBold)
    val color = extra.muted
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).height(30.dp).slot()
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("NAME", "NAME"), style = style, color = color, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(LocalUpdateSlot.current + 36.dp))
    }
}

/** How this pack file looks in the linked instance: installed, not installed, other version, … */
@Composable
private fun InstanceState(instance: InstanceColumn, kind: dev.visualpakku.core.sync.ChangeKind?, willRemove: Boolean) {
    val extra = AppTheme.extra
    Box(contentAlignment = Alignment.CenterStart) {
        if (instance.states == null) return@Box
        val (text, color, tip) = when (kind) {
            // installed is the normal case: say nothing
            dev.visualpakku.core.sync.ChangeKind.UNCHANGED -> return@Box
            dev.visualpakku.core.sync.ChangeKind.NEW -> Triple(tr("Not installed", "Nicht installiert"), extra.muted, tr("Update the instance to install it.", "Aktualisiere die Instanz, um ihn zu installieren."))
            dev.visualpakku.core.sync.ChangeKind.UPDATED -> Triple(tr("Other version", "Andere Version"), extra.muted, tr("The instance has another version; updating the instance replaces it.", "Die Instanz hat eine andere Version; beim Aktualisieren wird sie ersetzt."))
            dev.visualpakku.core.sync.ChangeKind.CONFLICT -> Triple(tr("Changed in the launcher", "Im Launcher geändert"), extra.warning, tr("Changed in the instance by hand. Only replaced if you pick it when updating.", "In der Instanz von Hand geändert. Wird nur ersetzt, wenn du es beim Aktualisieren auswählst."))
            dev.visualpakku.core.sync.ChangeKind.MANUAL -> Triple(tr("Download by hand", "Manuell laden"), extra.warning, tr("CurseForge blocks third-party downloads for this one.", "CurseForge sperrt Downloads durch Drittanbieter für diesen."))
            else -> Triple("–", extra.subtle, null)
        }
        val content = @Composable {
            // a tag that says it's about the launcher: "GDLauncher: not installed"
            Box(Modifier.clip(MaterialTheme.shapes.extraSmall).then(if (kind == dev.visualpakku.core.sync.ChangeKind.NEW || kind == dev.visualpakku.core.sync.ChangeKind.UPDATED)
                Modifier.clickable(onClick = instance.onUpdate) else Modifier)) {
                Pill("${instance.launcher}: " + text.replaceFirstChar { it.lowercase() }, color)
            }
        }
        if (tip != null) WithTooltip(tip) { content() } else content()
    }
}

/** A file in the instance that the pack doesn't have (or no longer has). */
@Composable
private fun LauncherOnlyRow(path: String, removed: Boolean, instance: InstanceColumn) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().background(if (hovered) extra.cardHover else Color.Transparent).hoverable(interaction)
                .padding(start = 4.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (removed) "−" else "+", color = if (removed) MaterialTheme.colorScheme.error else extra.warning, fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
            Box(Modifier.size(32.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(extra.card), contentAlignment = Alignment.Center) {
                AppIcon(Icons.Package, extra.subtle, 16.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(path.substringAfterLast('/'), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = extra.muted)
            }
            Spacer(Modifier.width(18.dp))
            Box(Modifier.width(InstanceColumnWidth), contentAlignment = Alignment.CenterStart) {
                val dupe = instance.duplicateOf[path]
                when {
                    removed -> Text(tr("Removed from the pack", "Aus dem Pack entfernt"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1)
                    dupe != null -> WithTooltip(tr("Another file in the instance contains the same mod ($dupe). Two copies usually crash the game: remove one.",
                        "Eine andere Datei in der Instanz enthält denselben Mod ($dupe). Zwei Kopien bringen das Spiel meist zum Absturz: entferne eine.")) {
                        Text(tr("Installed twice", "Doppelt installiert"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1,
                            modifier = Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(onClick = instance.onFixDuplicates))
                    }
                    else -> Text(tr("Not in the pack", "Nicht im Pack"), style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 1)
                }
            }
            Box(Modifier.width(SideColumnWidth), contentAlignment = Alignment.CenterEnd) {
                val isDupe = !removed && path in instance.duplicateOf
                Text(when { removed -> tr("Delete on update", "Beim Aktualisieren löschen"); isDupe -> tr("Pick one…", "Eine wählen…"); else -> tr("Add or remove…", "Übernehmen oder löschen…") },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                    modifier = Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(onClick = when { removed -> instance.onUpdate; isDupe -> instance.onFixDuplicates; else -> instance.onReview }).padding(horizontal = 6.dp, vertical = 4.dp))
            }
            Spacer(Modifier.width(LocalUpdateSlot.current + 36.dp))
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    }
}

/** Side as quiet colored text; a click opens the three choices. Staged: "Client → Both". */
@Composable
private fun SideText(project: ProjectEntry, busy: Boolean, actions: ProjectActions, pendingSide: Side?, showDefault: Boolean = true) {
    val extra = AppTheme.extra
    val sideMatters = project.kind == ProjectKind.MOD || project.kind == ProjectKind.DATA_PACK
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(MaterialTheme.shapes.small)
                .then(if (sideMatters && !busy) Modifier.clickable { open = true } else Modifier)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!sideMatters) Unit
            else {
                if (project.side == null) WithTooltip(tr("The platform declares no side; Pakku treats that as both.", "Die Plattform gibt keine Seite an; Pakku behandelt das als beide.")) {
                    AppIcon(Icons.CircleHelp, extra.warning, 12.dp)
                }
                val now = project.side ?: Side.BOTH
                if (pendingSide != null && pendingSide != now) {
                    Text(sideLabel(now), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    Text("→", style = MaterialTheme.typography.bodySmall, color = extra.pending)
                    Text(sideLabel(pendingSide), style = MaterialTheme.typography.bodySmall, color = sideColor(pendingSide), fontWeight = FontWeight.SemiBold)
                // "both" is the default: only shown while pointing at the row (to change it)
                } else if (now != Side.BOTH || project.side == null || showDefault) Pill(sideLabel(now), extra.muted)
            }
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            Side.entries.forEach { side ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(sideLabel(side), color = sideColor(side)) },
                    trailingIcon = { if ((pendingSide ?: project.side) == side) AppIcon(Icons.Check, size = 14.dp) },
                    onClick = { open = false; actions.onSideChange(project, side) },
                )
            }
        }
    }
}

/** Compact platform marker; full name in the tooltip. */
@Composable
private fun SideControl(project: ProjectEntry, busy: Boolean, actions: ProjectActions, pendingSide: Side? = null) {
    val sideMatters = project.kind == ProjectKind.MOD || project.kind == ProjectKind.DATA_PACK
    if (!sideMatters) {
        Pill("Client", AppTheme.extra.sideClient)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (project.side == null) {
            WithTooltip(tr("The platform declares no side. Pakku treats that as \"both\", so it ends up in the server pack.",
                "Die Plattform gibt keine Seite an. Pakku behandelt das wie „Beide“, im Server-Pack ist der Mod also enthalten.")) {
                AppIcon(Icons.CircleHelp, AppTheme.extra.warning, 16.dp)
            }
        }
        Segmented(
            Side.entries, pendingSide ?: project.side, ::sideLabel,
            onSelect = { actions.onSideChange(project, it) },
            enabled = { !busy },
            color = { sideColor(it) },
            compact = true,
        )
    }
}

private fun dependencyLine(project: ProjectEntry, details: PackDetails): String? {
    if (project.dependentIds.isEmpty()) return null
    val names = project.dependentIds.mapNotNull { details.projectById(it)?.name }.sorted()
    return tr("Needed by ", "Gebraucht von ") + names.joinToString(", ")
}

fun kindLabel(kind: ProjectKind): String = when (kind) {
    ProjectKind.MOD -> tr("Mod", "Mod")
    ProjectKind.RESOURCE_PACK -> tr("Resource pack", "Resource Pack")
    ProjectKind.DATA_PACK -> tr("Data pack", "Data Pack")
    ProjectKind.SHADER -> tr("Shader", "Shader")
    ProjectKind.WORLD -> tr("World", "Welt")
    ProjectKind.MODPACK -> tr("Modpack", "Modpack")
}

/** "↳ Found on CurseForge: AE2 MEGA Things  [Link]" under a card. */
@Composable
private fun SourceSuggestion(f: dev.visualpakku.core.resync.ResyncFinding, linking: Boolean, onLink: () -> Unit) {
    val extra = AppTheme.extra
    val platform = when (f) {
        is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform -> f.platforms.sortedBy { it.ordinal }.first()
        is dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform -> f.platform
    }
    val color = originColor(dev.visualpakku.core.model.Origin.of(platform))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PixelIcon(PixelIcons.of(platform), 12.dp, color = color)
        Text(
            when (f) {
                is dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform -> tr("Found on ${platform.displayName}: ${f.name}", "Auf ${platform.displayName} gefunden: ${f.name}")
                is dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform -> tr("Also on ${platform.displayName}", "Auch auf ${platform.displayName}")
            },
            style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (linking) Pill(tr("will be linked", "wird verknüpft"), extra.pending, filled = true)
        else androidx.compose.material3.TextButton(onClick = onLink, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(22.dp)) {
            Text(tr("Link", "Verknüpfen"), style = MaterialTheme.typography.labelMedium)
        }
    }
}
