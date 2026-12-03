package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*

/**
 * The editor's colours: a dark canvas in the middle, slightly lighter panels around it, hard dark
 * seams between them (like Blockbench and other creative tools).
 */
object EditorColors {
    val canvas: Color @Composable get() = AppTheme.extra.slot
    val panel: Color @Composable get() = MaterialTheme.colorScheme.surface
    val header: Color @Composable get() = MaterialTheme.colorScheme.background
    val seam: Color @Composable get() = AppTheme.extra.hairline
}

/** A tool in a workspace's tool strip (left edge of the canvas). */
class EditorTool(val id: String, val icon: ImageVector, val label: String)

/**
 * One workspace: an outliner on the left, the canvas in the middle (with its tool strip and an
 * optional bar on top), properties on the right, and an optional drawer at the bottom (e.g. items).
 * Every Studio tool is laid out like this, so switching tools keeps everything where it was.
 */
@Composable
fun EditorLayout(
    left: (@Composable ColumnScope.() -> Unit)? = null,
    right: (@Composable ColumnScope.() -> Unit)? = null,
    tools: List<EditorTool> = emptyList(),
    activeTool: String? = null,
    onTool: (String) -> Unit = {},
    canvasBar: (@Composable RowScope.() -> Unit)? = null,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    leftWidth: Dp = 250.dp,
    rightWidth: Dp = 290.dp,
    grid: Boolean = true,
    canvas: @Composable BoxScope.() -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        left?.let { Column(Modifier.width(leftWidth).fillMaxHeight().background(EditorColors.panel), content = it); Seam() }
        if (tools.isNotEmpty()) {
            ToolStrip(tools, activeTool, onTool); Seam()
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            canvasBar?.let {
                Row(Modifier.fillMaxWidth().height(36.dp).background(EditorColors.panel).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), content = it)
                SeamH()
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(EditorColors.canvas).then(if (grid) Modifier.canvasGrid() else Modifier).clipToBounds(), content = canvas)
            bottom?.let { SeamH(); Column(Modifier.fillMaxWidth().background(EditorColors.panel), content = it) }
        }
        right?.let { Seam(); Column(Modifier.width(rightWidth).fillMaxHeight().background(EditorColors.panel), content = it) }
    }
}

/** A titled part of a side panel (OUTLINER, PROPERTIES, …), with actions on the right of its header. */
@Composable
fun PanelSection(title: String, modifier: Modifier = Modifier, count: Int? = null, actions: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val extra = AppTheme.extra
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(30.dp).background(EditorColors.header).padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title.uppercase(), style = PixelSection, color = extra.muted, maxLines = 1)
            count?.let { Text("$it", style = PixelSection, color = extra.subtle) }
            Spacer(Modifier.weight(1f))
            actions?.invoke(this)
        }
        SeamH()
        content()
    }
}

/** A row in an outliner: icon, label, something on the right; highlighted when selected. */
@Composable
fun OutlinerRow(icon: ImageVector?, label: String, selected: Boolean, modifier: Modifier = Modifier, tint: Color? = null, indent: Dp = 0.dp,
                trailing: (@Composable RowScope.() -> Unit)? = null, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(
        modifier.fillMaxWidth().height(28.dp).background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(onClick = onClick).padding(start = 10.dp + indent, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.let { AppIcon(it, tint ?: if (selected) MaterialTheme.colorScheme.onSurface else extra.muted, 14.dp) }
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else extra.muted)
        trailing?.invoke(this)
    }
}

/** A label and its value side by side, for property panels. */
@Composable
fun PropertyRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, modifier = Modifier.width(84.dp), maxLines = 1)
        content()
    }
}

@Composable
private fun ToolStrip(tools: List<EditorTool>, active: String?, onTool: (String) -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.width(44.dp).fillMaxHeight().background(EditorColors.panel).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        tools.forEach { t ->
            val on = t.id == active
            WithTooltip(t.label) {
                Box(Modifier.size(34.dp).background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else Color.Transparent)
                    .clickable { onTool(t.id) }, contentAlignment = Alignment.Center) {
                    AppIcon(t.icon, if (on) MaterialTheme.colorScheme.onSurface else extra.muted, 17.dp)
                }
            }
        }
    }
}

@Composable fun Seam() = Box(Modifier.width(1.dp).fillMaxHeight().background(EditorColors.seam))
@Composable fun SeamH() = Box(Modifier.fillMaxWidth().height(1.dp).background(EditorColors.seam))

/** The faint grid a canvas is drawn on. */
@Composable
fun Modifier.canvasGrid(step: Dp = 24.dp): Modifier {
    val dot = AppTheme.extra.hairline.copy(alpha = 0.55f)
    return drawBehind {
        val s = step.toPx()
        var x = (size.width / 2) % s
        while (x < size.width) {
            var y = (size.height / 2) % s
            while (y < size.height) { drawRect(dot, Offset(x, y), androidx.compose.ui.geometry.Size(2f, 2f)); y += s }
            x += s
        }
    }
}

/** A hint in the middle of an empty canvas. */
@Composable
fun BoxScope.CanvasHint(title: String, text: String, icon: ImageVector? = null) {
    val extra = AppTheme.extra
    Column(Modifier.align(Alignment.Center).widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        icon?.let { AppIcon(it, extra.subtle, 32.dp) }
        Text(title, style = MaterialTheme.typography.titleMedium, color = extra.muted)
        Text(text, style = MaterialTheme.typography.bodySmall, color = extra.subtle, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
