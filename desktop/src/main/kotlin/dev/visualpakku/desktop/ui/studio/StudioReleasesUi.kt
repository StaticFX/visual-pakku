package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.studio.release.Release
import dev.visualpakku.core.studio.release.ReleaseChanges
import dev.visualpakku.core.studio.release.StudioReleases
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

const val RELEASES_PAGE = "__releases"

/** A project's releases: what's been released, what's changed since, and releasing the next one. */
class ReleaseActions(
    val releases: List<Release>,
    /** Changes since the last release (or since nothing). */
    val changes: ReleaseChanges,
    /** Planned changes not applied yet: they wouldn't be in a release. */
    val plannedPending: Int,
    /** Releases [version] with [notes]; returns why it didn't work, or null. */
    val release: suspend (version: String, notes: String) -> String?,
    /** The latest release in the library. */
    val openInLibrary: (() -> Unit)?,
    val packName: String = "",
    /** Opens the planned changes, to apply them before releasing. */
    val reviewPlanned: () -> Unit = {},
)

@Composable
fun ReleasesPage(actions: ReleaseActions) {
    val extra = AppTheme.extra
    val last = actions.releases.firstOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Upload, extra.base, 20.dp)
            Column(Modifier.weight(1f)) {
                Text(tr("Releases", "Veröffentlichungen"), style = MaterialTheme.typography.titleLarge)
                Text(tr("The library and your players get only released versions. Work on, then release when it's ready.",
                    "Die Bibliothek und deine Spieler bekommen nur veröffentlichte Versionen. Arbeite weiter und veröffentliche, wenn es fertig ist."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            actions.openInLibrary?.let { open -> BlockButton(variant = BlockVariant.Secondary, onClick = open) { IconLabel(Icons.House, tr("Open in the library", "In der Bibliothek öffnen")) } }
        }
        Column(Modifier.fillMaxWidth().panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text((if (last != null) tr("SINCE ${last.tag}", "SEIT ${last.tag}") else tr("NOT RELEASED YET", "NOCH NICHT VERÖFFENTLICHT")), style = PixelSection, color = extra.muted)
            val c = actions.changes
            if (c.isEmpty && last != null) Text(tr("Nothing changed since the last release.", "Seit der letzten Veröffentlichung hat sich nichts geändert."), color = extra.muted)
            else {
                ChangeLine("+", c.added, MaterialTheme.colorScheme.secondary, tr("added", "neu"))
                ChangeLine("↑", c.updated, MaterialTheme.colorScheme.primary, tr("updated", "aktualisiert"))
                ChangeLine("−", c.removed, MaterialTheme.colorScheme.error, tr("removed", "entfernt"))
                if (c.otherFiles > 0) Text(trn(c.otherFiles, "1 config or other file changed", "${c.otherFiles} configs or other files changed", "1 Config oder andere Datei geändert", "${c.otherFiles} Configs oder andere Dateien geändert"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (last == null) Text(tr("Everything in the pack goes into the first release.", "Alles im Pack kommt in die erste Veröffentlichung."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        if (actions.releases.isNotEmpty()) Text(tr("RELEASED", "VERÖFFENTLICHT"), style = PixelSection, color = extra.muted)
        actions.releases.forEach { r ->
            Column(Modifier.fillMaxWidth().panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(r.tag, fontWeight = FontWeight.SemiBold)
                    if (r == last) Pill(tr("In the library", "In der Bibliothek"), MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    Text(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(r.date)), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                if (r.notes.isNotBlank()) ReleaseNotes(r.notes)
            }
        }
    }
}

@Composable
private fun ChangeLine(glyph: String, names: List<String>, color: androidx.compose.ui.graphics.Color, what: String) {
    if (names.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(glyph, color = color, fontWeight = FontWeight.Bold, modifier = Modifier.width(14.dp))
        Text("${names.size} $what: " + names.take(12).joinToString() + if (names.size > 12) " …" else "", style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Releasing, in four steps: what's in it, version and notes (drafted from the changes), a preview of
 * what players get, then the release itself.
 */
@Composable
fun ReleaseDialog(actions: ReleaseActions, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    val last = actions.releases.firstOrNull()
    val suggestions = remember(last) { StudioReleases.suggestions(last?.version) }
    var step by remember { mutableStateOf(0) }
    var version by remember { mutableStateOf(suggestions.first()) }
    var notes by remember { mutableStateOf(actions.changes.markdown()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val taken = actions.releases.any { it.version == version }
    val steps = listOf(tr("Changes", "Änderungen"), tr("Version & notes", "Version & Hinweise"), tr("Preview", "Vorschau"), tr("Release", "Veröffentlichen"))
    Modal({ if (!busy) onDismiss() }, width = 680.dp) {
        DialogTitle(tr("Release ${actions.packName} v$version", "${actions.packName} v$version veröffentlichen"),
            tr("Players and the library get exactly this version. Your work in progress stays in Studio.",
                "Spieler und die Bibliothek bekommen genau diese Version. Was du gerade bearbeitest, bleibt im Studio."))
        // the steps: done ones can be clicked back to
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.forEachIndexed { i, label ->
                if (i > 0) Box(Modifier.width(18.dp).height(2.dp).background(if (i <= step) MaterialTheme.colorScheme.primary else extra.hairline))
                val color = when { i == step -> extra.base; i < step -> MaterialTheme.colorScheme.primary; else -> extra.subtle }
                Row(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = i < step && !busy) { step = i }.padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(18.dp).background(color.copy(alpha = if (i == step) 0.3f else 0.15f)), contentAlignment = Alignment.Center) {
                        if (i < step) AppIcon(Icons.Check, color, 11.dp) else Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = color)
                    }
                    Text(label, style = MaterialTheme.typography.bodySmall, color = if (i == step) MaterialTheme.colorScheme.onSurface else extra.muted)
                }
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (step) {
                0 -> {
                    val c = actions.changes
                    Text((if (last != null) tr("SINCE ${last.tag}", "SEIT ${last.tag}") else tr("THE FIRST RELEASE", "DIE ERSTE VERÖFFENTLICHUNG")), style = PixelSection, color = extra.muted)
                    if (last == null) Text(tr("Everything in the pack goes into it.", "Alles im Pack kommt hinein."), color = extra.muted)
                    else if (c.isEmpty) Text(tr("Nothing changed since the last release. You can still release, e.g. to publish new notes.",
                        "Seit der letzten Veröffentlichung hat sich nichts geändert. Du kannst trotzdem veröffentlichen, z. B. für neue Hinweise."), color = extra.muted)
                    ChangeLine("+", c.added, MaterialTheme.colorScheme.secondary, tr("added", "neu"))
                    ChangeLine("↑", c.updated, MaterialTheme.colorScheme.primary, tr("updated", "aktualisiert"))
                    ChangeLine("−", c.removed, MaterialTheme.colorScheme.error, tr("removed", "entfernt"))
                    if (c.otherFiles > 0) Text(trn(c.otherFiles, "1 config or other file changed", "${c.otherFiles} configs or other files changed", "1 Config oder andere Datei geändert", "${c.otherFiles} Configs oder andere Dateien geändert"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    if (actions.plannedPending > 0) Row(Modifier.fillMaxWidth().panel(extra.elevated).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppIcon(Icons.Clock, extra.pending, 16.dp)
                        Text(trn(actions.plannedPending, "1 planned change isn't applied yet: it won't be in this release.",
                            "${actions.plannedPending} planned changes aren't applied yet: they won't be in this release.",
                            "1 geplante Änderung ist noch nicht übernommen: Sie ist nicht in dieser Veröffentlichung.",
                            "${actions.plannedPending} geplante Änderungen sind noch nicht übernommen: Sie sind nicht in dieser Veröffentlichung."),
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        BlockButton(variant = BlockVariant.Secondary, onClick = { onDismiss(); actions.reviewPlanned() }) { Text(tr("Review & apply first", "Erst prüfen & übernehmen")) }
                    }
                }
                1 -> {
                    FieldLabel(tr("Version", "Version") + (last?.let { tr("  (last: ${it.version})", "  (zuletzt: ${it.version})") } ?: ""))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextInput(version, { version = it.trim() }, Modifier.width(160.dp))
                        suggestions.forEach { s -> TextLink(s, { version = s }, color = if (s == version) MaterialTheme.colorScheme.primary else extra.muted) }
                    }
                    if (taken) WarningText(tr("$version was released already.", "$version wurde schon veröffentlicht."), color = MaterialTheme.colorScheme.error)
                    FieldLabel(tr("Release notes · drafted from the changes, change them as you like", "Versionshinweise · aus den Änderungen entworfen, ändere sie nach Belieben"))
                    BasicTextField(notes, { notes = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp).slot().padding(10.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                }
                2 -> {
                    Text(tr("IN THE LIBRARY", "IN DER BIBLIOTHEK"), style = PixelSection, color = extra.muted)
                    Row(Modifier.fillMaxWidth().panel().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(40.dp).slot(), contentAlignment = Alignment.Center) { AppIcon(Icons.Box, extra.muted, 20.dp) }
                        Column(Modifier.weight(1f)) {
                            Text(actions.packName, fontWeight = FontWeight.SemiBold)
                            Text((last?.let { "v${it.version} → " } ?: "") + "v$version" + tr(" · ready to sync to your launchers", " · bereit für deine Launcher"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(tr("WHAT PLAYERS READ", "WAS SPIELER LESEN"), style = PixelSection, color = extra.muted)
                    Column(Modifier.fillMaxWidth().panel().padding(14.dp)) {
                        Text("v$version", style = MaterialTheme.typography.titleMedium)
                        if (notes.isBlank()) Text(tr("No notes.", "Keine Hinweise."), color = extra.subtle) else ReleaseNotes(notes)
                    }
                }
                else -> {
                    Text(tr("WHAT HAPPENS", "WAS PASSIERT"), style = PixelSection, color = extra.muted)
                    listOf(
                        tr("The version v$version is written into the pack, and modules update what shows it (e.g. crash reports)",
                            "Die Version v$version kommt ins Pack, und Module aktualisieren, was sie anzeigt (z. B. Absturzberichte)"),
                        tr("Everything is saved as a version and tagged v$version, with your notes", "Alles wird als Version gesichert und mit v$version und deinen Hinweisen markiert"),
                        tr("The library gets exactly this version. You can keep working in Studio", "Die Bibliothek bekommt genau diese Version. Du kannst im Studio weiterarbeiten"),
                    ).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp); Text(line, style = MaterialTheme.typography.bodySmall) }
                    }
                    error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            if (busy) CheckingLine(tr("Releasing …", "Veröffentliche …"))
            BlockButton(variant = BlockVariant.Secondary, enabled = !busy, onClick = { if (step == 0) onDismiss() else step-- }) {
                Text(if (step == 0) tr("Cancel", "Abbrechen") else tr("Back", "Zurück"))
            }
            if (step < 3) BlockButton(enabled = step != 1 || (version.isNotBlank() && !taken), onClick = { step++ }) {
                Text(when (step) { 2 -> tr("Looks right", "Sieht gut aus"); else -> tr("Next", "Weiter") })
            }
            else BlockButton(enabled = !busy && version.isNotBlank() && !taken, onClick = {
                busy = true; error = null
                scope.launch { error = actions.release(version, notes); busy = false; if (error == null) onDismiss() }
            }) { IconLabel(Icons.Upload, tr("Release v$version", "v$version veröffentlichen")) }
        }
    }
}
