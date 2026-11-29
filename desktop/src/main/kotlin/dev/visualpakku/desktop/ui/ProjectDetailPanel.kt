package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.DependencyEdge
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Side panel for one project: facts plus its dependencies in both directions. */
@Composable
fun ProjectDetailPanel(
    project: ProjectEntry,
    details: PackDetails,
    meta: ProjectMeta?,
    graph: DependencyGraph?,
    onClose: () -> Unit,
    onSelect: (String) -> Unit,
    onAddDependency: (DependencyEdge) -> Unit,
    modifier: Modifier = Modifier,
    /** The project's Pakku settings; null hides them. */
    pakku: PakkuSettingsActions? = null,
    /** Fixed width as a side panel; null fills the parent (e.g. a window). */
    width: androidx.compose.ui.unit.Dp? = 360.dp,
) {
    val extra = AppTheme.extra
    Column(
        (if (width != null) modifier.fillMaxHeight().width(width).background(MaterialTheme.colorScheme.surface).padding(20.dp) else modifier.fillMaxWidth())
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            ProjectIcon(meta?.iconUrl, project.name, 52.dp, 14.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleMedium)
                Text(meta?.versionNumber ?: project.fileName.orEmpty(), style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OriginBadges(dev.visualpakku.core.model.Origin.of(project))
            Pill(kindLabel(project.kind), extra.muted)
            SideChip(project.side)
        }
        project.fileName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle) }

        pakku?.let { PakkuSettingsSection(project, it) }

        if (graph == null && !project.isLocal) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(tr("Loading dependencies …", "Lade Abhängigkeiten …"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            return@Column
        }

        val edges = graph?.of(project.id).orEmpty()
        val sections = listOf(
            DependencyType.REQUIRED to tr("Requires", "Benötigt"),
            DependencyType.OPTIONAL to tr("Optional", "Optional"),
            DependencyType.EMBEDDED to tr("Embedded", "Eingebettet"),
            DependencyType.INCOMPATIBLE to tr("Incompatible with", "Inkompatibel mit"),
        )
        if (edges.isEmpty()) {
            Text(tr("No dependencies.", "Keine Abhängigkeiten."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        for ((type, title) in sections) {
            val list = edges.filter { it.type == type }
            if (list.isEmpty()) continue
            SectionTitle(title, list.size)
            list.sortedBy { it.name.lowercase() }.forEach { DependencyRow(it, details, onSelect, onAddDependency) }
        }

        val dependents = graph?.dependentsOf(project.id).orEmpty()
            .ifEmpty { project.dependentIds.map { it to DependencyType.REQUIRED } }
        if (dependents.isNotEmpty()) {
            SectionTitle(tr("Needed by", "Gebraucht von"), dependents.size)
            dependents.sortedBy { details.projectById(it.first)?.name?.lowercase() }.forEach { (id, type) ->
                val p = details.projectById(id) ?: return@forEach
                LinkRow(p.name, if (type == DependencyType.OPTIONAL) tr("optional", "optional") else null) { onSelect(id) }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted)
        Text("$count", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
    }
}

@Composable
private fun DependencyRow(edge: DependencyEdge, details: PackDetails, onSelect: (String) -> Unit, onAdd: (DependencyEdge) -> Unit) {
    val extra = AppTheme.extra
    val installed = edge.installedEntryId
    val (status, color) = when {
        edge.type == DependencyType.INCOMPATIBLE && installed != null -> tr("Conflict", "Konflikt") to MaterialTheme.colorScheme.error
        edge.type == DependencyType.INCOMPATIBLE -> tr("not in pack", "nicht im Pack") to extra.muted
        edge.type == DependencyType.EMBEDDED -> tr("bundled", "enthalten") to extra.muted
        installed != null -> tr("In pack", "Im Pack") to MaterialTheme.colorScheme.secondary
        edge.type == DependencyType.REQUIRED -> tr("Missing", "Fehlt") to extra.warning
        else -> tr("not in pack", "nicht im Pack") to extra.subtle
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card)
            .then(if (installed != null) Modifier.hoverScale(1.01f) else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(edge.iconUrl, edge.name, 28.dp, 7.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            edge.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (installed != null) FontWeight.Medium else FontWeight.Normal,
        )
        when {
            installed != null && edge.type != DependencyType.INCOMPATIBLE ->
                IconAction(Icons.ChevronRight, tr("Show", "Anzeigen"), extra.muted) { onSelect(installed) }
            installed == null && (edge.type == DependencyType.REQUIRED || edge.type == DependencyType.OPTIONAL) && edge.platform == dev.visualpakku.core.model.Platform.MODRINTH ->
                IconAction(Icons.Plus, tr("Add to pack", "Zum Pack hinzufügen"), MaterialTheme.colorScheme.primary) { onAdd(edge) }
            else -> Unit
        }
        Pill(status, color, filled = true)
    }
}

@Composable
private fun LinkRow(name: String, hint: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card).hoverScale(1.01f)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        hint?.let { Pill(it, AppTheme.extra.subtle) }
        IconAction(Icons.ChevronRight, tr("Show", "Anzeigen"), AppTheme.extra.muted, onClick = onClick)
    }
}

