package dev.visualpakku.desktop.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.listing.ProjectFilter
import dev.visualpakku.core.listing.ProjectSort
import dev.visualpakku.core.listing.ProjectState
import dev.visualpakku.core.model.Origin
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

fun stateLabel(s: ProjectState): String = when (s) {
    ProjectState.UPDATE_AVAILABLE -> tr("Update available", "Update verfügbar")
    ProjectState.PENDING_CHANGE -> tr("Pending change", "Vorgemerkte Änderung")
    ProjectState.PROBLEM -> tr("Has a problem", "Hat ein Problem")
    ProjectState.PINNED -> tr("Pinned", "Festgehalten")
    ProjectState.CLIENT_ONLY -> tr("Client only", "Nur Client")
    ProjectState.SERVER_ONLY -> tr("Server only", "Nur Server")
    ProjectState.BOTH_SIDES -> tr("Client + server", "Client + Server")
    ProjectState.DEPENDENCY -> tr("Dependency", "Abhängigkeit")
}

fun sortLabel(s: ProjectSort): String = when (s) {
    ProjectSort.NAME -> tr("Name", "Name")
    ProjectSort.ADDED_NEWEST -> tr("Recently added", "Zuletzt hinzugefügt")
    ProjectSort.ADDED_OLDEST -> tr("Added first", "Zuerst hinzugefügt")
}

private val filterOrigins = listOf(Origin.MODRINTH, Origin.CURSEFORGE, Origin.BROWSER_DOWNLOAD, Origin.LOCAL_FILE)

/** "Filter" button with source and state checkboxes. */
@Composable
fun FilterMenu(filter: ProjectFilter, onChange: (ProjectFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GhostDropdown(if (filter.activeCount > 0) tr("Filter · ${filter.activeCount}", "Filter · ${filter.activeCount}") else tr("Filter", "Filter"),
            active = filter.activeCount > 0) { open = true }
        DropdownMenu(open, { open = false }) {
            MenuHeader(tr("Source", "Quelle"))
            filterOrigins.forEach { o ->
                CheckItem(o in filter.origins, { OriginBadge(o) }) {
                    onChange(filter.copy(origins = if (o in filter.origins) filter.origins - o else filter.origins + o))
                }
            }
            MenuHeader(tr("State", "Zustand"))
            ProjectState.entries.forEach { st ->
                CheckItem(st in filter.states, { Text(stateLabel(st)) }) {
                    onChange(filter.copy(states = if (st in filter.states) filter.states - st else filter.states + st))
                }
            }
            if (filter.activeCount > 0) DropdownMenuItem(
                text = { Text(tr("Clear filters", "Filter zurücksetzen"), color = MaterialTheme.colorScheme.primary) },
                onClick = { onChange(filter.copy(origins = emptySet(), states = emptySet())); open = false },
            )
        }
    }
}

/** "Sort" button. Sorting by date needs the pack's git history. */
@Composable
fun SortMenu(sort: ProjectSort, hasDates: Boolean, onChange: (ProjectSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GhostDropdown(tr("Sort: ", "Sortieren: ") + sortLabel(sort)) { open = true }
        DropdownMenu(open, { open = false }) {
            ProjectSort.entries.forEach { s ->
                val enabled = s == ProjectSort.NAME || hasDates
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(sortLabel(s))
                            if (!enabled) Text(tr("Needs the pack in git (dates come from its history)", "Braucht das Pack in git (Daten kommen aus der Historie)"),
                                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                        }
                    },
                    leadingIcon = { RadioButton(s == sort, null, enabled = enabled) },
                    enabled = enabled,
                    onClick = { onChange(s); open = false },
                )
            }
        }
    }
}

/** Active filters as removable chips below the bar. */
@Composable
fun ActiveFilters(filter: ProjectFilter, onChange: (ProjectFilter) -> Unit) {
    if (filter.activeCount == 0) return
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        filter.origins.forEach { o -> RemovableChip(originLabel(o)) { onChange(filter.copy(origins = filter.origins - o)) } }
        filter.states.forEach { s -> RemovableChip(stateLabel(s)) { onChange(filter.copy(states = filter.states - s)) } }
    }
}

@Composable
private fun RemovableChip(label: String, onRemove: () -> Unit) {
    Row(
        Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
            .clickable(onClick = onRemove).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        AppIcon(Icons.X, MaterialTheme.colorScheme.primary, 12.dp)
    }
}

@Composable
private fun MenuHeader(text: String) {
    Text(text.uppercase(), Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted)
}

@Composable
private fun CheckItem(checked: Boolean, label: @Composable () -> Unit, onToggle: () -> Unit) {
    DropdownMenuItem(text = label, leadingIcon = { Checkbox(checked, null) }, onClick = onToggle)
}

/** A flat dropdown trigger in the body font (toolbar filters), quieter than a block button. */
@Composable
fun GhostDropdown(label: String, active: Boolean = false, onClick: () -> Unit) {
    val color = if (active) MaterialTheme.colorScheme.onSurface else AppTheme.extra.muted
    Row(
        Modifier.height(ControlHeight).clip(MaterialTheme.shapes.medium)
            .then(if (active) Modifier.background(AppTheme.extra.cardHover) else Modifier)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = color)
        AppIcon(Icons.ChevronDown, color, 14.dp)
    }
}
