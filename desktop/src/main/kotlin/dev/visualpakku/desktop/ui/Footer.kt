package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Permanent credit line: Visual Pakku is a GUI for Pakku. */
@Composable
fun Footer(onOpenUrl: (String) -> Unit, update: String? = null, onUpdate: () -> Unit = {}) {
    val extra = AppTheme.extra
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            Modifier.fillMaxWidth().height(28.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onOpenUrl(PakkuBootstrap.PAKKU_URL) }.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Powered by ", "Basiert auf "), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                Text("Pakku ${PakkuBootstrap.PAKKU_VERSION}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
                AppIcon(Icons.ExternalLink, MaterialTheme.colorScheme.primary, 11.dp)
            }
            Spacer(Modifier.weight(1f))
            update?.let { v ->
                Row(
                    Modifier.clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onUpdate)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(Icons.Sparkles, MaterialTheme.colorScheme.primary, 11.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Update to $v", "Update auf $v"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(8.dp))
            }
            Text("Visual Pakku ${dev.visualpakku.core.update.AppVersion.current} · EUPL-1.2", style = MaterialTheme.typography.labelSmall, color = extra.subtle)
        }
    }
}
