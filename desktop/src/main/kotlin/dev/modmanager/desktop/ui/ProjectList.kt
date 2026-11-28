package dev.modmanager.desktop.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.modmanager.core.model.PackDetails
import dev.modmanager.core.model.ProjectEntry
import dev.modmanager.core.model.ProjectKind
import dev.modmanager.desktop.theme.AppTheme

@Composable
fun ProjectList(details: PackDetails, projects: List<ProjectEntry>, emptyText: String) {
    if (projects.isEmpty()) {
        CenteredMessage(emptyText)
        return
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(projects, key = { it.id }) { ProjectCard(it, details) }
    }
}

@Composable
private fun ProjectCard(project: ProjectEntry, details: PackDetails) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val extra = AppTheme.extra

    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(if (hovered) extra.cardHover else extra.card)
            .hoverable(interaction)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InitialsAvatar(project.name, size = 44.dp, corner = 12.dp)
        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (project.kind != ProjectKind.MOD) Pill(kindLabel(project.kind), extra.muted)
                project.releaseType?.takeIf { it != "release" }?.let { Pill(it, extra.warning) }
            }
            Text(
                project.fileName ?: "Keine Datei",
                style = MaterialTheme.typography.bodySmall, color = extra.muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            dependencyLine(project, details)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (project.blockedOnCurseForge) BlockedHint(project)
        }

        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                project.platforms.sortedBy { it.ordinal }.forEach { PlatformBadge(it) }
            }
            if (project.kind == ProjectKind.MOD || project.kind == ProjectKind.DATA_PACK) SideChip(project.side)
        }
    }
}

@Composable
private fun BlockedHint(project: ProjectEntry) {
    val text = if (project.requiresManualDownload)
        "CurseForge erlaubt keinen Download durch Drittanbieter. Die Datei muss manuell heruntergeladen werden."
    else
        "Auf CurseForge für Drittanbieter gesperrt, wird stattdessen von einer anderen Plattform geladen."
    val color = if (project.requiresManualDownload) AppTheme.extra.warning else AppTheme.extra.muted
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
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
