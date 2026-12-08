package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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
    downloads: DownloadsFolder? = null,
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
            Text(S.settings, fontFamily = Pixel, fontSize = 18.sp, color = extra.muted)
            Spacer(Modifier.weight(1f))
            TextLink(S.close, onClose, Icons.X)
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.weight(1f)) {
            SurfaceCard(Modifier.width(232.dp).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RailTab(Icons.Settings, S.general, tab == SettingsTab.GENERAL) { tab = SettingsTab.GENERAL }
                    RailTab(Icons.User, S.accounts, tab == SettingsTab.ACCOUNTS) { tab = SettingsTab.ACCOUNTS }
                    if (keybinds != null) RailTab(Icons.Keyboard, S.globalKeybinds, tab == SettingsTab.KEYBINDS) { tab = SettingsTab.KEYBINDS }
                    RailTab(Icons.HardDrive, S.storage, tab == SettingsTab.STORAGE) { tab = SettingsTab.STORAGE }
                    RailTab(Icons.Ellipsis, S.misc, tab == SettingsTab.MISC) { tab = SettingsTab.MISC }
                }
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
                            SettingsTab.STORAGE -> StorageTab(packDir, onPickPackDir, dataDir, caches, onReveal, downloads)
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
    TabTitle(S.general)
    SurfaceCard(title = S.language) {
        SettingRow(S.appLanguage) {
            Segmented(Language.entries, I18n.language, { it.label }, { lang -> I18n.language = lang; onLanguage(lang) })
        }
    }
    SurfaceCard(title = S.modUpdates) {
        SettingRow(S.checkMod,
            S.whenOpen) {
            Switch(autoModUpdates, onAutoModUpdates)
        }
    }
    SurfaceCard(title = S.visual) {
        SettingRow(S.versionAppVersion(AppVersion.current), when (updateState) {
            UpdateState.Checking -> S.checking
            UpdateState.UpToDate -> S.youreUp
            is UpdateState.Available -> S.versionAvailable(updateState.update.version)
            is UpdateState.Downloading -> S.downloadingUpdateStateDots(updateState.update.version)
            is UpdateState.Ready -> S.readyInstall(updateState.update.version)
            is UpdateState.Failed -> updateState.message
            UpdateState.Idle -> null
        }) {
            BlockButton(onClick = onCheckApp, variant = BlockVariant.Secondary,
                enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading) {
                if (updateState is UpdateState.Checking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CheckingIndicator(14.dp, androidx.compose.material3.LocalContentColor.current); Text(S.checkingDots) }
                else Text(S.check)
            }
        }
        CardDivider()
        SettingRow(S.checkUpdatesAutomatically) {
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
    TabTitle(S.globalKeybinds, S.managedByVisual)
    SurfaceCard(title = S.importImport) {
        SettingRow(S.fromInstance, S.reads) {
            InstancePicker(k.instances, k.onImport, Modifier.width(260.dp), enabled = !k.busy)
        }
    }
    KeyboardEditor(
        k.binds.map { (a, v) -> BoundAction(a, v, KeySource.MINE) } + (k.known - k.binds.keys).map { BoundAction(it, null, KeySource.GAME) },
        onSet = k.onSet,
        resetLabel = { b -> if (b.source == KeySource.MINE) S.removeFromGlobal else null },
        onReset = { b -> k.onRemove(b.action) },
    )
    if (k.binds.isNotEmpty()) TextLink(S.clearGlobal, k.onClear, Icons.Trash2, color = AppTheme.extra.warning)
}

// -- ACCOUNTS --

@Composable
private fun AccountsTab(
    githubLogin: String?, githubSource: String?, onLogin: () -> Unit, onLogout: () -> Unit,
    config: AppConfig, currentKey: String, onSaveKey: suspend (String) -> Unit, onOpenUrl: (String) -> Unit,
) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    TabTitle(S.accounts, S.signIns)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        AccountPanel(PixelIcons.GitHub, "GitHub",
            S.backUp,
            status = githubLogin?.let { S.signed(it) + (githubSource?.let { s -> S.via(s) } ?: "") }) {
            if (githubLogin != null) TextLink(S.sign, onLogout)
            else BlockButton(onClick = onLogin) { IconLabel(Icons.User, S.signGitHub) }
        }
        val keyStatus = when (config.keySource) {
            AppConfig.KeySource.NONE -> null
            AppConfig.KeySource.SETTINGS -> S.keySaved
            AppConfig.KeySource.PAKKU_CLI -> S.usingPakku
            AppConfig.KeySource.ENVIRONMENT -> S.keyFrom(AppConfig.ENV_CURSEFORGE_KEY)
            AppConfig.KeySource.FILE -> S.keyFrom(AppConfig.LOCAL_PROPERTIES)
        }
        AccountPanel(PixelIcons.CurseForge, "CurseForge",
            S.neededSearch,
            status = keyStatus) {
            CurseForgeKeyControl(config, currentKey, onSaveKey, onOpenUrl)
            CfWidgetNote(Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun RowScope.AccountPanel(icon: PixelArt, title: String, body: String, status: String?, action: @Composable ColumnScope.() -> Unit) {
    val extra = AppTheme.extra
    SurfaceCard(Modifier.weight(1f).fillMaxHeight()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PixelSlot(48.dp) { PixelIcon(icon, 32.dp, color = MaterialTheme.colorScheme.onSurface) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (status != null) AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 12.dp)
                    Text(status ?: S.notConnected, style = MaterialTheme.typography.bodySmall,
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
        Text(S.setOutside, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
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
                placeholder = if (config.keySource == AppConfig.KeySource.PAKKU_CLI) S.using else S.paste)
            BlockButton(variant = BlockVariant.Secondary, enabled = key.isNotBlank() && key.trim() != currentKey && !checking, onClick = {
                checking = true
                scope.launch {
                    val problem = CurseForgeKey.verify(key)
                    if (problem == null) { onSave(key.trim()); saved = true } else error = problem
                    checking = false
                }
            }) { if (checking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CheckingIndicator(14.dp, androidx.compose.material3.LocalContentColor.current); Text(S.checkingDots) } else Text(S.checkSave) }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        if (saved) Text(S.keyWorks, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextLink(S.where, { onOpenUrl(CurseForgeKey.CONSOLE_URL) }, Icons.ExternalLink)
            if (config.keySource == AppConfig.KeySource.SETTINGS) TextLink(S.removeKey, {
                scope.launch { onSave(""); key = ""; saved = false }
            }, color = extra.muted)
        }
    }
}

/** Tokens saved for Git servers other than GitHub (added from a pack's History tab); each can be forgotten. */
@Composable
private fun OtherServersCard(hosts: List<String>, onRemove: (String) -> Unit) {
    val extra = AppTheme.extra
    SurfaceCard(title = S.otherServers) {
        Text(S.accessTokens,
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (hosts.isEmpty()) Text(S.noTokens, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        hosts.forEach { h ->
            CardDivider()
            SettingRow(h, S.token) { TextLink(S.removeToken, { onRemove(h) }) }
        }
    }
}

// -- STORAGE --

/**
 * The folder the browser saves downloads to: looked in for mods downloaded by hand from
 * curseforge.com. [dir] is null when it doesn't exist; [custom] when the user picked it.
 */
data class DownloadsFolder(val dir: Path?, val custom: Boolean, val onPick: () -> Unit, val onReset: () -> Unit)

@Composable
private fun StorageTab(packDir: Path, onPickPackDir: () -> Unit, dataDir: Path, caches: List<CacheDir>, onReveal: (Path) -> Unit,
                       downloads: DownloadsFolder?) {
    val extra = AppTheme.extra
    val scope = rememberCoroutineScope()
    // sizes are measured off the UI thread; null while measuring
    val sizes = remember { mutableStateMapOf<Path, Long?>() }
    var clearing by remember { mutableStateOf<Path?>(null) }
    suspend fun measure(dir: Path) { sizes[dir] = withContext(Dispatchers.IO) { sizeOf(dir) } }
    LaunchedEffect(caches) { caches.forEach { sizes[it.dir] = null }; caches.forEach { measure(it.dir) } }

    TabTitle(S.storage)
    SurfaceCard(title = S.folders) {
        SettingRow(S.newPacks, S.existing) {
            TextLink(S.open, { onReveal(packDir) })
            TextLink(S.changeDots, onPickPackDir)
        }
        PathText(packDir)
        downloads?.let { d ->
            CardDivider()
            SettingRow(S.browserDownloads, S.browserDownloadsBody) {
                d.dir?.let { dir -> TextLink(S.open, { onReveal(dir) }) }
                TextLink(S.changeDots, d.onPick)
                if (d.custom) TextLink(S.browserDownloadsReset, d.onReset, color = extra.muted)
            }
            d.dir?.let { PathText(it) } ?: WarningText(S.noDownloads)
        }
        CardDivider()
        SettingRow(S.app) {
            TextLink(S.open, { onReveal(dataDir) })
        }
        PathText(dataDir)
    }
    val total = caches.sumOf { sizes[it.dir] ?: 0L }
    val measuring = caches.any { sizes[it.dir] == null }
    // which cache the pointer is on (in the bar or its row): the others step back
    var focusCache by remember { mutableStateOf<Int?>(null) }
    SurfaceCard(title = S.caches, trailing = { Text(if (measuring) "…" else sizeLabel(total), fontFamily = Pixel, fontSize = 20.sp) }) {
        CacheBar(caches.map { sizes[it.dir] ?: 0L }, focusCache) { focusCache = it }
        Text(S.safeClear,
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
                TextLink(S.clear, {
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
            }) { Text(S.clearAllCaches) }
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
    TabTitle(S.misc)
    SurfaceCard(title = S.welcome) {
        SettingRow(S.tour) {
            BlockButton(onClick = onShowTour, variant = BlockVariant.Secondary) { IconLabel(Icons.Play, S.showAgain) }
        }
    }
    if (logsDir != null) SurfaceCard(title = S.whenSomething) {
        SettingRow(S.logFiles, S.attach) {
            TextLink(S.openLog, onOpenLog)
            TextLink(S.openFolder, { onReveal(logsDir) })
        }
        CardDivider()
        SettingRow(S.report) {
            TextLink(S.gitHubIssues, { onOpenUrl("$repo/issues") }, Icons.ExternalLink)
        }
    }
    SurfaceCard(title = S.about) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppLogoIcon(40.dp)
            Column(Modifier.weight(1f)) {
                Text("Visual Pakku", fontFamily = Pixel, fontSize = 18.sp)
                Text(S.versionBuilt(AppVersion.current),
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            TextLink(S.sourceCode, { onOpenUrl(repo) }, Icons.ExternalLink)
            TextLink(S.releaseNotes, { onOpenUrl(Updater.RELEASES_URL) }, Icons.ExternalLink)
            TextLink(S.license, { onOpenUrl("$repo/blob/main/LICENSE") }, Icons.ExternalLink)
            TextLink(S.third, { onOpenUrl("$repo/blob/main/THIRD_PARTY_NOTICES.md") }, Icons.ExternalLink)
        }
        // what an upload checks, and that it's the user's call
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(S.youreResponsible,
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, modifier = Modifier.weight(1f, fill = false))
            TextLink(S.modLicenses, { onOpenUrl("$repo#mod-licenses-and-sharing") }, Icons.ExternalLink)
        }
    }
}
