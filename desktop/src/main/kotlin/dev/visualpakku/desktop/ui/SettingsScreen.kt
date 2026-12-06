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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.style.TextAlign
import dev.visualpakku.core.update.Updater

/** The settings' tabs, in rail order. */
enum class SettingsTab { GENERAL, ACCOUNTS, KEYBINDS, STORAGE, MISC }

/** A folder Visual Pakku fills by itself and can rebuild, shown with its size and a way to empty it. */
class CacheDir(val title: String, val body: String?, val dir: Path, val onClear: () -> Unit = {})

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
    /** Other Git servers with a saved token, and forgetting one. */
    tokenHosts: List<String> = emptyList(), onRemoveToken: (String) -> Unit = {},
    // storage
    packDir: Path, onPickPackDir: () -> Unit, dataDir: Path, caches: List<CacheDir>, onReveal: (Path) -> Unit,
    // misc
    logsDir: Path?, onOpenLog: () -> Unit, onShowTour: () -> Unit,
    // keybinds
    keybinds: MyKeybindsUi? = null,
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
                if (keybinds != null) RailTab(Icons.Keyboard, tr("Global keybinds", "Globale Keybinds"), tab == SettingsTab.KEYBINDS) { tab = SettingsTab.KEYBINDS }
                RailTab(Icons.HardDrive, tr("Storage", "Speicher"), tab == SettingsTab.STORAGE) { tab = SettingsTab.STORAGE }
                RailTab(Icons.Ellipsis, tr("Misc", "Sonstiges"), tab == SettingsTab.MISC) { tab = SettingsTab.MISC }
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
                                OtherServersCard(tokenHosts, onRemoveToken)
                            }
                            SettingsTab.KEYBINDS -> keybinds?.let { KeybindsTab(it) }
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

/** A tab's title, with an optional line under it, like a guide step's. */
@Composable
private fun TabTitle(title: String, body: String? = null) = StepTitle(title, body)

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
    TabTitle(tr("General", "Allgemein"))
    SettingsCard(tr("Language", "Sprache")) {
        SettingRow(tr("App language", "Sprache der App")) {
            Segmented(Language.entries, I18n.language, { it.label }, { lang -> I18n.language = lang; onLanguage(lang) })
        }
    }
    SettingsCard(tr("Mod updates", "Mod-Updates")) {
        SettingRow(tr("Check for mod updates automatically", "Automatisch nach Mod-Updates suchen"),
            tr("When you open a pack, at most every 6 hours.", "Beim Öffnen eines Packs, höchstens alle 6 Stunden.")) {
            Switch(autoModUpdates, onAutoModUpdates)
        }
    }
    SettingsCard(tr("Visual Pakku updates", "Visual-Pakku-Updates")) {
        SettingRow(tr("Version ${AppVersion.current}", "Version ${AppVersion.current}"), when (updateState) {
            UpdateState.Checking -> tr("Checking…", "Prüfe…")
            UpdateState.UpToDate -> tr("You're up to date.", "Du bist auf dem neuesten Stand.")
            is UpdateState.Available -> tr("Version ${updateState.update.version} is available.", "Version ${updateState.update.version} ist verfügbar.")
            is UpdateState.Downloading -> tr("Downloading ${updateState.update.version}…", "Lade ${updateState.update.version}…")
            is UpdateState.Ready -> tr("${updateState.update.version} is ready to install.", "${updateState.update.version} ist bereit zur Installation.")
            is UpdateState.Failed -> updateState.message
            UpdateState.Idle -> null
        }) {
            BlockButton(onClick = onCheckApp, variant = BlockVariant.Secondary,
                enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading) {
                if (updateState is UpdateState.Checking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CheckingIndicator(14.dp, androidx.compose.material3.LocalContentColor.current); Text(tr("Checking …", "Prüfe …")) }
                else Text(tr("Check now", "Jetzt prüfen"))
            }
        }
        CardDivider()
        SettingRow(tr("Check for updates automatically", "Automatisch nach Updates suchen")) {
            Switch(appAutoCheck, onAppAutoCheck)
        }
    }
}

// -- KEYBINDS --

