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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.curseforge.CurseForgeBrowse
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.desktop.i18n.I18n
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.CompatState
import dev.visualpakku.desktop.state.Pending
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.theme.Radii
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Callbacks for actions on a single project card. */
class ProjectActions(
    val onSideChange: (ProjectEntry, Side) -> Unit,
    val onRemove: (ProjectEntry) -> Unit,
    val onUpdate: (ProjectEntry) -> Unit,
    val onSelect: (ProjectEntry) -> Unit = {},
    /** Stage "link this local file / project to the platform source that was found". */
    val onLinkSource: (ResyncFinding) -> Unit = {},
    /** Left click: the project's page (Modrinth in the app, CurseForge in the browser). */
    val onOpenPage: ((ProjectEntry) -> Unit)? = null,
    /** Right click menu. */
    val onEdit: (ProjectEntry) -> Unit = {},
    /** "Link to existing source…": the user names the Modrinth / CurseForge project. */
    val onLinkTo: (ProjectEntry) -> Unit = {},
    /** "Find on external sources": look the mod up on Modrinth and CurseForge. */
    val onFindSources: (ProjectEntry) -> Unit = {},
    /** Pin (true) or unpin the version: pinned mods are skipped by updates. */
    val onPin: ((ProjectEntry, Boolean) -> Unit)? = null,
    /** Opens the Dependencies tab focused on this project; null hides the menu item. */
    val onShowInGraph: ((ProjectEntry) -> Unit)? = null,
    /** Opens the Configs tab on this project's config file; shown when [hasConfig]. */
    val onEditConfig: ((ProjectEntry) -> Unit)? = null,
    val hasConfig: (ProjectEntry) -> Boolean = { false },
    /** "Change version…": pick another file of the mod; null hides the menu item. */
    val onChooseVersion: ((ProjectEntry) -> Unit)? = null,
) {
    /** The same actions plus the ones the pack screen adds: the graph and the config editor. */
    fun extended(showInGraph: (ProjectEntry) -> Unit, editConfig: (ProjectEntry) -> Unit, hasConfig: (ProjectEntry) -> Boolean) =
        ProjectActions(onSideChange, onRemove, onUpdate, onSelect, onLinkSource, onOpenPage, onEdit,
            onLinkTo, onFindSources, onPin, showInGraph, editConfig, hasConfig, onChooseVersion)
}

/**
 * The launcher side of the list: how each pack file looks in the linked instance, and what the
 * instance has that the pack doesn't. [states] null while comparing.
 */
class InstanceColumn(
    val launcher: String,
    val states: Map<String, ChangeKind>?,
    val extra: List<String>,
    val removed: List<String>,
    val onReview: () -> Unit,
    val onUpdate: () -> Unit,
    /** Files in the instance that are a second copy of a mod: path -> mod id. */
    val duplicateOf: Map<String, String> = emptyMap(),
    val onFixDuplicates: () -> Unit = {},
) {
    fun stateOf(p: ProjectEntry): ChangeKind? =
        states?.let { it[p.id] ?: p.fileName?.let { f -> it["file:$f"] } }
}

/** [fromBase]: the section of what came from the modpack the pack is based on (drawn in its colour). */
private data class Section(val title: String, val projects: List<ProjectEntry>, val fromBase: Boolean = false)

/**
 * Projects grouped into: what the user picked, what came in as a dependency, and local files.
 * "Dependency" = something else in the pack requires it.
 */
private fun sections(projects: List<ProjectEntry>, withUpdate: Set<String> = emptySet(), base: BaseView? = null): List<Section> {
    // after a check, mods with an update come first in their own section
    val updating = projects.filter { it.id in withUpdate }
    // a pack based on a modpack: the user's own things first, then everything from the modpack
    val fromBase = base?.let { b -> (projects - updating.toSet()).filter { it.id in b.entryIds } }.orEmpty()
    val rest = projects - updating.toSet() - fromBase.toSet()
    val local = rest.filter { it.isLocal }
    val deps = rest.filter { !it.isLocal && it.dependentIds.isNotEmpty() }
    val main = rest - local.toSet() - deps.toSet()
    return listOf(
        Section(tr("Updates available", "Updates verfügbar"), updating),
        Section(if (base != null) tr("Added by you", "Von dir hinzugefügt") else tr("Added", "Hinzugefügt"), main),
        Section(tr("Dependencies", "Abhängigkeiten"), deps),
        Section(tr("Local files", "Lokale Dateien"), local),
        Section(tr("From ${base?.name}", "Aus ${base?.name}"), fromBase, fromBase = true),
    ).filter { it.projects.isNotEmpty() }
}

