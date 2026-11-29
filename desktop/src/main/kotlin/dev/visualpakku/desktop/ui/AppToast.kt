package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * A toast in the app's block style, bottom left: a colored edge and pixel icon (green for done,
 * red for errors), the message, and for errors "Show log" right there.
 */
@Composable
fun AppToast(data: SnackbarData) {
    val extra = AppTheme.extra
    val isError = data.visuals.actionLabel != null
    val accent = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        Modifier.widthIn(min = 280.dp, max = 480.dp).height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.medium).background(extra.card)
            .drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, 2.dp.toPx()) }
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
        Spacer(Modifier.width(12.dp))
        AppIcon(if (isError) Icons.TriangleAlert else Icons.CircleCheck, accent, 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(data.visuals.message, Modifier.weight(1f, fill = false).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(10.dp))
        if (isError) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { data.performAction() }) { IconLabel(Icons.FileDiff, data.visuals.actionLabel ?: tr("Show log", "Log anzeigen")) }
            Spacer(Modifier.width(4.dp))
        }
        IconAction(Icons.X, tr("Close", "Schließen"), onClick = { data.dismiss() })
        Spacer(Modifier.width(6.dp))
    }
}