/** The user's own keybinds and what to do with them; wired in Main. */
class MyKeybindsUi(
    val binds: Map<String, String>,
    val onSet: (action: String, value: String) -> Unit,
    val onRemove: (action: String) -> Unit,
    val onClear: () -> Unit,
    /** Actions the linked instances have, to give a key that isn't set yet. */
    val known: Set<String>,
    /** Launcher instances on this computer, to take keys from. */
    val instances: List<dev.visualpakku.core.instances.GameInstance>,
    val onImport: (dev.visualpakku.core.instances.GameInstance) -> Unit,
    val busy: Boolean,
)

@Composable
private fun KeybindsTab(k: MyKeybindsUi) {
    TabTitle(tr("Global keybinds", "Globale Keybinds"), tr("Managed by Visual Pakku. Packs import and export them on their Keybinds tab.",
        "Verwaltet von Visual Pakku. Packs importieren und exportieren sie auf ihrem Keybinds-Tab."))
    SettingsCard(tr("Import", "Import")) {
        SettingRow(tr("From an instance", "Aus einer Instanz"), tr("Reads its options.txt.", "Liest ihre options.txt.")) {
            InstancePicker(k.instances, k.onImport, Modifier.width(260.dp), enabled = !k.busy)
        }
    }
    KeyboardEditor(
        k.binds.map { (a, v) -> BoundAction(a, v, KeySource.MINE) } + (k.known - k.binds.keys).map { BoundAction(it, null, KeySource.GAME) },
        onSet = k.onSet,
        resetLabel = { b -> if (b.source == KeySource.MINE) tr("Remove from Global keybinds", "Aus globalen Keybinds entfernen") else null },
        onReset = { b -> k.onRemove(b.action) },
    )
    if (k.binds.isNotEmpty()) TextLink(tr("Clear Global keybinds", "Globale Keybinds leeren"), k.onClear, Icons.Trash2, color = AppTheme.extra.warning)
}

// -- ACCOUNTS --

