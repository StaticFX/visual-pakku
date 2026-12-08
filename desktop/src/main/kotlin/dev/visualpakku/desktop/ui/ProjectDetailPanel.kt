package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
            IconAction(Icons.X, S.close, onClick = onClose)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OriginBadges(dev.visualpakku.core.model.Origin.of(project))
            Pill(kindLabel(project.kind), extra.muted)
            SideChip(project.side)
        }
        project.fileName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle) }

        pakku?.let { PakkuSettingsSection(project, it) }

        if (graph == null && !project.isLocal) {
            LoadingState(S.loadingDependencies, Modifier.fillMaxWidth().height(96.dp))
            return@Column
        }

        val edges = graph?.of(project.id).orEmpty()
        val sections = listOf(
            DependencyType.REQUIRED to S.requires,
            DependencyType.OPTIONAL to S.optionalOptional,
            DependencyType.EMBEDDED to S.embedded,
            DependencyType.INCOMPATIBLE to S.incompatible,
        )
        if (edges.isEmpty()) {
            Text(S.noDependencies, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        for ((type, title) in sections) {
            val list = edges.filter { it.type == type }
            if (list.isEmpty()) continue
            SectionLabel(title, Modifier.padding(top = 6.dp), count = list.size)
            list.sortedBy { it.name.lowercase() }.forEach { DependencyRow(it, details, onSelect, onAddDependency) }
        }

        val dependents = graph?.dependentsOf(project.id).orEmpty()
            .ifEmpty { project.dependentIds.map { it to DependencyType.REQUIRED } }
        if (dependents.isNotEmpty()) {
            SectionLabel(S.needed, Modifier.padding(top = 6.dp), count = dependents.size)
            dependents.sortedBy { details.projectById(it.first)?.name?.lowercase() }.forEach { (id, type) ->
                val p = details.projectById(id) ?: return@forEach
                LinkRow(p.name, if (type == DependencyType.OPTIONAL) S.optionalLower else null) { onSelect(id) }
            }
        }
    }
}

@Composable
private fun DependencyRow(edge: DependencyEdge, details: PackDetails, onSelect: (String) -> Unit, onAdd: (DependencyEdge) -> Unit) {
    val extra = AppTheme.extra
    val installed = edge.installedEntryId
    val (status, color) = when {
        edge.type == DependencyType.INCOMPATIBLE && installed != null -> S.conflict to MaterialTheme.colorScheme.error
        edge.type == DependencyType.INCOMPATIBLE -> S.notPack to extra.muted
        edge.type == DependencyType.EMBEDDED -> S.bundled to extra.muted
        installed != null -> S.packIm to MaterialTheme.colorScheme.secondary
        edge.type == DependencyType.REQUIRED -> S.missing to extra.warning
        else -> S.notPack to extra.subtle
    }
    Row(
        Modifier.fillMaxWidth().card()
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
                IconAction(Icons.ChevronRight, S.show, extra.muted) { onSelect(installed) }
            installed == null && (edge.type == DependencyType.REQUIRED || edge.type == DependencyType.OPTIONAL) && edge.platform == dev.visualpakku.core.model.Platform.MODRINTH ->
                IconAction(Icons.Plus, S.addPackZum, MaterialTheme.colorScheme.primary) { onAdd(edge) }
            else -> Unit
        }
        Pill(status, color, filled = true)
    }
}

@Composable
private fun LinkRow(name: String, hint: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().card().hoverScale(1.01f)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        hint?.let { Pill(it, AppTheme.extra.subtle) }
        IconAction(Icons.ChevronRight, S.show, AppTheme.extra.muted, onClick = onClick)
    }
}

