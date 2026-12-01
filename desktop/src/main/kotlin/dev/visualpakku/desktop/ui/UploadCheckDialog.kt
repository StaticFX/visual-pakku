package dev.visualpakku.desktop.ui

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
        DialogTitle(if (ask) trn(n, "1 file doesn't allow sharing", "$n files don't allow sharing", "1 Datei erlaubt kein Teilen", "$n Dateien erlauben kein Teilen")
            else tr("Not uploaded", "Nicht hochgeladen"))
        val body = when {
            ask -> trn(n, "According to its own information, 1 mod in this pack doesn't allow sharing. Everyone with access to ${request.repoName} can download it.",
                "According to their own information, $n mods in this pack don't allow sharing. Everyone with access to ${request.repoName} can download them.",
                "Laut eigenen Angaben erlaubt 1 Mod in diesem Pack kein Teilen. Alle mit Zugriff auf ${request.repoName} können ihn herunterladen.",
                "Laut eigenen Angaben erlauben $n Mods in diesem Pack kein Teilen. Alle mit Zugriff auf ${request.repoName} können sie herunterladen.")
            request.visibility.visibility == Visibility.PUBLIC -> tr("${request.repoName} is public. Visual Pakku doesn't upload mods whose own information doesn't allow sharing to public repositories.",
                "${request.repoName} ist öffentlich. Visual Pakku lädt Mods, die laut eigenen Angaben kein Teilen erlauben, nicht in öffentliche Repositories hoch.")
            else -> (request.visibility.why?.let { "$it " } ?: "") + tr("Visual Pakku doesn't upload mods whose own information doesn't allow sharing to public repositories.",
                "Visual Pakku lädt Mods, die laut eigenen Angaben kein Teilen erlauben, nicht in öffentliche Repositories hoch.")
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
            Text(tr("I have the right to share these files with everyone who has access to this repository.",
                "Ich habe das Recht, diese Dateien mit allen zu teilen, die Zugriff auf dieses Repository haben."))
        }
        else Text(tr("Keep them on this computer only: the pack still works here, others need to get these files another way.",
            "Nur auf diesem Computer behalten: Hier funktioniert das Pack weiter, andere müssen sich diese Dateien selbst besorgen."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        Text(tr("This check is based on what each mod declares and can be wrong. You're responsible for what you upload.",
            "Diese Prüfung beruht auf den Angaben der Mods und kann falsch sein. Du bist verantwortlich für das, was du hochlädst."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = { onAnswer(UploadGuard.Answer.Cancel) }) { Text(tr("Cancel", "Abbrechen")) }
            if (ask) BlockButton(enabled = confirmed, onClick = { onAnswer(UploadGuard.Answer.Confirm) }) { Text(tr("Upload", "Hochladen")) }
            else {
                BlockButton(variant = BlockVariant.Secondary, onClick = { onAnswer(UploadGuard.Answer.KeepLocal) }) {
                    Text(tr("Keep them on this computer only", "Nur auf diesem Computer behalten"))
                }
                BlockButton(onClick = { onAnswer(UploadGuard.Answer.LinkSources) }) { Text(tr("Link to a source", "Mit Quelle verknüpfen")) }
            }
        }
    }
}
