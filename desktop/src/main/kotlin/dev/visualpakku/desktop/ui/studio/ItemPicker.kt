package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import dev.visualpakku.core.studio.items.ItemIndex
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.ui.AppIcon
import dev.visualpakku.desktop.ui.TextInput
import dev.visualpakku.desktop.ui.WithTooltip

/**
 * An item id (or "#tag") field that suggests ids from the pack as you type, and marks ids the pack
 * doesn't have (once the index is read).
 */
@Composable
fun ItemPicker(value: String, onChange: (String) -> Unit, index: ItemIndex, modifier: Modifier = Modifier, placeholder: String = "minecraft:stick") {
    var text by remember(value) { mutableStateOf(value) }
    var open by remember { mutableStateOf(false) }
    val hits = remember(text, index) { if (open) index.search(text) else emptyList() }
    val unknown = text.isNotBlank() && index != ItemIndex.EMPTY && !index.contains(text.trim())
    Box(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextInput(text, { text = it; open = true; onChange(it.trim()) }, Modifier.weight(1f), placeholder = placeholder)
            if (unknown) WithTooltip(tr("Not in this pack (or not read yet)", "Nicht in diesem Pack (oder noch nicht gelesen)")) {
                AppIcon(Icons.TriangleAlert, AppTheme.extra.warning, 14.dp)
            }
        }
        DropdownMenu(open && hits.isNotEmpty() && hits.firstOrNull() != text, { open = false }, properties = PopupProperties(focusable = false)) {
            hits.forEach { id ->
                DropdownMenuItem(text = { Text(id) }, onClick = { text = id; open = false; onChange(id) })
            }
        }
    }
}
