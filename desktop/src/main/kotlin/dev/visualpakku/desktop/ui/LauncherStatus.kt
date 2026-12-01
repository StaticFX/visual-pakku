package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.launchers.LauncherControl
import dev.visualpakku.core.launchers.LauncherState
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Launchers on this computer; null in previews/tests (no status shown). */
val LocalLaunchers = staticCompositionLocalOf<LauncherControl?> { null }

/** Live state of a launcher, re-checked every few seconds while on screen. */
@Composable
fun rememberLauncherState(kind: LauncherKind): LauncherState? {
    val control = LocalLaunchers.current ?: return null
    val state by produceState<LauncherState?>(null, kind, control) {
        while (true) {
            value = withContext(Dispatchers.IO) { control.state(kind) }
            delay(3_000)
        }
    }
    return state
}

/** "● Running" / "Closed" / "Not installed". */
@Composable
fun LauncherStatePill(state: LauncherState?) {
    if (state == null) return
    val extra = AppTheme.extra
    val (color, label) = when (state) {
        LauncherState.RUNNING -> MaterialTheme.colorScheme.primary to tr("Running", "Läuft")
        LauncherState.CLOSED -> extra.muted to tr("Closed", "Geschlossen")
        LauncherState.NOT_INSTALLED -> extra.subtle to tr("Not installed", "Nicht installiert")
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (state == LauncherState.RUNNING) color else Color.Transparent)
            .then(if (state != LauncherState.RUNNING) Modifier.background(color.copy(alpha = 0.35f)) else Modifier))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** Launcher name chip; a live dot shows when the launcher is running. */
@Composable
fun LauncherChip(kind: LauncherKind) {
    val running = rememberLauncherState(kind) == LauncherState.RUNNING
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Pill(kind.displayName, launcherColor(kind))
        if (running) WithTooltip(tr("${kind.displayName} is running", "${kind.displayName} läuft")) {
            Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}
