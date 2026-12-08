package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectInPakku
import dev.visualpakku.core.model.ProjectSettings
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType

/** What the detail panel needs for a project's Pakku settings; wired in Main. */
class PakkuSettingsActions(
    val view: ProjectInPakku?,
    /** The planned side, if a side change is planned. */
    val plannedSide: Side?,
    /** The planned settings (form), if planned. */
    val planned: ProjectSettings?,
    val onSide: (Side) -> Unit,
    val onSettings: (ProjectSettings) -> Unit,
)

/**
 * The project's settings in pakku.json as a form: side, pinned, export, CurseForge downloads,
 * subfolder, aliases. Every change becomes a planned change like everything else.
 */
@Composable
fun PakkuSettingsSection(project: ProjectEntry, a: PakkuSettingsActions) {
    val extra = AppTheme.extra
    val view = a.view
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(S.settings, Modifier.padding(top = 6.dp),
            trailing = if (a.planned != null || a.plannedSide != null) { { Pill(S.plannedLower, extra.pending, filled = true) } } else null)
        if (view == null) {
            Text(if (project.isLocal) S.localFilesOnly
                else S.loading, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            if (project.isLocal) SideRow(a.plannedSide ?: project.side ?: Side.BOTH, a.onSide)
            return@Column
        }
        val s = a.planned ?: view.settings
        val side = a.plannedSide ?: view.settings.side ?: project.side ?: Side.BOTH
        run {
            SideRow(side, a.onSide)
            Toggle(S.pinVersion, S.updatesSkip, s.pinned) { a.onSettings(s.copy(pinned = it)) }
            Toggle(S.include, S.mrpackCurseForge, s.export != false) {
                a.onSettings(s.copy(export = if (it) null else false))
            }
            if (Platform.CURSEFORGE in project.platforms) Toggle(S.curseForgeAllows,
                S.offAlways, s.redistributable != false) {
                a.onSettings(s.copy(redistributable = if (it) null else false))
            }
            TextSetting(S.subfolder, S.eG, s.subpath.orEmpty(), project.id) { a.onSettings(s.copy(subpath = it.ifBlank { null })) }
            TextSetting(S.otherNames, S.comma, s.aliases.joinToString(", "), project.id) { text ->
                a.onSettings(s.copy(aliases = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()))
            }
        }
    }
}

@Composable
private fun SideRow(side: Side, onSide: (Side) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(S.side, Modifier.weight(1f), fontWeight = FontWeight.Medium)
        Segmented(Side.entries, side, ::sideLabel, onSelect = onSide, color = { sideColor(it) }, compact = true)
    }
}

@Composable
private fun Toggle(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
        Switch(checked, onChange)
    }
}

/** A text setting that is planned when focus leaves or Enter is pressed, not on every key. */
@Composable
private fun TextSetting(title: String, placeholder: String, value: String, key: String, onCommit: (String) -> Unit) {
    var text by remember(key, value) { mutableStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontWeight = FontWeight.Medium)
        TextInput(text, { text = it }, Modifier.fillMaxWidth()
            .onFocusLost { if (text != value) onCommit(text) }
            .onEnter { if (text != value) onCommit(text) }, placeholder = placeholder)
    }
}

private fun Modifier.onFocusLost(block: () -> Unit) = this.then(Modifier.onFocusChanged { if (!it.isFocused) block() })
private fun Modifier.onEnter(block: () -> Unit) = this.then(Modifier.onPreviewKeyEvent {
    if (it.key == Key.Enter && it.type == KeyEventType.KeyUp) { block(); true } else false
})
