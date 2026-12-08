package dev.visualpakku.desktop.ui.studio

import dev.visualpakku.core.i18n.S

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
                Text(S.releases, style = MaterialTheme.typography.titleLarge)
                Text(S.libraryPlayers,
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            actions.openInLibrary?.let { open -> BlockButton(variant = BlockVariant.Secondary, onClick = open) { IconLabel(Icons.House, S.openLibraryDer) } }
        }
        SurfaceCard(title = if (last != null) S.sinceLastTag(last.tag) else S.notReleased) {
            val c = actions.changes
            if (c.isEmpty && last != null) Text(S.nothingChanged, color = extra.muted)
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChangeLine("+", c.added, MaterialTheme.colorScheme.secondary, S.addedLowerNeu)
                ChangeLine("↑", c.updated, MaterialTheme.colorScheme.primary, S.updatedLower)
                ChangeLine("−", c.removed, MaterialTheme.colorScheme.error, S.removedLower)
                if (c.otherFiles > 0) Text(S.configsOther(c.otherFiles), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (last == null) Text(S.everythingPackGoesInto, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        if (actions.releases.isNotEmpty()) SectionLabel(S.released, count = actions.releases.size)
        actions.releases.forEach { r ->
            SurfaceCard(title = r.tag, trailing = {
                if (r == last) Tag(S.libraryDer, Tone.GOOD)
                Text(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(r.date)), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }, content = if (r.notes.isBlank()) null else ({ ReleaseNotes(r.notes) }))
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
    val steps = listOf(S.changes, S.versionNotes, S.preview, S.releaseVeroeffentlichen)
    Modal({ if (!busy) onDismiss() }, width = 680.dp) {
        DialogTitle(S.releaseActions(actions.packName, version),
            S.players)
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
                    SectionLabel(if (last != null) S.sinceLastTag(last.tag) else S.firstRelease)
                    if (last == null) Text(S.everythingPackGoes, color = extra.muted)
                    else if (c.isEmpty) Text(S.nothingChangedSince, color = extra.muted)
                    ChangeLine("+", c.added, MaterialTheme.colorScheme.secondary, S.addedLowerNeu)
                    ChangeLine("↑", c.updated, MaterialTheme.colorScheme.primary, S.updatedLower)
                    ChangeLine("−", c.removed, MaterialTheme.colorScheme.error, S.removedLower)
                    if (c.otherFiles > 0) Text(S.configsOther(c.otherFiles), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    if (actions.plannedPending > 0) Row(Modifier.fillMaxWidth().panel(extra.elevated).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppIcon(Icons.Clock, extra.pending, 16.dp)
                        Text(S.plannedChangesArent(actions.plannedPending),
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        BlockButton(variant = BlockVariant.Secondary, onClick = { onDismiss(); actions.reviewPlanned() }) { Text(S.reviewApply) }
                    }
                }
                1 -> {
                    FieldLabel(S.version + (last?.let { S.lastVersion(it.version) } ?: ""))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextInput(version, { version = it.trim() }, Modifier.width(160.dp))
                        suggestions.forEach { s -> TextLink(s, { version = s }, color = if (s == version) MaterialTheme.colorScheme.primary else extra.muted) }
                    }
                    if (taken) WarningText(S.was(version), color = MaterialTheme.colorScheme.error)
                    FieldLabel(S.releaseNotesDrafted)
                    BasicTextField(notes, { notes = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp).slot().padding(10.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                }
                2 -> {
                    SectionLabel(S.libraryDer)
                    Row(Modifier.fillMaxWidth().panel().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(40.dp).slot(), contentAlignment = Alignment.Center) { AppIcon(Icons.Box, extra.muted, 20.dp) }
                        Column(Modifier.weight(1f)) {
                            Text(actions.packName, fontWeight = FontWeight.SemiBold)
                            Text((last?.let { "v${it.version} → " } ?: "") + "v$version" + S.readySync,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    SectionLabel(S.whatPlayers)
                    Column(Modifier.fillMaxWidth().panel().padding(14.dp)) {
                        Text("v$version", style = MaterialTheme.typography.titleMedium)
                        if (notes.isBlank()) Text(S.noNotes, color = extra.subtle) else ReleaseNotes(notes)
                    }
                }
                else -> {
                    SectionLabel(S.whatHappens)
                    listOf(
                        S.versionV(version),
                        S.everythingSaved(version),
                        S.libraryGets,
                    ).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp); Text(line, style = MaterialTheme.typography.bodySmall) }
                    }
                    error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        DialogActions {
            if (busy) CheckingLine(S.releasing)
            BlockButton(variant = BlockVariant.Secondary, enabled = !busy, onClick = { if (step == 0) onDismiss() else step-- }) {
                Text(if (step == 0) S.cancel else S.back)
            }
            if (step < 3) BlockButton(enabled = step != 1 || (version.isNotBlank() && !taken), onClick = { step++ }) {
                Text(when (step) { 2 -> S.looks; else -> S.nextWeiter })
            }
            else BlockButton(enabled = !busy && version.isNotBlank() && !taken, onClick = {
                busy = true; error = null
                scope.launch { error = actions.release(version, notes); busy = false; if (error == null) onDismiss() }
            }) { IconLabel(Icons.Upload, S.releaseV(version)) }
        }
    }
}
