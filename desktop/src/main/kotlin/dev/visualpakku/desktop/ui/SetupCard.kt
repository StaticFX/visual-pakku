package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.config.CurseForgeKey
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.launch

/**
 * First-run helper on the home page: connect GitHub and add a CurseForge key. Both optional;
 * the whole card can be skipped and everything stays available in Settings.
 */
@Composable
fun SetupCard(
    githubLogin: String?,
    githubSource: String?,
    onConnectGitHub: () -> Unit,
    curseForgeSource: String?,
    onSaveCurseForgeKey: suspend (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.secondary
    val extra = AppTheme.extra
    val allDone = githubLogin != null && curseForgeSource != null
    Column(
        modifier.fillMaxWidth().padding(bottom = 22.dp).clip(MaterialTheme.shapes.large)
            .background(accent.copy(alpha = 0.08f)).border(1.dp, accent.copy(alpha = 0.35f), MaterialTheme.shapes.large)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (allDone) tr("You're all set", "Alles eingerichtet") else tr("Set up Visual Pakku", "Visual Pakku einrichten"),
                    style = MaterialTheme.typography.titleLarge, color = accent)
                Text(tr("Both are optional. You can change them any time in Settings.", "Beides ist optional. Du kannst es jederzeit in den Einstellungen ändern."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            if (allDone) BlockButton(onClick = onDismiss) { IconLabel(Icons.Check, tr("Done", "Fertig")) }
            else TextButton(onClick = onDismiss) { Text(tr("Skip setup", "Überspringen")) }
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SetupStep(
                PixelIcons.GitBranch, "GitHub",
                tr("Back up your packs, share them and work on them together.", "Sichere deine Packs, teile sie und arbeite gemeinsam daran."),
                done = githubLogin?.let { tr("Connected as @$it", "Verbunden als @$it") + (githubSource?.let { s -> tr(" via $s", " über $s") } ?: "") },
            ) {
                BlockButton(onClick = onConnectGitHub) { IconLabel(Icons.Link2, tr("Connect GitHub", "GitHub verbinden")) }
            }
            SetupStep(
                PixelIcons.Anvil, "CurseForge",
                tr("Also search and add mods and modpacks from CurseForge.", "Auch Mods und Modpacks von CurseForge suchen und hinzufügen."),
                done = curseForgeSource?.let { tr("Key set ($it)", "Key gesetzt ($it)") },
            ) {
                CurseForgeKeyInput(onSaveCurseForgeKey, onOpenUrl)
            }
        }
    }
}

@Composable
private fun RowScope.SetupStep(
    icon: PixelArt, title: String, body: String, done: String?,
    action: @Composable () -> Unit,
) {
    val extra = AppTheme.extra
    Row(
        Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.medium).background(extra.card).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PixelSlot(56.dp) { PixelIcon(icon, 40.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                if (done != null) AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
            }
            Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            AnimatedContent(done) { d ->
                if (d != null) Text(d, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                else action()
            }
        }
    }
}

@Composable
private fun CurseForgeKeyInput(onSave: suspend (String) -> Unit, onOpenUrl: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextInput(key, { key = it; error = null }, Modifier.weight(1f), placeholder = tr("Paste API key", "API-Key einfügen"), secret = true)
            BlockButton(enabled = key.isNotBlank() && !checking, onClick = {
                checking = true
                scope.launch {
                    // Only keys that CurseForge accepts are saved.
                    val problem = CurseForgeKey.verify(key)
                    if (problem == null) onSave(key.trim()) else error = problem
                    checking = false
                }
            }) {
                if (checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(tr("Save", "Speichern"))
            }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Sign in, open \"API keys\", copy.", "Anmelden, \"API keys\" öffnen, kopieren."),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, modifier = Modifier.weight(1f))
            TextButton(onClick = { onOpenUrl(CurseForgeKey.CONSOLE_URL) }) { IconLabel(Icons.ExternalLink, tr("Get a key", "Key holen")) }
        }
    }
}
