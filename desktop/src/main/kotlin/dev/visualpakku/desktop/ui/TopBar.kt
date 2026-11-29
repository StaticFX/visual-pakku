package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Slim app bar: home · current pack · cart · settings. Replaces the old sidebar. */
@Composable
fun TopBar(
    packName: String?,
    changesCount: Int,
    onHome: () -> Unit,
    onPack: () -> Unit,
    onChanges: () -> Unit,
    onSettings: () -> Unit,
    accountLabel: String?,
    /** The planned-changes button; hidden where the pack status already shows it. */
    showChanges: Boolean = true,
    /** The app update control (shown only when there is one). */
    update: @Composable () -> Unit = {},
) {
    val extra = AppTheme.extra
    Column {
        Row(
            Modifier.fillMaxWidth().height(54.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onHome).padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppLogoIcon(32.dp)
                Spacer(Modifier.width(10.dp))
                Text("Visual Pakku", style = MaterialTheme.typography.titleLarge)
            }
            if (packName != null) {
                AppIcon(Icons.ChevronRight, extra.subtle, 16.dp)
                Text(
                    packName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 420.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onPack).padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            // only while something is planned
            androidx.compose.animation.AnimatedVisibility(packName != null && showChanges && changesCount > 0,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(expandFrom = Alignment.End),
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally(shrinkTowards = Alignment.End)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChangesButton(changesCount, onChanges)
                    Spacer(Modifier.width(10.dp))
                }
            }
            update()
            accountLabel?.let { Text("@$it", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(end = 6.dp)) }
            IconAction(Icons.Settings, tr("Settings", "Einstellungen"), extra.muted, onClick = onSettings)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}
