package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.share.Sharing
import dev.visualpakku.core.share.UploadDecision
import dev.visualpakku.core.share.UploadGuard
import dev.visualpakku.core.share.Visibility
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme

/**
 * Before an upload with files whose own information doesn't allow sharing. Public (or not known to
 * be private): not uploaded; link them to a source, keep them on this computer, or cancel. Private:
 * uploaded once the user confirms they have the right to share them.
 */
@Composable
fun UploadCheckDialog(request: UploadGuard.Request, onAnswer: (UploadGuard.Answer) -> Unit) {
    val extra = AppTheme.extra
    val ask = request.decision == UploadDecision.ASK
    val n = request.files.size
    var confirmed by remember(request) { mutableStateOf(false) }
    Modal({ onAnswer(UploadGuard.Answer.Cancel) }, width = 600.dp) {
        DialogTitle(if (ask) S.filesDont(n)
            else S.notUploaded)
        val body = when {
            ask -> S.accordingTheir(n, request.repoName)
            request.visibility.visibility == Visibility.PUBLIC -> S.publicVisual(request.repoName)
            else -> (request.visibility.why?.let { "$it " } ?: "") + S.visualPakkuDoesnt
        }
        Text(body)
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            request.files.forEach { f ->
                val s = f.sharing as? Sharing.NotShareable
                Row(Modifier.fillMaxWidth().slot(focused = false).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(f.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.weight(0.01f))
                    WithTooltip(f.sharing.label) {
                        Text(s?.short ?: f.sharing.label, style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (ask) Row(Modifier.fillMaxWidth().clickable { confirmed = !confirmed }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(confirmed, { confirmed = it })
            Text(S.iHave)
        }
        else Text(S.keepThemComputerOnly,
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        Text(S.checkBased,
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = { onAnswer(UploadGuard.Answer.Cancel) }) { Text(S.cancel) }
            if (ask) BlockButton(enabled = confirmed, onClick = { onAnswer(UploadGuard.Answer.Confirm) }) { Text(S.upload) }
            else {
                BlockButton(variant = BlockVariant.Secondary, onClick = { onAnswer(UploadGuard.Answer.KeepLocal) }) {
                    Text(S.keepThemComputer)
                }
                BlockButton(onClick = { onAnswer(UploadGuard.Answer.LinkSources) }) { Text(S.linkSource) }
            }
        }
    }
}
