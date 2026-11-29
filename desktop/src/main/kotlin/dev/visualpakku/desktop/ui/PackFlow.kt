package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * Where a pack's changes are, from the game to GitHub. Git's ideas without git's words:
 *
 *   Game (the linked launcher instance) ⇄ Pack (the files, plus planned changes) → Saved (history) ⇄ Online (GitHub)
 *
 * - only in the game  = files in the instance the pack doesn't have (git: untracked)
 * - not in the game   = pack changes the instance doesn't have yet (export)
 * - planned           = changes collected but not applied (the cart)
 * - not saved         = applied but not in the history (git: uncommitted)
 * - not shared / new  = commits not on GitHub / GitHub commits not here (git: ahead / behind)
 */
data class PackFlowState(
    /** The linked launcher instance ("Game"), null when none is linked. */
    val instanceName: String? = null,
    val launcher: dev.visualpakku.core.instances.LauncherKind? = null,
    val onlyInGame: Int = 0,
    /** null while comparing with the instance. */
    val notInGame: Int? = null,
    val planned: Int = 0,
    /** The pack is a git repository. */
    val tracked: Boolean = false,
    val hasRemote: Boolean = false,
    val notSaved: Int = 0,
    val notShared: Int = 0,
    val incoming: Int = 0,
)

class PackFlowActions(
    val onLinkInstance: () -> Unit = {},
    val onCheckInstance: () -> Unit = {},
    val onTakeIntoPack: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onReviewPlanned: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onGetNew: () -> Unit = {},
    val onSetUpOnline: () -> Unit = {},
)

@Composable
fun PackFlow(state: PackFlowState, actions: PackFlowActions, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(MaterialTheme.shapes.large).background(extra.card).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Game
        if (state.instanceName != null) Station(Icons.Monitor, tr("Game", "Spiel"), state.instanceName, state.launcher?.displayName, actions.onCheckInstance)
        else Station(Icons.Monitor, tr("Game", "Spiel"), tr("No instance linked", "Keine Instanz verknüpft"), null, actions.onLinkInstance, dim = true)
        Link {
            if (state.instanceName == null) Step(tr("Link one", "Verknüpfen"), null, actions.onLinkInstance)
            else {
                if (state.onlyInGame > 0) Step(trn(state.onlyInGame, "1 only in the game", "${state.onlyInGame} only in the game", "1 nur im Spiel", "${state.onlyInGame} nur im Spiel"),
                    tr("Take into pack", "Ins Pack holen"), actions.onTakeIntoPack, extra.warning, Icons.ArrowLeft)
                when (val n = state.notInGame) {
                    null -> Quiet(tr("comparing …", "vergleiche …"))
                    0 -> if (state.onlyInGame == 0) InSync()
                    else -> Step(trn(n, "1 not in the game", "$n not in the game", "1 nicht im Spiel", "$n nicht im Spiel"),
                        tr("Export", "Exportieren"), actions.onExport, MaterialTheme.colorScheme.secondary, Icons.ChevronRight)
                }
            }
        }
        // Pack
        Station(Icons.Package, "Pack",
            if (state.planned > 0) trn(state.planned, "1 change planned", "${state.planned} changes planned", "1 Änderung geplant", "${state.planned} Änderungen geplant") else tr("up to date", "aktuell"),
            null, actions.onReviewPlanned, highlight = state.planned > 0)
        Link {
            when {
                !state.tracked -> Step(tr("No history yet", "Noch kein Verlauf"), tr("Set up", "Einrichten"), actions.onSetUpOnline, extra.muted)
                state.notSaved > 0 -> Step(trn(state.notSaved, "1 file not saved", "${state.notSaved} files not saved", "1 Datei nicht gesichert", "${state.notSaved} Dateien nicht gesichert"),
                    tr("Save", "Sichern"), actions.onSave, extra.warning, Icons.ChevronRight)
                else -> InSync()
            }
        }
        // Saved
        Station(Icons.GitCommitHorizontal, tr("Saved", "Gesichert"), tr("history", "Verlauf"), null, actions.onSave, dim = !state.tracked)
        Link {
            when {
                !state.tracked -> Quiet("")
                !state.hasRemote -> Step(tr("Not online", "Nicht online"), tr("Set up", "Einrichten"), actions.onSetUpOnline, extra.muted)
                else -> {
                    if (state.incoming > 0) Step(trn(state.incoming, "1 new from others", "${state.incoming} new from others", "1 neu von anderen", "${state.incoming} neu von anderen"),
                        tr("Get", "Holen"), actions.onGetNew, MaterialTheme.colorScheme.secondary, Icons.ArrowLeft)
                    if (state.notShared > 0) Step(trn(state.notShared, "1 not shared", "${state.notShared} not shared", "1 nicht geteilt", "${state.notShared} nicht geteilt"),
                        tr("Share", "Teilen"), actions.onShare, MaterialTheme.colorScheme.primary, Icons.ChevronRight)
                    if (state.incoming == 0 && state.notShared == 0) InSync()
                }
            }
        }
        // Online
        Station(Icons.Upload, tr("Online", "Online"), if (state.hasRemote) "GitHub" else tr("not set up", "nicht eingerichtet"), null, actions.onSetUpOnline, dim = !state.hasRemote)
    }
}

@Composable
private fun Station(icon: ImageVector, title: String, value: String, sub: String?, onClick: () -> Unit, dim: Boolean = false, highlight: Boolean = false) {
    val extra = AppTheme.extra
    val color = if (dim) extra.subtle else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.clip(MaterialTheme.shapes.medium).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp)
            .widthIn(max = 220.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(32.dp).clip(MaterialTheme.shapes.small)
                .background(if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.background)
                .border(1.dp, if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, if (highlight) MaterialTheme.colorScheme.primary else color, 16.dp) }
        Column {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.subtle, fontWeight = FontWeight.SemiBold)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = color, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = extra.subtle, maxLines = 1) }
        }
    }
}

/** The connection between two stations: a line with what's pending on it. */
@Composable
private fun RowScope.Link(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun Step(label: String, action: String?, onClick: () -> Unit, color: Color = AppTheme.extra.muted, icon: ImageVector? = null) {
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface).border(1.dp, color.copy(alpha = 0.45f), CircleShape)
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { AppIcon(it, color, 12.dp) }
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
        action?.let { Text("· $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}

@Composable
private fun InSync() {
    Box(Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center) { AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 12.dp) }
}

@Composable
private fun Quiet(text: String) {
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle,
        modifier = Modifier.background(MaterialTheme.colorScheme.surface).padding(horizontal = 6.dp))
}
