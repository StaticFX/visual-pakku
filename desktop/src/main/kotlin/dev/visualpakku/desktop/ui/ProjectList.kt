package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
)

private data class Section(val title: String, val hint: String?, val projects: List<ProjectEntry>)

/**
 * Projects grouped into: what the user picked, what came in as a dependency, and local files.
 * "Dependency" = something else in the pack requires it.
 */
private fun sections(projects: List<ProjectEntry>): List<Section> {
    val local = projects.filter { it.isLocal }
    val deps = projects.filter { !it.isLocal && it.dependentIds.isNotEmpty() }
    val main = projects - local.toSet() - deps.toSet()
    return listOf(
        Section(tr("Added", "Hinzugefügt"), null, main),
        Section(tr("Dependencies", "Abhängigkeiten"), tr("Needed by other projects in the pack", "Werden von anderen Projekten im Pack gebraucht"), deps),
        Section(tr("Local files", "Lokale Dateien"), tr("Added manually, e.g. from CurseForge", "Manuell hinzugefügt, z. B. von CurseForge"), local),
    ).filter { it.projects.isNotEmpty() }
}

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
) {
    if (projects.isEmpty()) {
        CenteredMessage(emptyText, icon = Icons.Package)
        return
    }
    val grouped = sections(projects)
    LazyColumn(
        contentPadding = PaddingValues(bottom = 80.dp),
    ) {
        grouped.forEachIndexed { index, section ->
            if (grouped.size > 1 || index > 0) item(key = "section:${section.title}") {
                Box(Modifier.animateItem()) { SectionHeader(section, first = index == 0) }
            }
            items(section.projects, key = { it.id }) {
                ProjectCard(it, details, updates[it.id], it.id in busy, actions, meta[it.id], Modifier.animateItem(), it.id == selected, pending,
                    addedAt = addedDates?.let { d -> d[it.id] ?: -1L }, source = sources[it.id])
            }
        }
    }
}

@Composable
private fun SectionHeader(section: Section, first: Boolean) {
    Row(
        Modifier.padding(top = if (first) 0.dp else 14.dp, bottom = 2.dp, start = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(section.title.uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted)
        Text("${section.projects.size}", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
        section.hint?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle) }
    }
}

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

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().background(bg)
                .hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null) { actions.onSelect(project) }
                .alpha(if (busy) 0.6f else if (willRemove) 0.55f else 1f)
                .padding(start = 4.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(glyph, color = glyphColor, fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
            ProjectIcon(meta?.iconUrl, project.name, size = 32.dp, corner = 8.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (willRemove) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f, fill = false))
                    Text(meta?.versionNumber ?: project.fileName ?: "", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                    project.releaseType?.takeIf { it != "release" }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.warning) }
                    if (project.kind != ProjectKind.MOD) Text(kindLabel(project.kind), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    if (project.isLocal) Text(tr("local file", "lokale Datei"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    else if (details.summary.targets.size == 1) project.slugs.keys.firstOrNull()?.takeIf { it !in details.summary.targets }?.let { p ->
                        WithTooltip(tr("From ${p.displayName}", "Von ${p.displayName}")) { PixelIcon(PixelIcons.of(p), 12.dp, color = extra.muted) }
                    }
                    if (project.pinned) WithTooltip(tr("Version pinned: skipped by updates", "Version festgehalten: wird bei Updates übersprungen")) { AppIcon(Icons.Pin, extra.muted, 12.dp) }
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
                if (update != null && !willUpdate) Text(
                    tr("↑ ${update.newFile ?: "new version"}", "↑ ${update.newFile ?: "neue Version"}"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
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
            SideText(project, busy || willRemove, actions, pendingSide)
            // fixed slots, so rows stay aligned
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (update != null && !willUpdate && !willRemove) IconAction(Icons.ArrowUp, tr("Update", "Aktualisieren"), MaterialTheme.colorScheme.secondary, enabled = !busy) { actions.onUpdate(project) }
            }
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                if (willRemove) IconAction(Icons.Undo2, tr("Keep (undo removal)", "Behalten (Entfernen rückgängig)"), extra.pending) { actions.onRemove(project) }
                else if (hovered && !busy) IconAction(Icons.Trash2, tr("Remove", "Entfernen"), extra.muted) { actions.onRemove(project) }
            }
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    }
}

/** Side as quiet colored text; a click opens the three choices. Staged: "Client → Both". */
@Composable
private fun SideText(project: ProjectEntry, busy: Boolean, actions: ProjectActions, pendingSide: Side?) {
    val extra = AppTheme.extra
    val sideMatters = project.kind == ProjectKind.MOD || project.kind == ProjectKind.DATA_PACK
    var open by remember { mutableStateOf(false) }
    Box(Modifier.width(132.dp), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier.clip(MaterialTheme.shapes.small)
                .then(if (sideMatters && !busy) Modifier.clickable { open = true } else Modifier)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!sideMatters) Text("Client", style = MaterialTheme.typography.bodySmall, color = extra.sideClient)
            else {
                if (project.side == null) WithTooltip(tr("The platform declares no side; Pakku treats that as both.", "Die Plattform gibt keine Seite an; Pakku behandelt das als beide.")) {
                    AppIcon(Icons.CircleHelp, extra.warning, 12.dp)
                }
                val now = project.side ?: Side.BOTH
                if (pendingSide != null && pendingSide != now) {
                    Text(sideLabel(now), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    Text("→", style = MaterialTheme.typography.bodySmall, color = extra.pending)
                    Text(sideLabel(pendingSide), style = MaterialTheme.typography.bodySmall, color = sideColor(pendingSide), fontWeight = FontWeight.SemiBold)
                } else Text(sideLabel(now), style = MaterialTheme.typography.bodySmall, color = sideColor(now))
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
