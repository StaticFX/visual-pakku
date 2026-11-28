package dev.visualpakku.desktop.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import dev.visualpakku.core.config.CurseForgeKey
import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.catalog.LoaderKind
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.RemovalPlan
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.state.NewPackForm
import dev.visualpakku.desktop.state.NewPackViewModel
import dev.visualpakku.desktop.state.Remote
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame
import java.nio.file.Path

@Composable
private fun DialogTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
    }
}

@Composable
private fun DialogButtons(
    confirm: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    busy: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        BlockButton(variant = BlockVariant.Secondary, onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) }
        Spacer(Modifier.width(8.dp))
        BlockButton(
            onClick = onConfirm, enabled = enabled && !busy,
            variant = if (destructive) BlockVariant.Danger else BlockVariant.Primary,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(confirm)
        }
    }
}

// -- NEW PACK --

@Composable
fun NewPackDialog(vm: NewPackViewModel, window: Frame?, onDismiss: () -> Unit) {
    val f by vm.form.collectAsState()
    Modal(onDismiss, width = 560.dp) {
        DialogTitle(tr("New pack", "Neues Pack"), tr("Creates a folder with pakku.json and pakku-lock.json.", "Legt einen Ordner mit pakku.json und pakku-lock.json an."))

        FieldLabel(tr("Name", "Name"))
        TextInput(f.name, vm::setName, placeholder = tr("My modpack", "Mein Modpack"))

        FieldLabel(tr("Folder name", "Ordnername"))
        TextInput(f.folderName, vm::setFolderName, placeholder = tr("folder-name", "ordner-name"))
        FieldLabel(tr("Location", "Speicherort"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                f.parentDir.resolve(f.folderName.ifBlank { "…" }).toString(),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted,
            )
            TextButton(onClick = { FolderPicker.pick(tr("Choose location", "Speicherort wählen"), window, f.parentDir)?.let(vm::setParentDir) }) {
                Text(tr("Change …", "Ändern …"))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Minecraft version", "Minecraft-Version"))
                McVersionSelect(f, vm)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.showSnapshots, vm::setShowSnapshots, Modifier.size(28.dp))
                    Text(tr("Show snapshots", "Snapshots anzeigen"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Loader version", "Loader-Version"))
                when (val lv = f.loaderVersions) {
                    Remote.Loading -> Select(null, emptyList<String>(), { it }, {}, placeholder = tr("Loading …", "Lädt …"), enabled = false)
                    is Remote.Failed -> Text(lv.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    is Remote.Ready -> if (lv.value.isEmpty())
                        Text(tr("No version for ${f.mcVersion}", "Keine Version für ${f.mcVersion}"), color = AppTheme.extra.warning, style = MaterialTheme.typography.bodySmall)
                    else Select(f.loaderVersion, lv.value, { it }, vm::setLoaderVersion)
                }
            }
        }

        FieldLabel(tr("Loader", "Loader"))
        Segmented(LoaderKind.entries, f.loader, { it.displayName }, vm::setLoader)

        FieldLabel(tr("Platform", "Plattform"))
        Segmented(
            PackTarget.entries, f.target, { it.displayName }, vm::setTarget,
            enabled = { !it.needsCurseForgeKey || f.hasCurseForgeKey },
        )
        if (!f.hasCurseForgeKey) {
            Text(
                tr("CurseForge needs an API key (Settings). Without a key only Modrinth packs are possible.", "CurseForge braucht einen API-Key (Einstellungen). Ohne Key sind nur Modrinth-Packs möglich."),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle,
            )
        }

        f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        DialogButtons(tr("Create", "Erstellen"), vm::submit, onDismiss, enabled = f.canSubmit, busy = f.submitting)
    }
}

@Composable
private fun McVersionSelect(f: NewPackForm, vm: NewPackViewModel) {
    when (val mc = f.mcVersions) {
        Remote.Loading -> Select(null, emptyList<String>(), { it }, {}, placeholder = tr("Loading …", "Lädt …"), enabled = false)
        is Remote.Failed -> Text(mc.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        is Remote.Ready -> Select(f.mcVersion, f.visibleMcVersions.map { it.id }, { it }, vm::setMcVersion)
    }
}

// -- REMOVAL --

@Composable
fun RemovalDialog(plan: RemovalPlan, onConfirm: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    var alsoRemove by remember(plan) { mutableStateOf(plan.orphanedDependencies.map { it.id }.toSet()) }
    Modal(onDismiss) {
        DialogTitle(tr("Remove ${plan.target.name}?", "${plan.target.name} entfernen?"))
        if (plan.target.isLocal) {
            Text(tr("The file will be deleted from the pack folder.", "Die Datei wird aus dem Pack-Ordner gelöscht."), style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
        }
        if (plan.requiredBy.isNotEmpty()) {
            WarningText(plan.requiredBy.joinToString(", ") { it.name }.let { names -> tr("Still needed by: $names. These mods may not start afterwards.", "Wird noch gebraucht von: $names. Diese Mods starten danach evtl. nicht mehr.") })
        }
        if (plan.orphanedDependencies.isNotEmpty()) {
            FieldLabel(tr("Dependencies nothing else needs", "Abhängigkeiten, die sonst niemand braucht"))
            plan.orphanedDependencies.forEach { dep ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(dep.id in alsoRemove, { on -> alsoRemove = if (on) alsoRemove + dep.id else alsoRemove - dep.id })
                    Text(dep.name)
                }
            }
        }
        DialogButtons(tr("Remove", "Entfernen"), { onConfirm(alsoRemove + plan.target.id) }, onDismiss, destructive = true)
    }
}

// -- LOCAL FILE --

@Composable
fun AddLocalFileDialog(file: Path, onConfirm: (ProjectKind, Side) -> Unit, onDismiss: () -> Unit) {
    val guessed = if (file.toString().lowercase().endsWith(".jar")) ProjectKind.MOD else ProjectKind.RESOURCE_PACK
    var kind by remember(file) { mutableStateOf(guessed) }
    var side by remember(file) { mutableStateOf(Side.BOTH) }
    val kinds = listOf(ProjectKind.MOD, ProjectKind.RESOURCE_PACK, ProjectKind.SHADER, ProjectKind.DATA_PACK)
    val sideMatters = kind == ProjectKind.MOD || kind == ProjectKind.DATA_PACK

    Modal(onDismiss) {
        DialogTitle(tr("Add local file", "Lokale Datei hinzufügen"), file.fileName.toString())
        Text(
            tr("For mods that only exist on CurseForge or are blocked for third parties there. " +
                "The file is copied into the pack folder and included in export and sync.",
                "Für Mods, die es nur auf CurseForge gibt oder die dort für Drittanbieter gesperrt sind. " +
                "Die Datei wird in den Pack-Ordner kopiert und bei Export und Sync mitgenommen."),
            style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted,
        )
        FieldLabel(tr("Type", "Typ"))
        Segmented(kinds, kind, ::kindLabel, { kind = it })
        FieldLabel(tr("Side", "Seite"))
        Segmented(
            Side.entries, if (sideMatters) side else Side.CLIENT, ::sideLabel, { side = it },
            enabled = { sideMatters }, color = { sideColor(it) },
        )
        if (!sideMatters) Text(tr("Resource packs and shaders only exist on the client.", "Resource Packs und Shader gibt es nur auf dem Client."), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
        DialogButtons(tr("Add", "Hinzufügen"), { onConfirm(kind, side) }, onDismiss)
    }
}

// -- SETTINGS --

@Composable
fun SettingsDialog(
    config: AppConfig,
    currentKey: String,
    onSave: (apiKey: String) -> Unit,
    onDismiss: () -> Unit,
    githubSection: @Composable () -> Unit = {},
    languageSection: @Composable () -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    onShowTour: (() -> Unit)? = null,
    updateSection: @Composable () -> Unit = {},
) {
    var key by remember { mutableStateOf(currentKey) }
    var reveal by remember { mutableStateOf(false) }
    // A key from the Pakku CLI can be overridden by entering one here.
    val editable = config.keySource in setOf(AppConfig.KeySource.NONE, AppConfig.KeySource.SETTINGS, AppConfig.KeySource.PAKKU_CLI)
    var test by remember { mutableStateOf<KeyTest>(KeyTest.Idle) }
    val scope = rememberCoroutineScope()
    val extra = AppTheme.extra

    Modal(onDismiss) {
        DialogTitle(tr("Settings", "Einstellungen"))
        languageSection()
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FieldLabel(tr("CurseForge API key (optional)", "CurseForge-API-Key (optional)"), Modifier.weight(1f))
            TextButton(onClick = { onOpenUrl(CurseForgeKey.CONSOLE_URL) }) {
                IconLabel(Icons.ExternalLink, tr("Get a key", "Key holen"))
            }
        }
        if (editable) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextInput(key, { key = it; test = KeyTest.Idle }, Modifier.weight(1f),
                    placeholder = if (config.keySource == AppConfig.KeySource.PAKKU_CLI) tr("Using the Pakku CLI key", "Nutzt den Key der Pakku CLI")
                    else tr("No key: Modrinth only", "Kein Key: nur Modrinth"),
                    secret = !reveal)
                TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) tr("Hide", "Verbergen") else tr("Show", "Anzeigen")) }
                val toTest = key.trim().ifBlank { if (config.keySource == AppConfig.KeySource.PAKKU_CLI) config.curseForgeApiKey.orEmpty() else "" }
                BlockButton(variant = BlockVariant.Secondary, enabled = toTest.isNotBlank() && test != KeyTest.Running, onClick = {
                    test = KeyTest.Running
                    scope.launch { test = CurseForgeKey.verify(toTest)?.let(KeyTest::Failed) ?: KeyTest.Ok }
                }) { Text(tr("Test", "Testen")) }
            }
            when (val t = test) {
                KeyTest.Idle -> Unit
                KeyTest.Running -> Text(tr("Checking …", "Prüfe …"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                KeyTest.Ok -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                    Text(tr("The key works.", "Der Key funktioniert."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                is KeyTest.Failed -> WarningText(t.message, color = MaterialTheme.colorScheme.error)
            }
            if (config.keySource == AppConfig.KeySource.PAKKU_CLI && key.isBlank()) Text(
                tr("Found your Pakku CLI key (~/.pakku/credentials) and using it.", "Dein Key aus der Pakku CLI (~/.pakku/credentials) wird verwendet."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            )
            Text(
                tr("Sign in at console.curseforge.com, open \"API keys\" and copy your key. It's stored only on this computer (${config.dataDir.resolve("settings.json")}).",
                    "Auf console.curseforge.com anmelden, \"API keys\" öffnen und den Key kopieren. Er wird nur auf diesem Computer gespeichert (${config.dataDir.resolve("settings.json")})."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle,
            )
        } else {
            val source = if (config.keySource == AppConfig.KeySource.ENVIRONMENT)
                tr("the environment variable ${AppConfig.ENV_CURSEFORGE_KEY}", "der Umgebungsvariable ${AppConfig.ENV_CURSEFORGE_KEY}") else AppConfig.LOCAL_PROPERTIES
            Text(tr("A key is set and comes from $source.", "Ein Key ist gesetzt und kommt aus $source."), style = MaterialTheme.typography.bodyMedium, color = extra.muted)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        githubSection()
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        updateSection()
        onShowTour?.let {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Welcome tour and instance import", "Willkommens-Tour und Instanz-Import"), Modifier.weight(1f), color = AppTheme.extra.muted)
                TextButton(onClick = it) { Text(tr("Show again", "Erneut zeigen")) }
            }
        }
        DialogButtons(tr("Save", "Speichern"), { onSave(key.trim()) }, onDismiss, enabled = editable)
    }
}

private sealed interface KeyTest {
    data object Idle : KeyTest
    data object Running : KeyTest
    data object Ok : KeyTest
    data class Failed(val message: String) : KeyTest
}


/** GitHub account block for the settings dialog. */
@Composable
fun GitHubSettings(
    login: String?,
    source: String?,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    FieldLabel("GitHub")
    if (login != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Signed in as @$login", "Angemeldet als @$login"))
                source?.let { Text(tr("via $it", "über $it"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle) }
            }
            TextButton(onClick = onLogout) { Text(tr("Sign out", "Abmelden")) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Not signed in", "Nicht angemeldet"), Modifier.weight(1f), color = AppTheme.extra.muted)
            BlockButton(onClick = onLogin) { Text(tr("Sign in with GitHub", "Mit GitHub anmelden")) }
        }
    }
}
