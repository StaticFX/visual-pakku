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
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
    val willRemove = project.id in pending.removed
    val willUpdate = project.id in pending.updating
    val pendingSide = pending.sides[project.id]
    val pendingPin = pending.pins[project.id]
    val isPending = pending.isPending(project.id)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val extra = AppTheme.extra
    val actionsAlpha by animateFloatAsState(if (hovered && !busy) 1f else 0f)
    val bg by androidx.compose.animation.animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            hovered -> extra.cardHover
            else -> extra.card
        },
        androidx.compose.animation.core.tween(Motion.SHORT),
    )

    val pendingColor = AppTheme.extra.pending
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(bg)
            // A gold edge marks projects with staged (not yet applied) changes.
            .drawBehind { if (isPending) drawRect(pendingColor, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }
            .alpha(if (willRemove) 0.55f else 1f)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null) { actions.onSelect(project) }
            .alpha(if (busy) 0.6f else 1f)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(meta?.iconUrl, project.name, size = 42.dp, corner = 11.dp)
        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (willRemove) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                when {
                    project.id in pending.problemIds && !willRemove -> WithTooltip(tr("Your staged changes cause a problem here. See Changes.", "Deine vorgemerkten Änderungen verursachen hier ein Problem. Siehe Änderungen.")) {
                        Pill(tr("⚠ problem", "⚠ Problem"), extra.warning, filled = true)
                    }
                    willRemove -> Pill(tr("will be removed", "wird entfernt"), extra.pending, filled = true)
                    willUpdate -> Pill(tr("will update", "wird aktualisiert"), extra.pending, filled = true)
                    pendingSide != null -> Pill(tr("Side → ${sideLabel(pendingSide)}", "Wird: ${sideLabel(pendingSide)}"), extra.pending, filled = true)
                    pendingPin != null -> Pill(if (pendingPin) tr("will be pinned", "wird festgehalten") else tr("will be unpinned", "wird freigegeben"), extra.pending, filled = true)
                }
                if (project.kind != ProjectKind.MOD) Pill(kindLabel(project.kind), extra.muted)
                project.releaseType?.takeIf { it != "release" }?.let { Pill(it, extra.warning) }
                if (project.pinned) WithTooltip(tr("Version pinned: skipped by updates", "Version festgehalten: wird bei Updates übersprungen")) { AppIcon(Icons.Pin, extra.muted, 13.dp) }
                OriginBadges(dev.visualpakku.core.model.Origin.of(project))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                meta?.versionNumber?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                }
                Text(
                    project.fileName ?: tr("No file", "Keine Datei"),
                    style = MaterialTheme.typography.bodySmall, color = if (meta?.versionNumber != null) extra.subtle else extra.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                addedAt?.let {
                    Text(
                        if (it < 0) tr("· not committed yet", "· noch nicht committet")
                        else "· " + tr("added ", "hinzugefügt ") + java.time.format.DateTimeFormatter.ofPattern(tr("MMM d, yyyy", "d. MMM yyyy"))
                            .withLocale(java.util.Locale.forLanguageTag(dev.visualpakku.desktop.i18n.I18n.language.code))
                            .format(java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault())),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1,
                    )
                }
            }
            if (source != null) SourceSuggestion(source, linking = project.id in pending.linking) { actions.onLinkSource(source) }
            if (update != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(Icons.ArrowUp, MaterialTheme.colorScheme.secondary, 13.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        update.newFile ?: tr("New version", "Neue Version"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            dependencyLine(project, details)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (project.blockedOnCurseForge) {
                WarningText(
                    if (project.requiresManualDownload)
                        tr("CurseForge doesn't allow third-party downloads. Download the file manually and add it as a local file.",
                            "CurseForge erlaubt keinen Download durch Drittanbieter. Datei manuell laden und als lokale Datei hinzufügen.")
                    else tr("Blocked on CurseForge, downloaded from another platform instead.", "Auf CurseForge gesperrt, wird von einer anderen Plattform geladen."),
                    color = if (project.requiresManualDownload) extra.warning else extra.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))
        SideControl(project, busy || willRemove, actions, pendingSide)
        Spacer(Modifier.width(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Fixed slot so cards with and without an update stay aligned.
            Box(Modifier.size(32.dp)) {
                if (update != null && !willUpdate && !willRemove) {
                    IconAction(Icons.ArrowUp, tr("Update", "Aktualisieren"), MaterialTheme.colorScheme.secondary, enabled = !busy) { actions.onUpdate(project) }
                }
            }
            // Removal only shows on hover to keep the list calm; space is reserved so nothing jumps.
            if (willRemove) {
                IconAction(Icons.Undo2, tr("Keep (undo removal)", "Behalten (Entfernen rückgängig)"), extra.pending) { actions.onRemove(project) }
            } else Box(Modifier.alpha(actionsAlpha)) {
                IconAction(Icons.Trash2, tr("Remove", "Entfernen"), extra.muted, enabled = hovered && !busy) { actions.onRemove(project) }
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
