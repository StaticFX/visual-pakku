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
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    AppIcon(Icons.Box, MaterialTheme.colorScheme.onPrimary, 16.dp)
                }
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
            if (packName != null) {
                BlockButton(onClick = onChanges, variant = if (changesCount > 0) BlockVariant.Primary else BlockVariant.Secondary) {
                    AppIcon(Icons.ShoppingBasket, size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Changes", "Änderungen"))
                    if (changesCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.clip(RoundedCornerShape(3.dp)).background(extra.pending).padding(horizontal = 6.dp, vertical = 1.dp)) {
                            Text("$changesCount", color = MaterialTheme.colorScheme.background, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
            }
            accountLabel?.let { Text("@$it", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(end = 6.dp)) }
            IconAction(Icons.Settings, tr("Settings", "Einstellungen"), extra.muted, onClick = onSettings)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}
