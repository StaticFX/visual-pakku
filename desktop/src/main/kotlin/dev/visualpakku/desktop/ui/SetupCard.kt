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
import dev.visualpakku.desktop.state.FoundAccount
import dev.visualpakku.desktop.state.LoginState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.launch

/** Slim home-page banner that leads into the setup wizard. */
@Composable
fun SetupBanner(onStart: () -> Unit, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.secondary
    Row(
        modifier.fillMaxWidth().padding(bottom = 22.dp).clip(MaterialTheme.shapes.large)
            .background(accent.copy(alpha = 0.08f)).border(1.dp, accent.copy(alpha = 0.35f), MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PixelSlot(40.dp) { PixelIcon(PixelIcons.GitHub, 26.dp, color = accent) }
        PixelSlot(40.dp) { PixelIcon(PixelIcons.CurseForge, 26.dp, color = accent) }
        Column(Modifier.weight(1f)) {
            Text(tr("Finish setting up Visual Pakku", "Visual Pakku fertig einrichten"), fontWeight = FontWeight.SemiBold, color = accent)
            Text(tr("Connect GitHub and CurseForge. Both are optional.", "GitHub und CurseForge verbinden. Beides ist optional."),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
        TextButton(onClick = onSkip) { Text(tr("Skip", "Überspringen")) }
        BlockButton(onClick = onStart) { IconLabel(Icons.ChevronRight, tr("Start setup", "Einrichten")) }
    }
}

/**
 * Setup wizard (same structure as Create / Import): GitHub, CurseForge, Done.
 * Every step can be skipped; everything stays available in Settings.
 */
@Composable
fun SetupWizard(
    githubLogin: String?,
    githubSource: String?,
    loginState: LoginState,
    onDetectGitHub: () -> Unit,
    onUseExisting: (FoundAccount) -> Unit,
    onBrowserLogin: () -> Unit,
    curseForgeSource: String?,
    onSaveCurseForgeKey: suspend (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onClose: () -> Unit,
    onFinish: () -> Unit,
    initialStep: Int = 0,
) {
    var step by remember { mutableStateOf(initialStep) }
    // Look for an existing GitHub login as soon as the GitHub step shows.
    LaunchedEffect(step, githubLogin) { if (step == 0 && githubLogin == null && loginState == LoginState.Idle) onDetectGitHub() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) BackLink(tr("Back", "Zurück")) { step-- } else BackLink(tr("Cancel", "Abbrechen"), onClose)
            Spacer(Modifier.width(8.dp))
            Text(tr("Set up Visual Pakku", "Visual Pakku einrichten"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            Stepper(listOf("GitHub", "CurseForge", tr("Done", "Fertig")), step, onStep = { if (it < step) step = it })
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = onFinish) { Text(tr("Skip setup", "Überspringen")) }
        }
        Spacer(Modifier.height(28.dp))

        AnimatedContent(step, transitionSpec = { with(Motion) { fadeThrough(1) } }, modifier = Modifier.weight(1f)) { s ->
            Column(Modifier.centered(620.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when (s) {
                    0 -> {
                        StepIntro(PixelIcons.GitHub, "GitHub",
                            tr("Keep your packs in a GitHub repository: a backup with full history, easy to share and to work on together.",
                                "Lege deine Packs in einem GitHub-Repository ab: Backup mit kompletter Historie, leicht zu teilen und gemeinsam zu bearbeiten."))
                        if (githubLogin != null) DoneLine(tr("Connected as @$githubLogin", "Verbunden als @$githubLogin") + (githubSource?.let { tr(" via $it", " über $it") } ?: ""))
                        else when (loginState) {
                            is LoginState.Choosing -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ChooseLogin(loginState, onUseExisting, onBrowserLogin, onDetectGitHub)
                            }
                            LoginState.Idle -> BlockButton(onClick = onDetectGitHub) { IconLabel(Icons.Search, tr("Look for a login", "Nach Anmeldung suchen")) }
                            else -> Text(tr("Finish signing in in the dialog …", "Anmeldung im Dialog abschließen …"), color = AppTheme.extra.muted)
                        }
                        StepButtons(done = githubLogin != null) { step = 1 }
                    }
                    1 -> {
                        StepIntro(PixelIcons.CurseForge, "CurseForge",
                            tr("With a CurseForge API key you can also search and add mods and modpacks from CurseForge. Without one, Visual Pakku uses Modrinth.",
                                "Mit einem CurseForge-API-Key kannst du auch Mods und Modpacks von CurseForge suchen und hinzufügen. Ohne Key nutzt Visual Pakku Modrinth."))
                        if (curseForgeSource != null) DoneLine(tr("Key set ($curseForgeSource)", "Key gesetzt ($curseForgeSource)"))
                        else {
                            NumberedSteps(listOf(
                                tr("Open the CurseForge console and sign in.", "Die CurseForge-Konsole öffnen und anmelden."),
                                tr("Go to \"API keys\" and copy your key.", "Zu \"API keys\" gehen und den Key kopieren."),
                                tr("Paste it here. It's checked and stored only on this computer.", "Hier einfügen. Er wird geprüft und nur auf diesem Computer gespeichert."),
                            ))
                            CurseForgeKeyInput(onSaveCurseForgeKey, onOpenUrl)
                        }
                        StepButtons(done = curseForgeSource != null) { step = 2 }
                    }
                    else -> {
                        Text(tr("That's it", "Das war's"), style = MaterialTheme.typography.headlineSmall)
                        SummaryLine(PixelIcons.GitHub, "GitHub", githubLogin?.let { "@$it" })
                        SummaryLine(PixelIcons.CurseForge, "CurseForge", curseForgeSource?.let { tr("Key set", "Key gesetzt") })
                        Text(tr("You can change both any time in Settings.", "Beides kannst du jederzeit in den Einstellungen ändern."),
                            style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            BlockButton(onClick = onFinish) { IconLabel(Icons.Check, tr("Finish", "Fertig")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepIntro(icon: PixelArt, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelSlot(76.dp) { PixelIcon(icon, 52.dp, color = MaterialTheme.colorScheme.secondary) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, color = AppTheme.extra.muted)
        }
    }
}

@Composable
private fun DoneLine(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 18.dp)
        Text(text, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun StepButtons(done: Boolean, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        if (done) BlockButton(onClick = onNext) { IconLabel(Icons.ChevronRight, tr("Continue", "Weiter")) }
        else TextButton(onClick = onNext) { Text(tr("Skip this step", "Diesen Schritt überspringen")) }
    }
}

@Composable
private fun NumberedSteps(lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.forEachIndexed { i, line ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(22.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }
                Text(line)
            }
        }
    }
}

@Composable
private fun SummaryLine(icon: PixelArt, title: String, value: String?) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PixelSlot(40.dp) { PixelIcon(icon, 26.dp, color = if (value != null) MaterialTheme.colorScheme.secondary else extra.subtle) }
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (value != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
            Text(value, color = MaterialTheme.colorScheme.primary)
        } else Text(tr("Skipped", "Übersprungen"), color = extra.subtle)
    }
}

@Composable
private fun CurseForgeKeyInput(onSave: suspend (String) -> Unit, onOpenUrl: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { onOpenUrl(CurseForgeKey.CONSOLE_URL) }) {
                IconLabel(Icons.ExternalLink, tr("Open console", "Konsole öffnen"))
            }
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
                if (checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(tr("Check & save", "Prüfen & speichern"))
            }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
    }
}
