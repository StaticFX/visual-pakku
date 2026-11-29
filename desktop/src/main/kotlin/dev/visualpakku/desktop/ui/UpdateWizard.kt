package dev.visualpakku.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.compat.CompatIssue
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.CompatState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * Updating mods: pick the updates, see right away which ones don't fit the mods around them
 * (read from the jars), pull in the update that fixes it, and add what fits to the changes.
 */
@Composable
fun UpdateWizard(
    available: Map<String, AvailableUpdate>,
    initial: Set<String>,
    compat: CompatState,
    onConfirm: (Set<String>) -> Unit,
    onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    var selected by remember(initial) { mutableStateOf(initial.filter { it in available }.toSet()) }
    var ignoreCheck by remember { mutableStateOf(false) }
    val report = (compat as? CompatState.Ready)?.report
    val issues = remember(report, selected) { report?.check(selected).orEmpty() }
    val blamed = issues.flatMap { it.causedBy }.toSet()
    val safe = remember(report, selected) { report?.safeSubset(selected) ?: selected }
    val checking = compat is CompatState.Checking && !ignoreCheck
    val names = available.mapValues { it.value.name }

    Modal(onClose, width = 760.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Update mods", "Mods aktualisieren"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
        }
        // what the check says about the selection
        when {
            compat is CompatState.Checking && !ignoreCheck -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Reading what every mod needs from its file…", "Lese aus jeder Mod-Datei, was sie braucht …"), color = extra.muted)
                if (compat.total > 0) LinearProgressIndicator({ compat.done / compat.total.toFloat() }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            compat is CompatState.Failed -> WarningText(tr("Couldn't check what the mods need (${compat.message}). You can still update.",
                "Konnte nicht prüfen, was die Mods brauchen (${compat.message}). Aktualisieren geht trotzdem."))
            report == null -> Text(tr("Not checked which versions the other mods accept.", "Nicht geprüft, welche Versionen die anderen Mods akzeptieren."), color = extra.muted)
            issues.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 16.dp)
                Text(tr("Everything selected fits the mods that depend on it.", "Alles Ausgewählte passt zu den Mods, die davon abhängen."), color = extra.muted)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Icons.TriangleAlert, MaterialTheme.colorScheme.error, 16.dp)
                Text(trn(blamed.size, "1 update doesn't fit other mods: with it, the game won't start.", "${blamed.size} updates don't fit other mods: with them, the game won't start.",
                    "1 Update passt nicht zu anderen Mods: Damit startet das Spiel nicht.", "${blamed.size} Updates passen nicht zu anderen Mods: Damit startet das Spiel nicht."),
                    color = MaterialTheme.colorScheme.error)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { selected = available.keys }) { Text(tr("Select all", "Alle auswählen")) }
            TextButton(onClick = { selected = emptySet() }) { Text(tr("Select none", "Keine")) }
            if (report != null) TextButton(onClick = { selected = report.safeSubset(available.keys) }) { Text(tr("Everything that fits", "Alles, was passt")) }
        }
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            available.values.sortedBy { it.name.lowercase() }.forEach { u ->
                val on = u.projectId in selected
                val mine = issues.filter { u.projectId in it.causedBy }
                val alone = report?.perUpdate?.get(u.projectId).orEmpty()
                Column(Modifier.fillMaxWidth().slot(focused = on && mine.isNotEmpty()).padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { selected = if (on) selected - u.projectId else selected + u.projectId },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(on, { selected = if (it) selected + u.projectId else selected - u.projectId })
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(u.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (!u.isStable) Pill(u.releaseType ?: "beta", extra.muted)
                            }
                            val from = report?.current?.firstOrNull { it.projectId == u.projectId }?.version
                            val to = report?.updated?.get(u.projectId)?.version
                            Text(if (from != null && to != null) "$from  →  $to" else "→ ${u.newFile ?: "?"}",
                                style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        when {
                            checking -> CircularProgressIndicator(Modifier.size(14.dp))
                            on && mine.isNotEmpty() -> Pill(tr("Doesn't fit", "Passt nicht"), MaterialTheme.colorScheme.error)
                            !on && alone.isNotEmpty() -> Pill(tr("Doesn't fit alone", "Passt allein nicht"), extra.subtle)
                            report != null && on -> Pill(tr("Fits", "Passt"), MaterialTheme.colorScheme.primary)
                        }
                    }
                    // why, and what fixes it
                    if (on && mine.isNotEmpty()) Column(Modifier.padding(start = 36.dp, top = 4.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        mine.forEach { i -> IssueLine(i, selected, names) { fix -> selected = selected + fix } }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                checking -> TextButton(onClick = { ignoreCheck = true }) { Text(tr("Don't wait for the check", "Nicht auf die Prüfung warten"), color = extra.muted) }
                issues.isNotEmpty() -> TextButton(onClick = { onConfirm(selected) }) {
                    Text(trn(selected.size, "Add it anyway", "Add all ${selected.size} anyway", "Trotzdem übernehmen", "Trotzdem alle ${selected.size} übernehmen"), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            val toAdd = if (issues.isEmpty()) selected else safe
            BlockButton(enabled = !checking && toAdd.isNotEmpty(), onClick = { onConfirm(toAdd) }) {
                IconLabel(Icons.ArrowUp, when {
                    checking -> tr("Checking…", "Prüfe …")
                    issues.isEmpty() -> trn(toAdd.size, "Add 1 update to the changes", "Add ${toAdd.size} updates to the changes", "1 Update übernehmen", "${toAdd.size} Updates übernehmen")
                    else -> trn(toAdd.size, "Add only the one that fits", "Add only the ${toAdd.size} that fit", "Nur das passende übernehmen", "Nur die ${toAdd.size} passenden übernehmen")
                })
            }
        }
    }
}

@Composable
private fun IssueLine(i: CompatIssue, selected: Set<String>, names: Map<String, String>, onAdd: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(describeIssue(i, selected), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, modifier = Modifier.weight(1f))
        val fix = i.fixedByAlsoUpdating?.takeIf { it !in selected && it in names }
        if (fix != null) BlockButton(variant = BlockVariant.Secondary, onClick = { onAdd(fix) }) {
            IconLabel(Icons.Plus, tr("Also update ${names[fix]}", "${names[fix]} mitaktualisieren"))
        }
    }
}
