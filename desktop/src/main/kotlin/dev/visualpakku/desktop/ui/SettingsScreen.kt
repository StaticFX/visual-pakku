package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.config.CurseForgeKey
import dev.visualpakku.core.update.AppVersion
import dev.visualpakku.desktop.i18n.I18n
import dev.visualpakku.desktop.i18n.Language
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.state.UpdateState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Pixel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

/** The settings' tabs, in rail order. */
enum class SettingsTab { GENERAL, ACCOUNTS, STORAGE, MISC }

/** Your own Git server as the settings show it: what kind, where, and who you are there. */
class GitServerInfo(val kind: dev.visualpakku.core.git.GitServerKind, val name: String, val webUrl: String, val login: String)

/** A folder Visual Pakku fills by itself and can rebuild, shown with its size and a way to empty it. */
class CacheDir(val title: String, val body: String, val dir: Path)

/**
 * Settings over the whole window, in the setup's clothes: "Visual Pakku / Settings" with Close on
 * the right, a rail with General, Accounts, Storage and Misc on the left, the tab's cards on the
 * right. Every change applies at once (there is no Save); Esc closes.
 */
@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    // general
    onLanguage: (Language) -> Unit,
    autoModUpdates: Boolean, onAutoModUpdates: (Boolean) -> Unit,
    updateState: UpdateState, appAutoCheck: Boolean, onAppAutoCheck: (Boolean) -> Unit, onCheckApp: () -> Unit,
    // accounts
    githubLogin: String?, githubSource: String?, onGitHubLogin: () -> Unit, onGitHubLogout: () -> Unit,
    config: AppConfig, currentKey: String, onSaveKey: suspend (String) -> Unit, onOpenUrl: (String) -> Unit,
    gitServer: GitServerInfo? = null,
    onConnectServer: suspend (dev.visualpakku.core.git.GitServerKind, String, String) -> String? = { _, _, _ -> null },
    onDisconnectServer: () -> Unit = {},
    gitTransport: dev.visualpakku.core.git.GitTransport = dev.visualpakku.core.git.GitTransport.AUTO,
    onGitTransport: (dev.visualpakku.core.git.GitTransport) -> Unit = {},
    /** Looks for the installed git (runs a process, called off the UI thread). */
    findGit: () -> dev.visualpakku.core.git.GitCli? = { null },
    // storage
    packDir: Path, onPickPackDir: () -> Unit, dataDir: Path, caches: List<CacheDir>, onReveal: (Path) -> Unit,
    // misc
    logsDir: Path?, onOpenLog: () -> Unit, onShowTour: () -> Unit,
    initialTab: SettingsTab = SettingsTab.GENERAL,
) {
    var tab by remember { mutableStateOf(initialTab) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val extra = AppTheme.extra
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false }
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        // the same header as the guide's setup, with the way out on the right
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogoIcon(26.dp)
            Spacer(Modifier.width(10.dp))
            Text("Visual Pakku", fontFamily = Pixel, fontSize = 18.sp)
            Text("  /  ", color = extra.subtle)
            Text(tr("Settings", "Einstellungen"), fontFamily = Pixel, fontSize = 18.sp, color = extra.muted)
            Spacer(Modifier.weight(1f))
            TextLink(tr("Close", "Schließen"), onClose, Icons.X)
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.weight(1f)) {
            Column(Modifier.width(232.dp).fillMaxHeight().clip(MaterialTheme.shapes.large).background(extra.card).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RailTab(Icons.Settings, tr("General", "Allgemein"), tab == SettingsTab.GENERAL) { tab = SettingsTab.GENERAL }
                RailTab(Icons.User, tr("Accounts", "Konten"), tab == SettingsTab.ACCOUNTS) { tab = SettingsTab.ACCOUNTS }
                RailTab(Icons.HardDrive, tr("Storage", "Speicher"), tab == SettingsTab.STORAGE) { tab = SettingsTab.STORAGE }
                RailTab(Icons.Ellipsis, tr("Misc", "Sonstiges"), tab == SettingsTab.MISC) { tab = SettingsTab.MISC }
                Spacer(Modifier.weight(1f))
                Text(tr("Changes apply right away.", "Änderungen gelten sofort."), style = MaterialTheme.typography.bodySmall, color = extra.subtle,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp))
            }
            Spacer(Modifier.width(28.dp))
            AnimatedContent(tab, Modifier.weight(1f).fillMaxHeight(),
                transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { t ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Column(Modifier.centered(TourWidth).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        when (t) {
                            SettingsTab.GENERAL -> GeneralTab(onLanguage, autoModUpdates, onAutoModUpdates, updateState, appAutoCheck, onAppAutoCheck, onCheckApp)
                            SettingsTab.ACCOUNTS -> {
                                AccountsTab(githubLogin, githubSource, onGitHubLogin, onGitHubLogout, config, currentKey, onSaveKey, onOpenUrl)
                                GitServerCard(gitServer, onConnectServer, onDisconnectServer, onOpenUrl)
                                GitTransportCard(gitTransport, onGitTransport, findGit)
                            }
                            SettingsTab.STORAGE -> StorageTab(packDir, onPickPackDir, dataDir, caches, onReveal)
                            SettingsTab.MISC -> MiscTab(logsDir, onOpenLog, onReveal, onShowTour, onOpenUrl)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RailTab(icon: ImageVector, label: String, current: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(if (current) MaterialTheme.colorScheme.background.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(onClick = onClick).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (current) green else Color.Transparent))
        Row(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { AppIcon(icon, if (current) green else extra.subtle, 16.dp) }
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (current) MaterialTheme.colorScheme.onSurface else extra.muted,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

// -- building blocks --

/** A tab's title and one line under it, like a guide step's. */
@Composable
private fun TabTitle(title: String, body: String) = StepTitle(title, body)

/** A group of settings on one card, with a small heading. */
@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.extra.card).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        content()
    }
}

/** One setting: what it is and what it does on the left, its control on the right. */
@Composable
private fun SettingRow(title: String, body: String? = null, control: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted) }
        }
        control()
    }
}

