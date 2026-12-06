package dev.visualpakku.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.model.Loader
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * Picks a launcher instance: a search field on top, the instances grouped by launcher under the
 * launcher's logo, each with its own picture, name and Minecraft version on one line.
 */
@Composable
fun InstancePicker(
    instances: List<GameInstance>,
    onPick: (GameInstance) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = tr("Choose instance …", "Instanz wählen …"),
    enabled: Boolean = true,
) {
    val extra = AppTheme.extra
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        BlockButton(variant = BlockVariant.Secondary, enabled = enabled && instances.isNotEmpty(), onClick = { open = true },
            modifier = Modifier.fillMaxWidth(), horizontalPadding = 12.dp) {
            Text(if (instances.isEmpty()) tr("No instances found", "Keine Instanzen gefunden") else placeholder, Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            AppIcon(Icons.ChevronDown, extra.muted, 16.dp)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.width(380.dp)) {
            var query by remember { mutableStateOf("") }
            val shown = instances.filter { i ->
                val q = query.trim()
                q.isEmpty() || i.name.contains(q, true) || i.launcher.displayName.contains(q, true) || i.mcVersion?.contains(q, true) == true ||
                    i.loader?.contains(q, true) == true
            }
            val groups = shown.groupBy { it.launcher }.toSortedMap(compareBy { it.ordinal })
            val focus = remember { FocusRequester() }
            SearchField(query, { query = it }, tr("Search instances …", "Instanzen suchen …"),
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { shown.firstOrNull()?.let { open = false; onPick(it) }; true } else false
                }, leadingIcon = Icons.Search)
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(bottom = 4.dp)) {
                groups.forEach { (launcher, list) ->
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LauncherLogo(launcher, 14.dp)
                        Text(launcher.displayName.uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.muted, fontWeight = FontWeight.SemiBold)
                        Text("${list.size}", style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                    }
                    list.sortedBy { it.name.lowercase() }.forEach { inst ->
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand)
                            .clickable { open = false; onPick(inst) }.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LocalImageIcon(inst.iconPath, inst.name, 24.dp, 5.dp)
                            Text(inst.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val facts = listOfNotNull(inst.mcVersion, inst.loader?.let { Loader(it, "").displayName }).joinToString(" · ")
                            if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
                        }
                    }
                }
                if (shown.isEmpty()) Text(tr("No match", "Kein Treffer"), Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
    }
}
