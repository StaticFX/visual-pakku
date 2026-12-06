package dev.visualpakku.desktop.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import dev.visualpakku.desktop.theme.PixelSection

fun stateLabel(s: ProjectState): String = when (s) {
    ProjectState.UPDATE_AVAILABLE -> tr("Update available", "Update verfügbar")
    ProjectState.PENDING_CHANGE -> tr("Pending change", "Vorgemerkte Änderung")
    ProjectState.PROBLEM -> tr("Has a problem", "Hat ein Problem")
    ProjectState.PINNED -> tr("Pinned", "Festgehalten")
    ProjectState.CLIENT_ONLY -> tr("Client only", "Nur Client")
    ProjectState.SERVER_ONLY -> tr("Server only", "Nur Server")
    ProjectState.BOTH_SIDES -> tr("Client + server", "Client + Server")
    ProjectState.DEPENDENCY -> tr("Dependency", "Abhängigkeit")
    ProjectState.SWITCHED_OFF -> tr("Off in the instance", "In der Instanz aus")
}

fun sortLabel(s: ProjectSort): String = when (s) {
    ProjectSort.NAME -> tr("Name", "Name")
    ProjectSort.ADDED_NEWEST -> tr("Recently added", "Zuletzt hinzugefügt")
    ProjectSort.ADDED_OLDEST -> tr("Added first", "Zuerst hinzugefügt")
}

private val filterOrigins = listOf(Origin.MODRINTH, Origin.CURSEFORGE, Origin.GITHUB, Origin.BROWSER_DOWNLOAD, Origin.LOCAL_FILE)

/**
 * "Filter" button with source and state checkboxes. A click cycles: only these (✓), all but these (✕), off.
 * [states] the states offered (e.g. without "Off in the instance" when no instance is linked).
 */
@Composable
fun FilterMenu(filter: ProjectFilter, onChange: (ProjectFilter) -> Unit, states: List<ProjectState> = ProjectState.entries - ProjectState.SWITCHED_OFF) {
    var open by remember { mutableStateOf(false) }
    Box {
        GhostDropdown(if (filter.activeCount > 0) tr("Filter · ${filter.activeCount}", "Filter · ${filter.activeCount}") else tr("Filter", "Filter"),
            active = filter.activeCount > 0) { open = true }
        DropdownMenu(open, { open = false }) {
            MenuHeader(tr("Source", "Quelle"))
            filterOrigins.forEach { o ->
                CheckItem(o in filter.origins, o in filter.notOrigins, { OriginBadge(o) }) { onChange(filter.cycle(o)) }
            }
            MenuHeader(tr("State", "Zustand"))
            states.forEach { st ->
                CheckItem(st in filter.states, st in filter.notStates, { Text(stateLabel(st)) }) { onChange(filter.cycle(st)) }
            }
            Text(tr("Click twice: all but these", "Zweimal klicken: alle außer diese"), Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
            if (filter.activeCount > 0) DropdownMenuItem(
                text = { Text(tr("Clear filters", "Filter zurücksetzen"), color = MaterialTheme.colorScheme.primary) },
                onClick = { onChange(filter.cleared()); open = false },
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
                            if (!enabled) Text(tr("Needs saved versions (the dates come from the history)", "Braucht gesicherte Versionen (die Daten kommen aus dem Verlauf)"),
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
        filter.notOrigins.forEach { o -> RemovableChip(tr("Not: ", "Nicht: ") + originLabel(o), not = true) { onChange(filter.copy(notOrigins = filter.notOrigins - o)) } }
        filter.notStates.forEach { s -> RemovableChip(tr("Not: ", "Nicht: ") + stateLabel(s), not = true) { onChange(filter.copy(notStates = filter.notStates - s)) } }
    }
}

@Composable
private fun RemovableChip(label: String, not: Boolean = false, onRemove: () -> Unit) {
    val color = if (not) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        Modifier.clip(MaterialTheme.shapes.small).background(color.copy(alpha = 0.16f))
            .clickable(onClick = onRemove).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
        AppIcon(Icons.X, color, 12.dp)
    }
}

@Composable
private fun MenuHeader(text: String) {
    Text(text.uppercase(), Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp), style = PixelSection, color = AppTheme.extra.muted)
}

@Composable
private fun CheckItem(checked: Boolean, excluded: Boolean, label: @Composable () -> Unit, onToggle: () -> Unit) {
    DropdownMenuItem(text = label, onClick = onToggle, leadingIcon = {
        // excluded: a red ✕ in the box instead of the tick
        if (excluded) Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(16.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.error.copy(alpha = 0.2f))
                .border(1.dp, MaterialTheme.colorScheme.error, MaterialTheme.shapes.extraSmall), contentAlignment = Alignment.Center) {
                AppIcon(Icons.X, MaterialTheme.colorScheme.error, 12.dp)
            }
        } else Checkbox(checked, null)
    })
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