@Composable
private fun AccountsTab(
    githubLogin: String?, githubSource: String?, onLogin: () -> Unit, onLogout: () -> Unit,
    config: AppConfig, currentKey: String, onSaveKey: suspend (String) -> Unit, onOpenUrl: (String) -> Unit,
) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    TabTitle(tr("Accounts", "Konten"), tr("Sign-ins and keys stay on this computer.", "Anmeldungen und Keys bleiben auf diesem Computer."))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        AccountPanel(PixelIcons.GitHub, "GitHub",
            tr("Back up your packs online and share them.", "Packs online sichern und teilen."),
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
            tr("Needed to search and add CurseForge mods and modpacks. Without a key, only Modrinth is used.",
                "Nötig, um CurseForge-Mods und -Modpacks zu suchen und hinzuzufügen. Ohne Key wird nur Modrinth genutzt."),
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
        Text(tr("Set outside the app. Change it there.", "Außerhalb der App gesetzt. Ändere es dort."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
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
            }) { if (checking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CheckingIndicator(14.dp, androidx.compose.material3.LocalContentColor.current); Text(tr("Checking …", "Prüfe …")) } else Text(tr("Check & save", "Prüfen & speichern")) }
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

/** Tokens saved for Git servers other than GitHub (added from a pack's History tab); each can be forgotten. */
@Composable
private fun OtherServersCard(hosts: List<String>, onRemove: (String) -> Unit) {
    val extra = AppTheme.extra
    SettingsCard(tr("Other servers", "Andere Server")) {
        Text(tr("Access tokens for servers other than GitHub, added from a pack's History tab. They're kept in your system's password store.",
            "Zugriffstokens für andere Server als GitHub, hinzugefügt im Verlauf-Tab eines Packs. Sie liegen im Passwortspeicher deines Systems."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (hosts.isEmpty()) Text(tr("No tokens saved.", "Keine Tokens gespeichert."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        hosts.forEach { h ->
            CardDivider()
            SettingRow(h, tr("Token saved", "Token gespeichert")) { TextLink(tr("Remove token", "Token entfernen"), { onRemove(h) }) }
        }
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

    TabTitle(tr("Storage", "Speicher"))
    SettingsCard(tr("Folders", "Ordner")) {
        SettingRow(tr("New packs", "Neue Packs"), tr("Existing packs stay where they are.", "Bestehende Packs bleiben, wo sie sind.")) {
            TextLink(tr("Open", "Öffnen"), { onReveal(packDir) })
            TextLink(tr("Change…", "Ändern…"), onPickPackDir)
        }
        PathText(packDir)
        CardDivider()
        SettingRow(tr("App data", "App-Daten")) {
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
        Text(tr("Safe to clear. Visual Pakku downloads what it needs again.",
            "Gefahrlos zu leeren. Visual Pakku lädt das Nötige neu herunter."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        caches.forEachIndexed { i, c ->
            CardDivider()
            val size = sizes[c.dir]
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            LaunchedEffect(hovered) { if (hovered) focusCache = i else if (focusCache == i) focusCache = null }
            Row(Modifier.fillMaxWidth().hoverable(interaction), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // the row is the bar's legend: its colour, then name and what it holds
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp))   // an empty cache has no segment: its swatch is only an outline
                    .then(if ((size ?: 0L) > 0L) Modifier.background(cacheColors[i % cacheColors.size])
                        else Modifier.border(1.dp, cacheColors[i % cacheColors.size], RoundedCornerShape(3.dp))))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(c.title)
                    c.body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                }
                Text(size?.let(::sizeLabel) ?: "…", style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    modifier = Modifier.widthIn(min = 64.dp), textAlign = TextAlign.End)
                TextLink(tr("Clear", "Leeren"), {
                    clearing = c.dir
                    scope.launch {
                        withContext(Dispatchers.IO) { clearDir(c.dir); c.onClear() }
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
                    caches.forEach { c -> clearing = c.dir; withContext(Dispatchers.IO) { clearDir(c.dir); c.onClear() }; measure(c.dir) }
                    clearing = null
                }
            }) { Text(tr("Clear all caches", "Alle Caches leeren")) }
        }
    }
}

/**
 * The caches' series, one hue each in a fixed order (blue, orange, aqua, yellow, magenta, green, then violet, brown, grey): the validated
 * dark steps of the categorical palette, checked against the card (#242424) for colour-blind
 * separation between neighbours and 3:1 contrast. Identity never rests on colour alone: every
 * segment has its row (swatch, name, size) below and a tooltip.
 */
private val cacheColors = listOf(Color(0xFF3987E5), Color(0xFFD95926), Color(0xFF199E70), Color(0xFFC98500), Color(0xFFD55181), Color(0xFF0CA30C),
    Color(0xFF8B5CF6), Color(0xFF9C6B3E), Color(0xFF8A8F98))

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
                val w by animateDpAsState(target, tween(Motion.LONG, easing = Motion.Emphasized))
                val dim by animateFloatAsState(if (focus == null || focus == i) 1f else 0.35f, tween(Motion.SHORT))
                val interaction = remember { MutableInteractionSource() }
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
    TabTitle(tr("Misc", "Sonstiges"))
    SettingsCard(tr("Welcome", "Willkommen")) {
        SettingRow(tr("Tour and instance import", "Tour und Instanz-Import")) {
            BlockButton(onClick = onShowTour, variant = BlockVariant.Secondary) { IconLabel(Icons.Play, tr("Show again", "Erneut zeigen")) }
        }
    }
    if (logsDir != null) SettingsCard(tr("When something goes wrong", "Wenn etwas schiefgeht")) {
        SettingRow(tr("Log files", "Log-Dateien"), tr("Attach the latest one when you report a problem.", "Hänge die neueste an, wenn du ein Problem meldest.")) {
            TextLink(tr("Open log", "Log öffnen"), onOpenLog)
            TextLink(tr("Open folder", "Ordner öffnen"), { onReveal(logsDir) })
        }
        CardDivider()
        SettingRow(tr("Report a problem", "Problem melden")) {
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
            TextLink(tr("Release notes", "Versionshinweise"), { onOpenUrl(Updater.RELEASES_URL) }, Icons.ExternalLink)
            TextLink(tr("License", "Lizenz"), { onOpenUrl("$repo/blob/main/LICENSE") }, Icons.ExternalLink)
            TextLink(tr("Third-party notices", "Drittanbieter-Hinweise"), { onOpenUrl("$repo/blob/main/THIRD_PARTY_NOTICES.md") }, Icons.ExternalLink)
        }
        // what an upload checks, and that it's the user's call
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("You're responsible for the mods you upload. The license check is an aid, not a guarantee.",
                "Du bist für die Mods verantwortlich, die du hochlädst. Die Lizenzprüfung ist eine Hilfe, keine Garantie."),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, modifier = Modifier.weight(1f, fill = false))
            TextLink(tr("Mod licenses and sharing", "Mod-Lizenzen und Teilen"), { onOpenUrl("$repo#mod-licenses-and-sharing") }, Icons.ExternalLink)
        }
    }
}
