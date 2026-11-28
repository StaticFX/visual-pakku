package dev.modmanager.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.modmanager.core.model.AvailableUpdate
import dev.modmanager.core.model.PackDetails
import dev.modmanager.core.model.ProjectEntry
import dev.modmanager.core.model.ProjectKind
import dev.modmanager.core.model.ProjectMeta
import dev.modmanager.core.model.Side
import dev.modmanager.desktop.theme.AppTheme

/** Callbacks for actions on a single project card. */
class ProjectActions(
    val onSideChange: (ProjectEntry, Side) -> Unit,
    val onRemove: (ProjectEntry) -> Unit,
    val onUpdate: (ProjectEntry) -> Unit,
)

@Composable
fun ProjectList(
    details: PackDetails,
    projects: List<ProjectEntry>,
    emptyText: String,
    updates: Map<String, AvailableUpdate>,
    busy: Set<String>,
    actions: ProjectActions,
    meta: Map<String, ProjectMeta> = emptyMap(),
) {
    if (projects.isEmpty()) {
        CenteredMessage(emptyText)
        return
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 80.dp),
    ) {
        items(projects, key = { it.id }) {
            ProjectCard(it, details, updates[it.id], it.id in busy, actions, meta[it.id])
        }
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
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val extra = AppTheme.extra

    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(if (hovered) extra.cardHover else extra.card)
            .hoverable(interaction)
            .alpha(if (busy) 0.6f else 1f)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(meta?.iconUrl, project.name, size = 44.dp, corner = 12.dp)
        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (project.kind != ProjectKind.MOD) Pill(kindLabel(project.kind), extra.muted)
                project.releaseType?.takeIf { it != "release" }?.let { Pill(it, extra.warning) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                meta?.versionNumber?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                }
                Text(
                    project.fileName ?: "Keine Datei",
                    style = MaterialTheme.typography.bodySmall, color = if (meta?.versionNumber != null) extra.subtle else extra.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (update != null) {
                Text(
                    "Update verfügbar: ${update.newFile ?: "neue Version"}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            dependencyLine(project, details)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (project.blockedOnCurseForge) BlockedHint(project)
        }

        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (project.isLocal) Pill("Lokal", extra.muted, filled = true)
                project.platforms.sortedBy { it.ordinal }.forEach { PlatformBadge(it) }
            }
            SideControl(project, busy, actions)
        }

        Spacer(Modifier.width(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (update != null) {
                CardAction("↑", "Aktualisieren", MaterialTheme.colorScheme.secondary, enabled = !busy) { actions.onUpdate(project) }
            }
            CardAction("✕", "Entfernen", extra.muted, enabled = !busy) { actions.onRemove(project) }
        }
    }
}

@Composable
private fun SideControl(project: ProjectEntry, busy: Boolean, actions: ProjectActions) {
    val sideMatters = project.kind == ProjectKind.MOD || project.kind == ProjectKind.DATA_PACK
    if (!sideMatters) {
        Pill("Client", AppTheme.extra.sideClient)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (project.side == null) {
            WithTooltip("Die Plattform gibt keine Seite an. Pakku behandelt das wie „Beide“, im Server-Pack ist der Mod also enthalten.") {
                Text("?", color = AppTheme.extra.warning, style = MaterialTheme.typography.labelLarge)
            }
        }
        Segmented(
            Side.entries, project.side, ::sideLabel,
            onSelect = { actions.onSideChange(project, it) },
            enabled = { !busy },
            color = { sideColor(it) },
            compact = true,
        )
    }
}

@Composable
private fun CardAction(glyph: String, tooltip: String, color: androidx.compose.ui.graphics.Color, enabled: Boolean, onClick: () -> Unit) {
    WithTooltip(tooltip) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, color = color, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun BlockedHint(project: ProjectEntry) {
    val text = if (project.requiresManualDownload)
        "CurseForge erlaubt keinen Download durch Drittanbieter. Die Datei muss manuell heruntergeladen und als lokale Datei hinzugefügt werden."
    else
        "Auf CurseForge für Drittanbieter gesperrt, wird stattdessen von einer anderen Plattform geladen."
    val color = if (project.requiresManualDownload) AppTheme.extra.warning else AppTheme.extra.muted
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 2.dp)) {
        Text("⚠ ", color = color, style = MaterialTheme.typography.bodySmall)
        Text(text, color = color, style = MaterialTheme.typography.bodySmall)
    }
}

private fun dependencyLine(project: ProjectEntry, details: PackDetails): String? {
    if (project.dependentIds.isEmpty()) return null
    val names = project.dependentIds.mapNotNull { details.projectById(it)?.name }.sorted()
    return "Abhängigkeit von " + names.joinToString(", ")
}

fun kindLabel(kind: ProjectKind): String = when (kind) {
    ProjectKind.MOD -> "Mod"
    ProjectKind.RESOURCE_PACK -> "Resource Pack"
    ProjectKind.DATA_PACK -> "Data Pack"
    ProjectKind.SHADER -> "Shader"
    ProjectKind.WORLD -> "Welt"
}
