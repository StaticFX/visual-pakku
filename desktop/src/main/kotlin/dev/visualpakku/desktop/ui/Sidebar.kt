package dev.visualpakku.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

@Composable
fun Sidebar(
    state: PackListState,
    selected: PackId?,
    onSelect: (PackId) -> Unit,
    onRemove: (PackId) -> Unit,
    onOpenFolder: () -> Unit,
    onNewPack: () -> Unit,
    onImport: () -> Unit,
    onOpenSettings: () -> Unit,
    curseForgeEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxHeight().width(280.dp).background(AppTheme.extra.sidebar).padding(12.dp)) {
        Row(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { AppIcon(Icons.Box, MaterialTheme.colorScheme.onPrimary, 16.dp) }
            Spacer(Modifier.width(10.dp))
            Text("Visual Pakku", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "PACKS", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (state) {
                PackListState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp))
                is PackListState.Error -> Text(state.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                is PackListState.Success ->
                    if (state.items.isEmpty()) {
                        Text(
                            "Noch keine Packs. Lege eins an oder importiere eins.",
                            style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted,
                            modifier = Modifier.padding(8.dp),
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(state.items, key = { it.id.value }) { item ->
                                Box(Modifier.animateItem()) {
                                    ContextMenuArea(items = { listOf(ContextMenuItem("Aus Liste entfernen") { onRemove(item.id) }) }) {
                                        PackRow(item, item.id == selected) { onSelect(item.id) }
                                    }
                                }
                            }
                        }
                    }
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(onClick = onNewPack, modifier = Modifier.fillMaxWidth().hoverScale(1.02f), shape = MaterialTheme.shapes.medium) {
            IconLabel(Icons.Plus, "Neues Pack")
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth().hoverScale(1.02f), shape = MaterialTheme.shapes.medium) {
            IconLabel(Icons.FolderInput, "Importieren …")
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onOpenSettings)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(Icons.Settings, AppTheme.extra.muted, 15.dp)
            Spacer(Modifier.width(8.dp))
            Text("Einstellungen", style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, modifier = Modifier.weight(1f))
            Pill(
                if (curseForgeEnabled) "CurseForge an" else "nur Modrinth",
                if (curseForgeEnabled) AppTheme.extra.curseForge else AppTheme.extra.modrinth,
            )
        }
    }
}

@Composable
private fun PackRow(item: PackListItem, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by androidx.compose.animation.animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            hovered -> AppTheme.extra.cardHover
            else -> Color.Transparent
        },
        androidx.compose.animation.core.tween(Motion.SHORT),
    )
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(bg)
            .hoverable(interaction).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (item) {
            is PackListItem.Loaded -> {
                val s = item.summary
                InitialsAvatar(s.name, size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    val loader = s.loaders.joinToString(", ") { it.displayName }
                    Text(
                        listOfNotNull(s.mcVersions.firstOrNull(), loader.ifBlank { null }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, maxLines = 1,
                    )
                }
            }
            is PackListItem.Broken -> {
                InitialsAvatar("!", size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.id.path.fileName?.toString() ?: item.id.value, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Nicht lesbar", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