@OptIn(ExperimentalFoundationApi::class)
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
    pending: Pending = Pending(),
    /** Shown on each card when sorting by date. */
    addedDates: Map<String, Long>? = null,
    /** Better sources found in the background, keyed by entry id. */
    sources: Map<String, ResyncFinding> = emptyMap(),
    /** The linked instance's side; null when the pack isn't linked. */
    instance: InstanceColumn? = null,
    /** Content above the list that scrolls with it (the pack header, tabs, toolbar). */
    header: (@Composable () -> Unit)? = null,
) {
    val empty = projects.isEmpty() && instance?.extra.isNullOrEmpty()
    if (empty && header == null) { CenteredMessage(emptyText, icon = Icons.Package); return }
    val base = LocalBase.current
    val grouped = sections(projects, projects.filter { updates[it.id] != null && it.id !in pending.updating }.map { it.id }.toSet(), base)
    // room for "Update" buttons only when some row has one
    BoxWithConstraints {
    val narrow = maxWidth < 860.dp
    val cols = if (narrow) ListColumns(124.dp, 64.dp, 112.dp) else ListColumns(168.dp, 132.dp, 136.dp)
    val slot = if (projects.any { updates[it.id] != null && it.id !in pending.updating }) cols.update else 0.dp
    CompositionLocalProvider(LocalUpdateSlot provides slot, LocalListColumns provides cols) {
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
        if (section.fromBase) BaseMark(12.dp)
        Text(section.title.uppercase(), style = PixelSection, color = if (section.fromBase) AppTheme.extra.base else AppTheme.extra.muted)
        Text("${section.projects.size}", style = PixelSection, color = AppTheme.extra.subtle)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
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
    pending: Pending = Pending(),
    /** Epoch seconds added; -1 = not in git history yet; null = don't show. */
    addedAt: Long? = null,
    source: ResyncFinding? = null,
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
    val bg by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
            hovered -> extra.cardHover
            else -> Color.Transparent
        },
        tween(Motion.SHORT),
    )
    // one marker for a staged change, in the gutter
    val (glyph, glyphColor) = when {
        willRemove -> "−" to MaterialTheme.colorScheme.error
        pendingSide != null || willUpdate || pendingPin != null -> "~" to extra.pending
        else -> "" to Color.Transparent
    }

    var menu by remember { mutableStateOf(false) }
    var menuX by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    Box(modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().morphSource().clip(RoundedCornerShape(Radii.md)).background(bg)
                .hoverable(interaction)
                // right click: the project's menu, where the pointer is
                .onPointerEvent(PointerEventType.Press) { e ->
                    if (e.buttons.isSecondaryPressed) {
                        menuX = with(density) { e.changes.first().position.x.toDp() }
                        menu = true
                    }
                }
                .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button) { (actions.onOpenPage ?: actions.onSelect)(project) }
                .alpha(if (busy) 0.6f else if (willRemove) 0.55f else 1f)
                .padding(start = 4.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // the gutter: a staged change, else the modpack's mark on what came from it
            val base = LocalBase.current
            if (glyph.isEmpty() && base != null && project.id in base.entryIds) Box(Modifier.width(16.dp)) {
                BaseMark(11.dp, tr("From ${base.name}", "Aus ${base.name}"))
            }
            else Text(glyph, color = glyphColor, fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
            // on/off in the linked instance (debugging): a switched-off mod is drawn faded
            val switchedOff = project.kind == ProjectKind.MOD && project.fileName?.let { LocalModSwitcher.current?.isOn(it) } == false
            if (project.kind == ProjectKind.MOD) ModRowSwitch(project.fileName)
            Box(Modifier.alpha(if (switchedOff) 0.45f else 1f)) { ProjectIcon(meta?.iconUrl, project.name, size = 36.dp, corner = Radii.md) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).alpha(if (switchedOff) 0.45f else 1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (willRemove) TextDecoration.LineThrough else null,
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
                    if (instance != null) InstanceState(instance, instance.stateOf(project), willRemove, project)
                    addedAt?.let {
                        Text(
                            if (it < 0) tr("new", "neu")
                            else DateTimeFormatter.ofPattern(tr("MMM d, yyyy", "d. MMM yyyy"))
                                .withLocale(Locale.forLanguageTag(I18n.language.code))
                                .format(Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault())),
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
                    tr("Its author doesn't allow downloads through other apps: download it by hand", "Der Autor erlaubt keine Downloads über andere Apps: bitte von Hand laden"),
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

/** Right click on a project: open its page, edit it, pin its version, find or link its source, remove it. */
@Composable
private fun ProjectMenu(project: ProjectEntry, open: Boolean, x: Dp, actions: ProjectActions, onDismiss: () -> Unit) {
    DropdownMenu(open, onDismiss, offset = DpOffset(x, 0.dp)) {
        @Composable fun item(icon: ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
            DropdownMenuItem(text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) }, onClick = { onDismiss(); onClick() })
        val platforms = project.slugs.keys
        if (Platform.MODRINTH in platforms || Platform.CURSEFORGE in platforms)
            item(Icons.ExternalLink, tr("Open page", "Seite öffnen")) { actions.onOpenPage?.invoke(project) }
        item(Icons.Settings, tr("Edit…", "Bearbeiten…")) { actions.onEdit(project) }
        actions.onShowInGraph?.let { show -> item(Icons.Link2, tr("Show in dependency graph", "Im Abhängigkeitsgraph zeigen")) { show(project) } }
        actions.onEditConfig?.takeIf { actions.hasConfig(project) }?.let { edit -> item(Icons.Settings, tr("Edit config", "Config bearbeiten")) { edit(project) } }
        actions.onChooseVersion?.takeIf { !project.isLocal }?.let { choose -> item(Icons.ArrowRightLeft, tr("Change version…", "Version ändern…")) { choose(project) } }
        actions.onPin?.takeIf { !project.isLocal }?.let { pin ->
            if (project.pinned) item(Icons.PinOff, tr("Unpin this version", "Version freigeben")) { pin(project, false) }
            else item(Icons.Pin, tr("Pin this version", "Diese Version festhalten")) { pin(project, true) }
        }
        // sources: only while the project is missing one of the two platforms
        if (Platform.MODRINTH !in platforms || Platform.CURSEFORGE !in platforms) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Search, tr("Find on external sources", "In externen Quellen suchen")) { actions.onFindSources(project) }
            item(Icons.Link2, tr("Link to existing source…", "Mit bestehender Quelle verknüpfen…")) { actions.onLinkTo(project) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        item(Icons.Trash2, tr("Remove", "Entfernen"), MaterialTheme.colorScheme.error) { actions.onRemove(project) }
    }
}

/** Column widths shrink on narrow windows, so names keep their room. */
private class ListColumns(val instance: Dp, val side: Dp, val update: Dp)
private val LocalListColumns = compositionLocalOf { ListColumns(168.dp, 132.dp, 136.dp) }
private val InstanceColumnWidth: Dp @Composable get() = LocalListColumns.current.instance
private val SideColumnWidth: Dp @Composable get() = LocalListColumns.current.side
/** Room for the "Update" button, so rows stay aligned with and without one. */
private val UpdateSlotWide = 136.dp
private val LocalUpdateSlot = compositionLocalOf { 0.dp }

/** Whether the available updates fit the mods around them (from the pack's view model). */
val LocalCompat = compositionLocalOf<CompatState> { CompatState.Idle }

/** Opens the update manager with these updates selected. */
val LocalOpenUpdates = compositionLocalOf<(Set<String>) -> Unit> { {} }

/** Under an update: a red tag when it breaks other mods, amber when updating another mod with it fixes that. */
@Composable
private fun UpdateFit(projectId: String) {
    val report = (LocalCompat.current as? CompatState.Ready)?.report ?: return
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
        else -> trn(issues.size, "Breaks 1 mod", "Breaks ${issues.size} mods", "Bricht 1 Mod", "Bricht ${issues.size} Mods")
    }
    val open = LocalOpenUpdates.current
    // one click to the update manager, with the update that fixes it already selected
    val pick = setOf(projectId) + issues.mapNotNull { it.fixedByAlsoUpdating }
    WithTooltip(issues.joinToString("\n") { describeIssue(it, setOf(projectId)) }) {
        Box(Modifier.clip(MaterialTheme.shapes.extraSmall).pointerHoverIcon(PointerIcon.Hand).clickable { open(pick) }) {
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
private fun InstanceState(instance: InstanceColumn, kind: ChangeKind?, willRemove: Boolean, project: ProjectEntry? = null) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    Box(contentAlignment = Alignment.CenterStart) {
        if (instance.states == null) return@Box
        val (text, color, tip) = when (kind) {
            // installed is the normal case: say nothing
            ChangeKind.UNCHANGED -> return@Box
            ChangeKind.NEW -> Triple(tr("Not installed", "Nicht installiert"), extra.muted, tr("Update the instance to install it.", "Aktualisiere die Instanz, um ihn zu installieren."))
            ChangeKind.UPDATED -> Triple(tr("Other version", "Andere Version"), extra.muted, tr("The instance has a different version. Updating the instance replaces it.", "Die Instanz hat eine andere Version. Beim Aktualisieren wird sie ersetzt."))
            ChangeKind.CONFLICT -> Triple(tr("Changed in the instance", "In der Instanz geändert"), extra.warning, tr("Changed by hand. Only replaced if you select it when updating.", "Von Hand geändert. Wird nur ersetzt, wenn du es beim Aktualisieren auswählst."))
            ChangeKind.MANUAL -> Triple(tr("Download by hand", "Manuell laden"), extra.warning, tr("Its author doesn't allow downloads through other apps.", "Der Autor erlaubt keine Downloads über andere Apps."))
            else -> Triple("–", extra.subtle, null)
        }
        // a CurseForge file to download by hand: the button takes you to its download page; the
        // instance update picks the file up from the Downloads folder
        val download = project?.takeIf { kind == ChangeKind.MANUAL }?.let { p -> dev.visualpakku.core.curseforge.ManualDownloads.forProject(p)?.pageUrl }
        if (download != null) {
            WithTooltip(tr("Its author doesn't allow downloads through other apps. Download it on CurseForge. When you update the instance, Visual Pakku takes it from your Downloads folder.",
                "Der Autor erlaubt keine Downloads über andere Apps. Lade sie auf CurseForge herunter. Beim Aktualisieren der Instanz holt Visual Pakku sie aus deinem Download-Ordner.")) {
                BlockButton(variant = BlockVariant.Secondary, onClick = { openUrl(download) }, modifier = Modifier.height(26.dp), horizontalPadding = 8.dp) {
                    PixelIcon(PixelIcons.CurseForge, 12.dp, color = extra.curseForge); Spacer(Modifier.width(6.dp))
                    Text(tr("Download", "Herunterladen"), style = MaterialTheme.typography.labelMedium)
                }
            }
            return@Box
        }
        val content = @Composable {
            // a tag that says it's about the launcher: "GDLauncher: not installed"
            Box(Modifier.clip(MaterialTheme.shapes.extraSmall).then(if (kind == ChangeKind.NEW || kind == ChangeKind.UPDATED)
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
            path.takeIf { !removed && it.startsWith("mods/") }?.substringAfterLast('/')?.removeSuffix(".disabled")?.takeIf { it.endsWith(".jar") }?.let { ModRowSwitch(it) }
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(Radii.sm)).background(extra.card), contentAlignment = Alignment.Center) {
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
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
                if (project.side == null) WithTooltip(tr("The mod page doesn't say client or server, so it also goes into the server pack.", "Die Mod-Seite sagt nicht, ob Client oder Server, deshalb kommt der Mod auch ins Server-Pack.")) {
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
        DropdownMenu(open, { open = false }) {
            Side.entries.forEach { side ->
                DropdownMenuItem(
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
            WithTooltip(tr("The mod page doesn't say client or server, so it also goes into the server pack.",
                "Die Mod-Seite sagt nicht, ob Client oder Server, deshalb kommt der Mod auch ins Server-Pack.")) {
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

/** "↳ Found on CurseForge: Example Mod  [Link]" under a card. */
@Composable
private fun SourceSuggestion(f: ResyncFinding, linking: Boolean, onLink: () -> Unit) {
    val extra = AppTheme.extra
    val platform = when (f) {
        is ResyncFinding.LocalFileOnPlatform -> f.platforms.sortedBy { it.ordinal }.first()
        is ResyncFinding.AlsoOnPlatform -> f.platform
    }
    val color = originColor(Origin.of(platform))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PixelIcon(PixelIcons.of(platform), 12.dp, color = color)
        Text(
            when (f) {
                is ResyncFinding.LocalFileOnPlatform ->
                    if (f.blocked) tr("On ${platform.displayName}: ${f.name} (download by hand)", "Auf ${platform.displayName}: ${f.name} (manueller Download)")
                    else if (f.byName) tr("Same mod on ${platform.displayName}: ${f.name}", "Derselbe Mod auf ${platform.displayName}: ${f.name}")
                    else tr("Found on ${platform.displayName}: ${f.name}", "Auf ${platform.displayName} gefunden: ${f.name}")
                is ResyncFinding.AlsoOnPlatform -> tr("Also on ${platform.displayName}", "Auch auf ${platform.displayName}")
            },
            style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (linking) Pill(tr("will be linked", "wird verknüpft"), extra.pending, filled = true)
        else TextButton(onClick = onLink, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(22.dp)) {
            Text(tr("Link", "Verknüpfen"), style = MaterialTheme.typography.labelMedium)
        }
    }
}