@Composable
private fun CardDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)))

/** A path, shortened to ~ and quiet. */
@Composable
private fun PathText(path: Path, modifier: Modifier = Modifier) =
    Text(path.toString().replaceFirst(System.getProperty("user.home"), "~"), modifier, style = MaterialTheme.typography.bodySmall,
        color = AppTheme.extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)

// -- GENERAL --

@Composable
private fun GeneralTab(
    onLanguage: (Language) -> Unit, autoModUpdates: Boolean, onAutoModUpdates: (Boolean) -> Unit,
    updateState: UpdateState, appAutoCheck: Boolean, onAppAutoCheck: (Boolean) -> Unit, onCheckApp: () -> Unit,
) {
    TabTitle(tr("General", "Allgemein"), tr("How Visual Pakku looks and when it checks for news.", "Wie Visual Pakku aussieht und wann es nach Neuem sucht."))
    SettingsCard(tr("Language", "Sprache")) {
        SettingRow(tr("App language", "Sprache der App"), tr("Changes every text at once.", "Ändert sofort alle Texte.")) {
            Segmented(Language.entries, I18n.language, { it.label }, { lang -> I18n.language = lang; onLanguage(lang) })
        }
    }
    SettingsCard(tr("Mod updates", "Mod-Updates")) {
        SettingRow(tr("Check for mod updates automatically", "Automatisch nach Mod-Updates suchen"),
            tr("When you open a pack and its last check is more than 6 hours old.", "Wenn du ein Pack öffnest und die letzte Suche älter als 6 Stunden ist.")) {
            Switch(autoModUpdates, onAutoModUpdates)
        }
    }
    SettingsCard(tr("Visual Pakku updates", "Visual-Pakku-Updates")) {
        SettingRow(tr("Version ${AppVersion.current}", "Version ${AppVersion.current}"), when (updateState) {
            UpdateState.Checking -> tr("Checking…", "Prüfe…")
            UpdateState.UpToDate -> tr("You're up to date.", "Du bist auf dem neuesten Stand.")
            is UpdateState.Available -> tr("Version ${updateState.update.version} is available (see the banner at the top).", "Version ${updateState.update.version} ist verfügbar (siehe Banner oben).")
            is UpdateState.Downloading -> tr("Downloading ${updateState.update.version}…", "Lade ${updateState.update.version}…")
            is UpdateState.Ready -> tr("${updateState.update.version} is downloaded and ready to install.", "${updateState.update.version} ist geladen und bereit.")
            is UpdateState.Failed -> updateState.message
            UpdateState.Idle -> tr("Updates come from the GitHub releases of Visual Pakku.", "Updates kommen aus den GitHub-Releases von Visual Pakku.")
        }) {
            BlockButton(onClick = onCheckApp, variant = BlockVariant.Secondary,
                enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading) {
                if (updateState is UpdateState.Checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else Text(tr("Check now", "Jetzt prüfen"))
            }
        }
        CardDivider()
        SettingRow(tr("Check for updates automatically", "Automatisch nach Updates suchen"),
            tr("At startup, at most about once a day.", "Beim Start, höchstens etwa einmal am Tag.")) {
            Switch(appAutoCheck, onAppAutoCheck)
        }
    }
}

// -- ACCOUNTS --

@Composable
private fun AccountsTab(
    githubLogin: String?, githubSource: String?, onLogin: () -> Unit, onLogout: () -> Unit,
    config: AppConfig, currentKey: String, onSaveKey: suspend (String) -> Unit, onOpenUrl: (String) -> Unit,
) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    TabTitle(tr("Accounts", "Konten"), tr("All optional. Tokens and keys stay on this computer.", "Alles optional. Tokens und Keys bleiben auf diesem Computer."))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        AccountPanel(PixelIcons.GitHub, "GitHub",
            tr("Back up packs with full history, share them, work on them together.", "Packs mit Historie sichern, teilen und gemeinsam bearbeiten."),
            status = githubLogin?.let { tr("Signed in as @$it", "Angemeldet als @$it") + (githubSource?.let { s -> tr(" via $s", " über $s") } ?: "") }) {
            if (githubLogin != null) TextLink(tr("Sign out", "Abmelden"), onLogout)
            else BlockButton(onClick = onLogin) { IconLabel(Icons.User, tr("Sign in with GitHub", "Mit GitHub anmelden")) }
        }
        val keyStatus = when (config.keySource) {
            AppConfig.KeySource.NONE -> null
            AppConfig.KeySource.SETTINGS -> tr("Key saved", "Key gespeichert")
            AppConfig.KeySource.PAKKU_CLI -> tr("Using the Pakku CLI's key", "Nutzt den Key der Pakku CLI")
            AppConfig.KeySource.ENVIRONMENT -> tr("Key from ${AppConfig.ENV_CURSEFORGE_KEY}", "Key aus ${AppConfig.ENV_CURSEFORGE_KEY}")
            AppConfig.KeySource.FILE -> tr("Key from ${AppConfig.LOCAL_PROPERTIES}", "Key aus ${AppConfig.LOCAL_PROPERTIES}")
        }
        AccountPanel(PixelIcons.CurseForge, "CurseForge",
            tr("Search and add CurseForge mods and modpacks too. Without a key, Visual Pakku uses Modrinth.",
                "Auch CurseForge-Mods und -Modpacks suchen und hinzufügen. Ohne Key nutzt Visual Pakku Modrinth."),
            status = keyStatus) {
            CurseForgeKeyControl(config, currentKey, onSaveKey, onOpenUrl)
        }
    }
}

