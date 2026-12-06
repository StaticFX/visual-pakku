package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import dev.visualpakku.desktop.ui.FocusRing
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.visualpakku.core.studio.items.ItemIndex
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.ui.*

/** "minecraft:oak_log" → "Oak Log"; a tag keeps its #. */
fun itemLabel(id: String): String {
    val tag = id.startsWith("#")
    val name = id.removePrefix("#").substringAfter(':').substringAfterLast('/').replace('_', ' ').split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    return if (tag) "#$name" else name
}

/**
 * One inventory slot: inset like Minecraft's, the item's name inside, its id on hover. Click to pick
 * an item (a search popup), right-click to empty it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ItemSlot(id: String?, index: ItemIndex, recent: List<String>, onChange: (String?) -> Unit, size: Dp = 64.dp, count: Int? = null) {
    val extra = AppTheme.extra
    var picking by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val unknown = id != null && index != ItemIndex.EMPTY && !index.contains(id)
    Box {
        WithTooltip(id?.let { it + if (unknown) tr("\nNot in this pack", "\nNicht in diesem Pack") else "" } ?: tr("Click to put an item here", "Klicken, um ein Item hineinzulegen")) {
            Box(
                Modifier.size(size).slot(focused = hovered || picking, border = if (unknown) extra.warning else null)
                    .hoverable(interaction).clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button) { picking = true }
                    .onPointerEvent(PointerEventType.Press) { e -> if (e.buttons.isSecondaryPressed) onChange(null) }
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (id != null) Text(itemLabel(id), fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = if (id.startsWith("#")) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                else if (hovered) AppIcon(Icons.Plus, extra.subtle, 14.dp)
                if (count != null && count > 1) Text("$count", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomEnd))
            }
        }
        if (picking) ItemSearchPopup(index, recent, current = id, onPick = { onChange(it); picking = false }, onDismiss = { picking = false })
    }
}

/** The item search under a slot: type to find, Enter takes the first, the items already used come first. */
@Composable
fun ItemSearchPopup(index: ItemIndex, recent: List<String>, current: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val hits = remember(query, index, recent) {
        if (query.isBlank()) recent.take(8)
        else (recent.filter { query.trim().lowercase() in it.lowercase() } + index.search(query, 10)).distinct().take(10)
    }
    // something typed that looks like an id but isn't known: still usable
    val typed = query.trim().takeIf { ':' in it && it !in hits }
    Popup(onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(Modifier.width(340.dp).panel(extra.elevated, corner = 4.dp).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SearchField(query, { query = it }, tr("Search items or #tags …", "Items oder #Tags suchen …"),
                Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    when {
                        e.type == KeyEventType.KeyDown && e.key == Key.Enter -> { (hits.firstOrNull() ?: typed)?.let(onPick); true }
                        e.type == KeyEventType.KeyDown && e.key == Key.Escape -> { onDismiss(); true }
                        else -> false
                    }
                }, leadingIcon = Icons.Search)
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            if (query.isBlank() && hits.isNotEmpty()) Text(tr("Used in this recipe", "In diesem Rezept verwendet"), style = MaterialTheme.typography.labelSmall, color = extra.subtle, modifier = Modifier.padding(start = 6.dp, top = 2.dp))
            hits.forEach { id -> PickRow(id) { onPick(id) } }
            typed?.let { PickRow(it, note = tr("not in this pack", "nicht in diesem Pack")) { onPick(it) } }
            if (query.isNotBlank() && hits.isEmpty() && typed == null) Text(
                if (index == ItemIndex.EMPTY) tr("Still reading the pack's items …", "Lese noch die Items des Packs …") else tr("Nothing found. Type a full id like mod:item.", "Nichts gefunden. Gib eine volle ID wie mod:item ein."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(6.dp))
            if (current != null) TextLink(tr("Empty the slot", "Feld leeren"), { onPick(null) }, Icons.X, Modifier.padding(start = 6.dp, top = 2.dp), color = extra.muted)
        }
    }
}

@Composable
private fun PickRow(id: String, note: String? = null, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(itemLabel(id), fontWeight = FontWeight.Medium, maxLines = 1)
        Text(id, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.warning) }
    }
}

/** 3×3 crafting grid → result slot with a count: the recipe as it looks in the game. */
@Composable
fun CraftingGrid(slots: List<String?>, onSlot: (Int, String?) -> Unit, result: String?, onResult: (String?) -> Unit, count: Int, onCount: (Int) -> Unit, index: ItemIndex) {
    val extra = AppTheme.extra
    val recent = (slots + result).filterNotNull().distinct()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.background(extra.card).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (r in 0 until 3) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (c in 0 until 3) ItemSlot(slots[r * 3 + c], index, recent, { onSlot(r * 3 + c, it) })
            }
        }
        AppIcon(Icons.ArrowRight, extra.muted, 28.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ItemSlot(result, index, recent, onResult, size = 84.dp, count = count)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconAction(Icons.Minus, tr("Fewer", "Weniger"), enabled = count > 1) { onCount(count - 1) }
                Text("× $count", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(40.dp), textAlign = TextAlign.Center)
                IconAction(Icons.Plus, tr("More", "Mehr"), enabled = count < 64) { onCount(count + 1) }
            }
        }
    }
}
