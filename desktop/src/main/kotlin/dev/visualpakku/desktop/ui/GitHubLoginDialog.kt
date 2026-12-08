package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.desktop.state.LoginState
import dev.visualpakku.desktop.state.FoundAccount
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** Shown while the GitHub device flow runs: the code to enter on github.com. */
@Composable
fun GitHubLoginDialog(
    state: LoginState, onOpen: (String) -> Unit, onRetry: () -> Unit, onCancel: () -> Unit,
    onUseExisting: (FoundAccount) -> Unit = {}, onBrowserLogin: () -> Unit = {},
) {
    if (state == LoginState.Idle) return
    Modal(onCancel, width = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(10.dp))
            Text(S.signGitHub, style = MaterialTheme.typography.titleLarge)
        }
        when (state) {
            is LoginState.Choosing -> ChooseLogin(state, onUseExisting, onBrowserLogin, onRetry)
            LoginState.Starting -> LoadingState(S.connectingGitHub, Modifier.fillMaxWidth().height(120.dp))
            is LoginState.WaitingForUser -> {
                Text(S.enterCode, color = AppTheme.extra.muted)
                Box(
                    Modifier.fillMaxWidth().card().padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(state.code.userCode, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                        color = MaterialTheme.colorScheme.primary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = {
                        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(state.code.userCode), null)
                    }) { IconLabel(Icons.Check, S.copy) }
                    BlockButton(onClick = { onOpen(state.code.verificationUri) }) {
                        IconLabel(Icons.ChevronRight, S.openGitHub)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(S.waitingConfirmation, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                }
            }
            is LoginState.Failed -> {
                WarningText(state.message)
                BlockButton(onClick = onRetry) { IconLabel(Icons.RefreshCw, S.tryAgain) }
            }
            LoginState.Idle -> Unit
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onCancel) { Text(S.cancel) }
        }
    }
}

@Composable
internal fun ChooseLogin(state: LoginState.Choosing, onUse: (FoundAccount) -> Unit, onBrowser: () -> Unit, onRetry: () -> Unit) {
    val extra = AppTheme.extra
    val found = state.found
    if (found == null) {
        CheckingState(S.lookingGitHub, Modifier.fillMaxWidth().height(200.dp), compact = true)
        return
    }
    if (found.isNotEmpty()) {
        Text(S.foundComputer, color = extra.muted)
        found.forEach { a ->
            Row(
                Modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProjectIcon(a.user.avatarUrl, a.user.login, 36.dp, 18.dp)
                Column(Modifier.weight(1f)) {
                    Text("@" + a.user.login, fontWeight = FontWeight.SemiBold)
                    Text(S.from(a.login.source.displayName),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                BlockButton(onClick = { onUse(a) }) { Text(S.use) }
            }
        }
    } else {
        Text(
            S.noGitHub,
            fontWeight = FontWeight.SemiBold,
        )
        if (!state.browserAvailable) Text(
            S.signOnce,
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.browserAvailable) BlockButton(variant = if (found.isEmpty()) BlockVariant.Primary else BlockVariant.Secondary, onClick = onBrowser) {
            IconLabel(Icons.ExternalLink, S.signBrowser)
        }
        if (found.isEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = onRetry) { IconLabel(Icons.RefreshCw, S.searchAgain) }
    }
    Text(
        S.signStays,
        style = MaterialTheme.typography.bodySmall, color = extra.muted,
    )
}
