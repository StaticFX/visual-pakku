package dev.visualpakku.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.config.InstanceOptions
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory

/** What the instance settings page can do; wired in Main. */
class InstanceSettingsActions(
    val onOptions: (InstanceOptions) -> Unit,
    val onLinkAnother: () -> Unit,
    val onUnlink: () -> Unit,
    val onReveal: (Path) -> Unit,
    val onInstallElsewhere: () -> Unit = {},
    /** Compare the pack with an instance other than the linked one. */
    val onCompareOther: () -> Unit = {},
)

/**
 * The launcher side's settings: which instance this pack is linked to, and how Visual Pakku keeps
 * it up to date. Only Visual Pakku's own behavior; the launcher's settings stay in the launcher.
 */
@Composable
fun InstanceSettings(instance: GameInstance?, packMc: String?, options: InstanceOptions, actions: InstanceSettingsActions) {
    val extra = AppTheme.extra
    Column(Modifier.centered(680.dp).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (instance == null) {
            SettingsBlock(tr("Linked instance", "Verknüpfte Instanz")) {
                Text(tr("This pack isn't linked to a launcher instance.", "Dieses Pack ist mit keiner Launcher-Instanz verknüpft."), color = extra.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockButton(onClick = actions.onLinkAnother) { IconLabel(Icons.Link2, tr("Link instance…", "Instanz verknüpfen…")) }
                    BlockButton(variant = BlockVariant.Secondary, onClick = actions.onInstallElsewhere) { IconLabel(Icons.Download, tr("Install in a launcher…", "In einem Launcher installieren…")) }
                }
            }
            return@Column
        }

        // which instance: who it is, where it lives, and the other ways to use the pack
        SettingsBlock(tr("Linked instance", "Verknüpfte Instanz")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LocalImageIcon(instance.iconPath, instance.name, 48.dp, 10.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(instance.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LauncherLogo(instance.launcher, 14.dp)
                        val facts = listOfNotNull(instance.launcher.displayName, instance.mcVersion?.let { "Minecraft $it" },
                            instance.loader?.let { l -> listOfNotNull(l.replaceFirstChar { it.uppercase() }, instance.loaderVersion).joinToString(" ") })
                        Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                BlockButton(variant = BlockVariant.Secondary, onClick = { actions.onReveal(instance.gameDir) }) { IconLabel(Icons.FolderOpen, tr("Open folder", "Ordner öffnen")) }
            }
            WithTooltip(instance.gameDir.toString()) {
                Text(instance.gameDir.toString().replaceFirst(System.getProperty("user.home"), "~"), style = MaterialTheme.typography.bodySmall,
                    color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (instance.mcVersion != null && packMc != null && instance.mcVersion != packMc)
                WarningText(tr("The instance uses Minecraft ${instance.mcVersion}, the pack $packMc. Change the version in the launcher.",
                    "Die Instanz nutzt Minecraft ${instance.mcVersion}, das Pack $packMc. Ändere die Version im Launcher."))
            BlockDivider()
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onLinkAnother) { IconLabel(Icons.Link2, tr("Link another…", "Andere verknüpfen…")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onCompareOther) { IconLabel(Icons.ListChecks, tr("Compare with another…", "Mit anderer vergleichen…")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onInstallElsewhere) { IconLabel(Icons.Monitor, tr("Install in another launcher…", "In anderem Launcher installieren…")) }
            }
        }

        SettingsBlock(tr("Keeping it up to date", "Aktuell halten")) {
            Toggle(
                tr("Update the instance automatically", "Instanz automatisch aktualisieren"),
                tr("When the pack changes, the instance is updated right away. Files you changed in the instance are never replaced without asking, and nothing happens while the launcher or game is open.",
                    "Wenn sich das Pack ändert, wird die Instanz sofort aktualisiert. Dateien, die du in der Instanz geändert hast, werden nie ungefragt ersetzt, und solange Launcher oder Spiel offen sind, passiert nichts."),
                options.autoUpdate,
            ) { actions.onOptions(options.copy(autoUpdate = it)) }
            BlockDivider()
            Toggle(
                tr("Include the pack's config files", "Config-Dateien des Packs mitnehmen"),
                tr("Off: only mods, resource packs and shaders go into the instance; its configs stay as they are.",
                    "Aus: Nur Mods, Resource Packs und Shader kommen in die Instanz; ihre Configs bleiben, wie sie sind."),
                options.syncConfigs,
            ) { actions.onOptions(options.copy(syncConfigs = it)) }
            Text(tr("Mods that are only in the instance are never touched by an update. You decide about them in “Compare with the pack”.",
                "Mods, die nur in der Instanz sind, fasst ein Update nie an. Über sie entscheidest du in „Mit dem Pack vergleichen“."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }

        SettingsBlock(tr("Backups", "Sicherungen")) {
            val backups = instance.gameDir.resolve(".visualpakku/backup")
            val info by produceState<Pair<Int, Long>?>(null, backups) {
                value = withContext(Dispatchers.IO) {
                    if (!backups.isDirectory()) 0 to 0L
                    else Files.list(backups).use { it.toList() }.size to runCatching { Files.walk(backups).use { s -> s.filter(Files::isRegularFile).mapToLong(Files::size).sum() } }.getOrDefault(0L)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    when (val i = info) {
                        null -> "…"
                        else -> if (i.first == 0) tr("Replaced and removed files are kept in the instance folder. None yet.", "Ersetzte und entfernte Dateien werden im Instanz-Ordner aufbewahrt. Noch keine.")
                        else tr("Replaced and removed files from ${i.first} update(s) are kept in the instance folder (${formatBytes(i.second)}).",
                            "Ersetzte und entfernte Dateien aus ${i.first} Update(s) liegen im Instanz-Ordner (${formatBytes(i.second)}).")
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted,
                )
                if ((info?.first ?: 0) > 0) TextLink(tr("Open", "Öffnen"), { actions.onReveal(backups) }, Icons.FolderOpen)
            }
        }

        // the way out, on its own
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("Unlink", "Verknüpfung lösen"), fontWeight = FontWeight.SemiBold)
                Text(tr("The instance stays in the launcher as it is.", "Die Instanz bleibt im Launcher, wie sie ist."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            BlockButton(variant = BlockVariant.Secondary, onClick = actions.onUnlink) { IconLabel(Icons.X, tr("Unlink", "Lösen")) }
        }
    }
}

/** A group of settings on one card with a small heading, like the app's Settings. */
@Composable
private fun SettingsBlock(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().panel(AppTheme.extra.card).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = AppTheme.extra.muted)
        content()
    }
}

@Composable
private fun BlockDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

@Composable
private fun Toggle(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
        Switch(checked, onChange)
    }
}

private fun formatBytes(n: Long): String = when {
    n >= 1L shl 30 -> "%.1f GB".format(n / (1L shl 30).toDouble())
    n >= 1L shl 20 -> "%.1f MB".format(n / (1L shl 20).toDouble())
    n >= 1L shl 10 -> "%.0f KB".format(n / (1L shl 10).toDouble())
    else -> "$n B"
}