@Composable
private fun RowScope.AccountPanel(icon: PixelArt, title: String, body: String, status: String?, action: @Composable ColumnScope.() -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).background(extra.card).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PixelSlot(48.dp) { PixelIcon(icon, 32.dp, color = MaterialTheme.colorScheme.onSurface) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (status != null) AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 12.dp)
                    Text(status ?: tr("Not connected", "Nicht verbunden"), style = MaterialTheme.typography.bodySmall,
                        color = if (status != null) MaterialTheme.colorScheme.primary else extra.subtle)
                }
            }
        }
        Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        Spacer(Modifier.weight(1f))
        action()
    }
}

/** Enter, check and save a CurseForge key; or say where the key comes from when it can't be edited here. */
@Composable
private fun CurseForgeKeyControl(config: AppConfig, currentKey: String, onSave: suspend (String) -> Unit, onOpenUrl: (String) -> Unit) {
    val extra = AppTheme.extra
    val editable = config.keySource in setOf(AppConfig.KeySource.NONE, AppConfig.KeySource.SETTINGS, AppConfig.KeySource.PAKKU_CLI)
    if (!editable) {
        Text(tr("Set outside the app; change it there.", "Außerhalb der App gesetzt; dort ändern."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        return
    }
    var key by remember { mutableStateOf(currentKey) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput(key, { key = it; error = null; saved = false }, Modifier.weight(1f), secret = true,
                placeholder = if (config.keySource == AppConfig.KeySource.PAKKU_CLI) tr("Using the Pakku CLI key", "Nutzt den Key der Pakku CLI") else tr("Paste API key", "API-Key einfügen"))
            BlockButton(variant = BlockVariant.Secondary, enabled = key.isNotBlank() && key.trim() != currentKey && !checking, onClick = {
                checking = true
                scope.launch {
                    val problem = CurseForgeKey.verify(key)
                    if (problem == null) { onSave(key.trim()); saved = true } else error = problem
                    checking = false
                }
            }) { if (checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(tr("Check & save", "Prüfen & speichern")) }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        if (saved) Text(tr("The key works and is saved.", "Der Key funktioniert und ist gespeichert."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextLink(tr("Where do I get a key?", "Wo bekomme ich einen Key?"), { onOpenUrl(CurseForgeKey.CONSOLE_URL) }, Icons.ExternalLink)
            if (config.keySource == AppConfig.KeySource.SETTINGS) TextLink(tr("Remove key", "Key entfernen"), {
                scope.launch { onSave(""); key = ""; saved = false }
            }, color = extra.muted)
        }
    }
}

// -- your own Git server --

/**
 * Gitea/Forgejo or GitLab next to GitHub: kind, address and a personal access token. "Connect"
 * asks the server who the token belongs to before anything is saved. Once connected, packs whose
 * remote is on this server use it, and new repos can go there.
 */
@Composable
private fun GitServerCard(
    server: GitServerInfo?, onConnect: suspend (dev.visualpakku.core.git.GitServerKind, String, String) -> String?,
    onDisconnect: () -> Unit, onOpenUrl: (String) -> Unit,
) {
    val extra = AppTheme.extra
    val kinds = listOf(dev.visualpakku.core.git.GitServerKind.GITEA, dev.visualpakku.core.git.GitServerKind.GITLAB)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PixelSlot(48.dp) { AppIcon(Icons.Server, MaterialTheme.colorScheme.onSurface, 26.dp) }
            Column(Modifier.weight(1f)) {
                Text(tr("Your own Git server", "Eigener Git-Server"), style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (server != null) AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 12.dp)
                    Text(server?.let { tr("Connected as @${it.login} on ${it.name}", "Verbunden als @${it.login} auf ${it.name}") } ?: tr("Not connected", "Nicht verbunden"),
                        style = MaterialTheme.typography.bodySmall, color = if (server != null) MaterialTheme.colorScheme.primary else extra.subtle)
                }
            }
            if (server != null) TextLink(tr("Disconnect", "Trennen"), onDisconnect)
        }
        Text(tr("Gitea, Forgejo or GitLab, next to GitHub. Packs on this server use it for pushing and pulling, and new repos can go there.",
            "Gitea, Forgejo oder GitLab, zusätzlich zu GitHub. Packs auf diesem Server nutzen ihn zum Hoch- und Runterladen, und neue Repos können dort landen."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (server != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextLink(tr("Open ${server.name}", "${server.name} öffnen"), { onOpenUrl(server.webUrl) }, Icons.ExternalLink)
            }
            return@Column
        }
        var kind by remember { mutableStateOf(kinds.first()) }
        var url by remember { mutableStateOf("") }
        var token by remember { mutableStateOf("") }
        var checking by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        SettingRow(tr("Kind", "Art")) { Segmented(kinds, kind, { it.label }, { kind = it; error = null }) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput(url, { url = it; error = null }, Modifier.weight(1f), placeholder = if (kind == dev.visualpakku.core.git.GitServerKind.GITLAB) "https://gitlab.example.com" else "https://git.example.com")
            TextInput(token, { token = it; error = null }, Modifier.weight(1f), placeholder = tr("Personal access token", "Persönlicher Zugriffstoken"), secret = true)
            BlockButton(enabled = url.isNotBlank() && token.isNotBlank() && !checking, onClick = {
                checking = true
                scope.launch { error = onConnect(kind, url.trim(), token.trim()); checking = false }
            }) { if (checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(tr("Connect", "Verbinden")) }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        val tokenPage = url.trim().takeIf { it.isNotBlank() }?.let { runCatching { dev.visualpakku.core.git.GitHost.server(kind, it).tokenPageUrl }.getOrNull() }
        Text(if (kind == dev.visualpakku.core.git.GitServerKind.GITLAB) tr("The token needs the scopes api and write_repository.", "Der Token braucht die Scopes api und write_repository.")
            else tr("The token needs read and write access to repositories and your user.", "Der Token braucht Lese- und Schreibrechte für Repositorys und deinen Benutzer."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        if (tokenPage != null) TextLink(tr("Make a token on the server", "Token auf dem Server anlegen"), { onOpenUrl(tokenPage) }, Icons.ExternalLink)
    }
}

/**
 * How packs reach their remote by default. Automatic uses the installed git for SSH remotes and
 * hosts without a token, the built-in way otherwise; a repo can pick its own in its Git tab.
 */
@Composable
private fun GitTransportCard(current: dev.visualpakku.core.git.GitTransport, onChange: (dev.visualpakku.core.git.GitTransport) -> Unit,
                             findGit: () -> dev.visualpakku.core.git.GitCli?) {
    val extra = AppTheme.extra
    var selected by remember { mutableStateOf(current) }
    // null: still looking; else found or not
    var found by remember { mutableStateOf<Result<dev.visualpakku.core.git.GitCli?>?>(null) }
    LaunchedEffect(Unit) { found = withContext(Dispatchers.IO) { runCatching { findGit() } } }
    val git = found?.getOrNull()
    SettingsCard(tr("Git transfer", "Git-Übertragung")) {
        SettingRow(tr("How packs reach their remote", "Wie Packs ihr Remote erreichen"), when (selected) {
            dev.visualpakku.core.git.GitTransport.AUTO -> tr("Your installed git for SSH remotes and servers without a token, the built-in way with the token otherwise.",
                "Dein installiertes git für SSH-Remotes und Server ohne Token, sonst der eingebaute Weg mit Token.")
            dev.visualpakku.core.git.GitTransport.CLI -> tr("Always your installed git: your SSH keys, credential helpers and proxy settings.",
                "Immer dein installiertes git: deine SSH-Keys, Credential-Helper und Proxy-Einstellungen.")
            dev.visualpakku.core.git.GitTransport.BUILTIN -> tr("Always the built-in way over HTTPS with the token from above. No installed git needed.",
                "Immer der eingebaute Weg über HTTPS mit dem Token von oben. Kein installiertes git nötig.")
        }) {
            Segmented(dev.visualpakku.core.git.GitTransport.entries, selected, ::transportLabel, { selected = it; onChange(it) })
        }
        CardDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                found == null -> { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp); Text(tr("Looking for git…", "Suche git…"), style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
                git != null -> {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                    Text(tr("git ${git.version} found", "git ${git.version} gefunden"), style = MaterialTheme.typography.bodySmall)
                    Text(git.executable, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                else -> {
                    AppIcon(Icons.Info, extra.warning, 14.dp)
                    Text(tr("No installed git found: packs use the built-in way.", "Kein installiertes git gefunden: Packs nutzen den eingebauten Weg."),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
        }
        Text(tr("Each pack can choose differently in its Git tab. Commits through your git use the name and email from your git config.",
            "Jedes Pack kann im Git-Tab anders wählen. Commits über dein git tragen Name und E-Mail aus deiner git config."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}

// -- STORAGE --

@Composable
private fun StorageTab(packDir: Path, onPickPackDir: () -> Unit, dataDir: Path, caches: List<CacheDir>, onReveal: (Path) -> Unit) {
    val extra = AppTheme.extra
    val scope = rememberCoroutineScope()
    // sizes are measured off the UI thread; null while measuring
    val sizes = remember { mutableStateMapOf<Path, Long?>() }
    var clearing by remember { mutableStateOf<Path?>(null) }
    suspend fun measure(dir: Path) { sizes[dir] = withContext(Dispatchers.IO) { sizeOf(dir) } }
    LaunchedEffect(caches) { caches.forEach { sizes[it.dir] = null }; caches.forEach { measure(it.dir) } }

    TabTitle(tr("Storage", "Speicher"), tr("Where your packs live and what Visual Pakku keeps to be fast.", "Wo deine Packs liegen und was Visual Pakku zwischenspeichert, um schnell zu sein."))
    SettingsCard(tr("Folders", "Ordner")) {
        SettingRow(tr("New packs", "Neue Packs"), tr("Where new and imported packs are created. Existing packs stay where they are.",
            "Wo neue und importierte Packs angelegt werden. Bestehende Packs bleiben, wo sie sind.")) {
            TextLink(tr("Open", "Öffnen"), { onReveal(packDir) })
            TextLink(tr("Change…", "Ändern…"), onPickPackDir)
        }
        PathText(packDir)
        CardDivider()
        SettingRow(tr("App data", "App-Daten"), tr("Settings, your pack list, caches and logs.", "Einstellungen, deine Pack-Liste, Caches und Logs.")) {
            TextLink(tr("Open", "Öffnen"), { onReveal(dataDir) })
        }
        PathText(dataDir)
    }
    val total = caches.sumOf { sizes[it.dir] ?: 0L }
    val measuring = caches.any { sizes[it.dir] == null }
    // which cache the pointer is on (in the bar or its row): the others step back
    var focusCache by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(tr("Caches", "Caches"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (measuring) "…" else sizeLabel(total), fontFamily = Pixel, fontSize = 20.sp)
        }
        CacheBar(caches.map { sizes[it.dir] ?: 0L }, focusCache) { focusCache = it }
        Text(tr("Safe to clear: Visual Pakku fetches again what it needs, which may take a moment the next time.",
            "Gefahrlos zu leeren: Visual Pakku holt sich das Nötige neu, das dauert beim nächsten Mal etwas länger."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        caches.forEachIndexed { i, c ->
            CardDivider()
            val size = sizes[c.dir]
            val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            LaunchedEffect(hovered) { if (hovered) focusCache = i else if (focusCache == i) focusCache = null }
            Row(Modifier.fillMaxWidth().hoverable(interaction), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // the row is the bar's legend: its colour, then name and what it holds
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp))   // an empty cache has no segment: its swatch is only an outline
                    .then(if ((size ?: 0L) > 0L) Modifier.background(cacheColors[i % cacheColors.size])
                        else Modifier.border(1.dp, cacheColors[i % cacheColors.size], RoundedCornerShape(3.dp))))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(c.title)
                    Text(c.body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                Text(size?.let(::sizeLabel) ?: "…", style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    modifier = Modifier.widthIn(min = 64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                TextLink(tr("Clear", "Leeren"), {
                    clearing = c.dir
                    scope.launch {
                        withContext(Dispatchers.IO) { clearDir(c.dir) }
                        measure(c.dir); clearing = null
                    }
                }, enabled = clearing == null && (size ?: 0L) > 0L)
            }
        }
        CardDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, enabled = clearing == null && total > 0L, onClick = {
                scope.launch {
                    caches.forEach { c -> clearing = c.dir; withContext(Dispatchers.IO) { clearDir(c.dir) }; measure(c.dir) }
                    clearing = null
                }
            }) { Text(tr("Clear all caches", "Alle Caches leeren")) }
        }
    }
}

/**
 * The caches' four series, one hue each in a fixed order (blue, orange, aqua, yellow): the validated
 * dark steps of the categorical palette, checked against the card (#242424) for colour-blind
 * separation between neighbours and 3:1 contrast. Identity never rests on colour alone: every
 * segment has its row (swatch, name, size) below and a tooltip.
 */
private val cacheColors = listOf(Color(0xFF3987E5), Color(0xFFD95926), Color(0xFF199E70), Color(0xFFC98500))

/**
 * One bar, split by share: 2dp card-coloured gaps between the segments, rounded only at the bar's
 * two ends, every non-empty cache at least a sliver wide. Widths ease when a cache is cleared.
 * Hovering a segment (or its row) lifts it and dims the rest.
 */
@Composable
private fun CacheBar(sizes: List<Long>, focus: Int?, onFocus: (Int?) -> Unit) {
    val total = sizes.sum()
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    BoxWithConstraints(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(4.dp)).background(if (total == 0L) track else Color.Transparent)) {
        if (total == 0L) return@BoxWithConstraints
        val gap = 2.dp
        val shown = sizes.withIndex().filter { it.value > 0 }
        val room = maxWidth - gap * (shown.size - 1).coerceAtLeast(0)
        val sliver = 4.dp
        // shares, with a minimum so a tiny cache stays visible; the rest is shared out by size
        val small = shown.filter { room * (it.value / total.toFloat()) < sliver }
        val bigTotal = shown.filter { it !in small }.sumOf { it.value }.coerceAtLeast(1)
        val rest = room - sliver * small.size
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            shown.forEach { (i, v) ->
                val target = if (shown.any { it.index == i } && small.any { it.index == i }) sliver else rest * (v / bigTotal.toFloat())
                val w by androidx.compose.animation.core.animateDpAsState(target, androidx.compose.animation.core.tween(Motion.LONG, easing = Motion.Emphasized))
                val dim by androidx.compose.animation.core.animateFloatAsState(if (focus == null || focus == i) 1f else 0.35f, androidx.compose.animation.core.tween(Motion.SHORT))
                val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                LaunchedEffect(hovered) { if (hovered) onFocus(i) else if (focus == i) onFocus(null) }
                WithTooltip("${sizeLabel(v)} · ${"%.0f".format(v * 100.0 / total)} %") {
                    Box(Modifier.width(w).fillMaxHeight().hoverable(interaction).background(cacheColors[i % cacheColors.size].copy(alpha = dim)))
                }
            }
        }
    }
}

private fun sizeOf(dir: Path): Long = runCatching {
    if (!Files.exists(dir)) 0L else Files.walk(dir).use { s -> s.filter { Files.isRegularFile(it) }.mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }.sum() }
}.getOrDefault(0L)

/** Empties [dir] (keeps the folder itself). */
private fun clearDir(dir: Path) {
    if (!Files.isDirectory(dir)) return
    Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).filter { it != dir }.forEach { runCatching { Files.deleteIfExists(it) } } }
}

private fun sizeLabel(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.0f MB".format(bytes / 1024.0 / 1024.0)
    else -> "%.1f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
}

// -- MISC --

@Composable
private fun MiscTab(logsDir: Path?, onOpenLog: () -> Unit, onReveal: (Path) -> Unit, onShowTour: () -> Unit, onOpenUrl: (String) -> Unit) {
    val repo = "https://github.com/${dev.visualpakku.core.update.Updater.REPO}"
    TabTitle(tr("Misc", "Sonstiges"), tr("The tour, help when something goes wrong, and about the app.", "Die Tour, Hilfe wenn etwas schiefgeht, und über die App."))
    SettingsCard(tr("Welcome", "Willkommen")) {
        SettingRow(tr("Tour and instance import", "Tour und Instanz-Import"), tr("Watch the tour again or bring in more launcher instances.",
            "Die Tour nochmal ansehen oder weitere Launcher-Instanzen holen.")) {
            BlockButton(onClick = onShowTour, variant = BlockVariant.Secondary) { IconLabel(Icons.Play, tr("Show again", "Erneut zeigen")) }
        }
    }
    if (logsDir != null) SettingsCard(tr("When something goes wrong", "Wenn etwas schiefgeht")) {
        SettingRow(tr("Log files", "Log-Dateien"), tr("Attach the latest one when you report a problem.", "Hänge die neueste an, wenn du ein Problem meldest.")) {
            TextLink(tr("Open log", "Log öffnen"), onOpenLog)
            TextLink(tr("Open folder", "Ordner öffnen"), { onReveal(logsDir) })
        }
        CardDivider()
        SettingRow(tr("Report a problem", "Problem melden"), tr("Opens the issue tracker on GitHub.", "Öffnet den Issue-Tracker auf GitHub.")) {
            TextLink(tr("GitHub issues", "GitHub-Issues"), { onOpenUrl("$repo/issues") }, Icons.ExternalLink)
        }
    }
    SettingsCard(tr("About", "Über")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppLogoIcon(40.dp)
            Column(Modifier.weight(1f)) {
                Text("Visual Pakku", fontFamily = Pixel, fontSize = 18.sp)
                Text(tr("Version ${AppVersion.current} · built on Pakku", "Version ${AppVersion.current} · baut auf Pakku auf"),
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            TextLink(tr("Source code", "Quellcode"), { onOpenUrl(repo) }, Icons.ExternalLink)
            TextLink(tr("Release notes", "Versionshinweise"), { onOpenUrl(dev.visualpakku.core.update.Updater.RELEASES_URL) }, Icons.ExternalLink)
            TextLink(tr("License", "Lizenz"), { onOpenUrl("$repo/blob/main/LICENSE") }, Icons.ExternalLink)
            TextLink(tr("Third-party notices", "Drittanbieter-Hinweise"), { onOpenUrl("$repo/blob/main/THIRD_PARTY_NOTICES.md") }, Icons.ExternalLink)
        }
    }
}
