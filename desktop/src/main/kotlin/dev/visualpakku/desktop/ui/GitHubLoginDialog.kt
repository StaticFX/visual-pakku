package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.desktop.state.LoginState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** Shown while the GitHub device flow runs: the code to enter on github.com. */
@Composable
fun GitHubLoginDialog(state: LoginState, onOpen: (String) -> Unit, onRetry: () -> Unit, onCancel: () -> Unit) {
    if (state == LoginState.Idle) return
    Modal(onCancel, width = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(Icons.Link2, MaterialTheme.colorScheme.primary, 22.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Sign in with GitHub", "Mit GitHub anmelden"), style = MaterialTheme.typography.titleLarge)
        }
        when (state) {
            LoginState.Starting -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text(tr("Connecting to GitHub …", "Verbinde mit GitHub …"), color = AppTheme.extra.muted)
            }
            is LoginState.WaitingForUser -> {
                Text(tr("Enter this code on GitHub and confirm access:", "Gib diesen Code auf GitHub ein und bestätige den Zugriff:"), color = AppTheme.extra.muted)
                Box(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.extra.card).padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(state.code.userCode, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                        color = MaterialTheme.colorScheme.primary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = {
                        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(state.code.userCode), null)
                    }) { IconLabel(Icons.Check, tr("Copy code", "Code kopieren")) }
                    BlockButton(onClick = { onOpen(state.code.verificationUri) }) {
                        IconLabel(Icons.ChevronRight, tr("Open GitHub", "GitHub öffnen"))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Waiting for confirmation …", "Warte auf Bestätigung …"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                }
            }
            is LoginState.Failed -> {
                WarningText(state.message)
                BlockButton(onClick = onRetry) { IconLabel(Icons.RefreshCw, tr("Try again", "Erneut versuchen")) }
            }
            LoginState.Idle -> Unit
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) }
        }
    }
}
