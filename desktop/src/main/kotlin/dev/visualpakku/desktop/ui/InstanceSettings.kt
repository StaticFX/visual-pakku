package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
            SurfaceCard(title = S.linkedInstance) {
                Text(S.packIsntLinked, color = extra.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockButton(onClick = actions.onInstallElsewhere) { IconLabel(Icons.Download, S.exportDots) }
                    BlockButton(variant = BlockVariant.Secondary, onClick = actions.onLinkAnother) { IconLabel(Icons.Link2, S.linkExisting) }
                }
            }
            return@Column
        }

        // which instance: who it is, where it lives, and the other ways to use the pack
        SurfaceCard(title = S.linkedInstance) {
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
                BlockButton(variant = BlockVariant.Secondary, onClick = { actions.onReveal(instance.gameDir) }) { IconLabel(Icons.FolderOpen, S.openFolder) }
            }
            WithTooltip(instance.gameDir.toString()) {
                Text(instance.gameDir.toString().replaceFirst(System.getProperty("user.home"), "~"), style = MaterialTheme.typography.bodySmall,
                    color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (instance.mcVersion != null && packMc != null && instance.mcVersion != packMc)
                WarningText(S.instanceUsesMinecraftPackChange(instance.mcVersion, packMc))
            BlockDivider()
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onLinkAnother) { IconLabel(Icons.Link2, S.linkAnother) }
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onCompareOther) { IconLabel(Icons.ListChecks, S.compareAnother) }
                BlockButton(variant = BlockVariant.Secondary, onClick = actions.onInstallElsewhere) { IconLabel(Icons.Monitor, S.addAnother) }
            }
        }

        SurfaceCard(title = S.keeping) {
            Toggle(
                S.updateInstanceAutomatically,
                S.whenPack,
                options.autoUpdate,
            ) { actions.onOptions(options.copy(autoUpdate = it)) }
            BlockDivider()
            Toggle(
                S.includePacks,
                S.offOnly,
                options.syncConfigs,
            ) { actions.onOptions(options.copy(syncConfigs = it)) }
            Text(S.modsOnly,
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }

        SurfaceCard(title = S.backups) {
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
                        else -> if (i.first == 0) S.replacedRemoved
                        else S.replacedRemovedFiles(i.first, formatBytes(i.second))
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted,
                )
                if ((info?.first ?: 0) > 0) TextLink(S.open, { actions.onReveal(backups) }, Icons.FolderOpen)
            }
        }

        // the way out: a card like the others, all in its header
        SurfaceCard(title = S.unlinkVerknuepfung, subtitle = S.instanceStays,
            trailing = { BlockButton(variant = BlockVariant.Secondary, onClick = actions.onUnlink) { IconLabel(Icons.X, S.unlink) } })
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
