package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.graph.GraphLayout
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlin.math.roundToInt

private val NodeW = 184.dp
private val NodeH = 44.dp
private val GapX = 28.dp
private val GapY = 70.dp

private data class GNode(val id: String, val name: String, val entryId: String?, val iconUrl: String?)
private data class GEdge(val from: String, val to: String, val type: DependencyType)

/** Interactive dependency graph: drag to pan, scroll to zoom, click a node to open its details. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GraphView(
    details: PackDetails,
    graph: DependencyGraph?,
    meta: Map<String, ProjectMeta>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    val extra = AppTheme.extra
    if (graph == null) {
        CenteredMessage("Lade Abhängigkeiten …", icon = Icons.Layers)
        return
    }
    var showOptional by remember { mutableStateOf(true) }
    var hideIsolated by remember { mutableStateOf(true) }

    // Nodes: pack mods/data packs + ghost nodes for dependencies that are missing from the pack.
    val (nodes, edges) = remember(details, graph, showOptional) {
        val entries = details.projects.filter { it.kind == ProjectKind.MOD || it.kind == ProjectKind.DATA_PACK }
        val ns = LinkedHashMap<String, GNode>()
        entries.forEach { ns[it.id] = GNode(it.id, it.name, it.id, meta[it.id]?.iconUrl) }
        val es = mutableListOf<GEdge>()
        for (e in entries) for (d in graph.of(e.id)) {
            when (d.type) {
                DependencyType.EMBEDDED -> continue
                DependencyType.OPTIONAL -> if (!showOptional) continue
                DependencyType.INCOMPATIBLE -> if (d.installedEntryId == null) continue
                DependencyType.REQUIRED -> Unit
            }
            val target = d.installedEntryId ?: "missing:${d.platformId}".also { id ->
                ns.getOrPut(id) { GNode(id, d.name, null, d.iconUrl) }
            }
            es += GEdge(e.id, target, d.type)
        }
        ns.values.toList() to es
    }
    val visibleNodes = remember(nodes, edges, hideIsolated) {
        if (!hideIsolated) nodes else { val linked = edges.flatMap { listOf(it.from, it.to) }.toSet(); nodes.filter { it.id in linked } }
    }
    val layout = remember(visibleNodes, edges) {
        GraphLayout.layout(visibleNodes.map { it.id }, edges.filter { it.type != DependencyType.INCOMPATIBLE }.map { it.from to it.to })
    }

    var scale by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var hovered by remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val nodeW = with(density) { NodeW.toPx() }; val nodeH = with(density) { NodeH.toPx() }
    val gapX = with(density) { GapX.toPx() }; val gapY = with(density) { GapY.toPx() }

    // Centre each row horizontally so the graph reads as a tree.
    val rowSizes = layout.placements.values.groupingBy { it.row }.eachCount()
    val contentW = layout.maxColumns * (nodeW + gapX)
    fun pos(id: String): Offset? = layout.placements[id]?.let { p ->
        val rowW = rowSizes.getValue(p.row) * (nodeW + gapX)
        Offset((contentW - rowW) / 2 + p.column * (nodeW + gapX), p.row * (nodeH + gapY) +
            (if (layout.isolatedFromRow != null && p.row >= layout.isolatedFromRow!!) gapY * 0.6f else 0f))
    }
    val contentH = layout.rows * (nodeH + gapY)

    fun fit() {
        if (viewport.width == 0 || contentW == 0f) return
        scale = minOf(viewport.width / (contentW + gapX * 2), viewport.height / (contentH + gapY), 1.2f).coerceIn(0.25f, 1.2f)
        pan = Offset((viewport.width - contentW * scale) / 2, gapY * 0.4f)
    }
    LaunchedEffect(layout, viewport) { fit() }

    val focus = hovered ?: selected
    val focusEdges = edges.filter { it.from == focus || it.to == focus }.toSet()

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(extra)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(showOptional, { showOptional = it }, Modifier.size(28.dp))
                Text("Optionale", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(hideIsolated, { hideIsolated = it }, Modifier.size(28.dp))
                Text("Nur verbundene", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            IconAction(Icons.Search, "Einpassen", extra.muted) { fit() }
        }
        Spacer(Modifier.height(8.dp))

        Box(
            Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(extra.card.copy(alpha = 0.5f))
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                .clipToBounds()
                .onSizeChanged { viewport = it }
                .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); pan += drag } }
                .onPointerEvent(PointerEventType.Scroll) { ev ->
                    val change = ev.changes.first()
                    val factor = if (change.scrollDelta.y > 0) 0.9f else 1.1f
                    val newScale = (scale * factor).coerceIn(0.2f, 2.5f)
                    // zoom around the cursor
                    val c = change.position
                    pan = c - (c - pan) * (newScale / scale)
                    scale = newScale
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(null) },
        ) {
            if (visibleNodes.isEmpty()) {
                CenteredMessage("Keine Abhängigkeiten", "Kein Mod in diesem Pack hat Abhängigkeiten.", icon = Icons.Layers)
            }
            Box(
                Modifier.graphicsLayer {
                    translationX = pan.x; translationY = pan.y
                    scaleX = scale; scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                },
            ) {
                val requiredColor = extra.subtle.copy(alpha = 0.7f)
                val optionalColor = extra.subtle.copy(alpha = 0.45f)
                val conflictColor = MaterialTheme.colorScheme.error
                val accent = MaterialTheme.colorScheme.primary
                Canvas(Modifier.size(with(density) { contentW.toDp() }, with(density) { contentH.toDp() })) {
                    for (e in edges) {
                        val a = pos(e.from) ?: continue
                        val b = pos(e.to) ?: continue
                        val start = Offset(a.x + nodeW / 2, a.y + nodeH)
                        val end = Offset(b.x + nodeW / 2, b.y)
                        val path = Path().apply {
                            moveTo(start.x, start.y)
                            val dy = (end.y - start.y).coerceAtLeast(gapY) * 0.5f
                            cubicTo(start.x, start.y + dy, end.x, end.y - dy, end.x, end.y)
                        }
                        val highlighted = e in focusEdges
                        val color = when {
                            e.type == DependencyType.INCOMPATIBLE -> conflictColor
                            highlighted -> accent
                            e.type == DependencyType.OPTIONAL -> optionalColor
                            else -> requiredColor
                        }
                        val dimmed = focus != null && !highlighted
                        drawPath(
                            path, color.copy(alpha = if (dimmed) color.alpha * 0.35f else color.alpha),
                            style = Stroke(
                                width = if (highlighted) 2.4f * density.density else 1.4f * density.density,
                                pathEffect = if (e.type != DependencyType.REQUIRED) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
                            ),
                        )
                    }
                }
                for (n in visibleNodes) {
                    val p = pos(n.id) ?: continue
                    val related = focus == null || n.id == focus || focusEdges.any { it.from == n.id || it.to == n.id }
                    GraphNode(
                        n, selected = n.entryId != null && n.entryId == selected, dimmed = !related,
                        onHover = { h -> hovered = if (h) n.id else if (hovered == n.id) null else hovered },
                        onClick = { n.entryId?.let(onSelect) },
                        modifier = Modifier.offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GraphNode(n: GNode, selected: Boolean, dimmed: Boolean, onHover: (Boolean) -> Unit, onClick: () -> Unit, modifier: Modifier) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(isHovered) { onHover(isHovered) }
    val missing = n.entryId == null
    val border by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primary
            missing -> extra.warning
            isHovered -> extra.muted
            else -> MaterialTheme.colorScheme.outline
        },
    )
    Row(
        modifier.size(NodeW, NodeH).hoverScale(1.04f)
            .graphicsLayer { alpha = if (dimmed) 0.35f else 1f }
            .clip(RoundedCornerShape(10.dp))
            .background(if (missing) MaterialTheme.colorScheme.background else extra.card)
            .border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(10.dp))
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(n.iconUrl, n.name, 26.dp, 7.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(n.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (missing) Text("fehlt im Pack", style = MaterialTheme.typography.labelSmall, color = extra.warning)
        }
    }
}

@Composable
private fun Legend(extra: dev.visualpakku.desktop.theme.ExtraColors) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem("benötigt", extra.subtle, dashed = false)
        LegendItem("optional", extra.subtle, dashed = true)
        LegendItem("Konflikt", MaterialTheme.colorScheme.error, dashed = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).border(1.dp, extra.warning, RoundedCornerShape(3.dp)))
            Spacer(Modifier.width(6.dp))
            Text("fehlt", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        Text("Ziehen zum Verschieben, Scrollen zum Zoomen", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}

@Composable
private fun LegendItem(label: String, color: Color, dashed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp, 10.dp)) {
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2f,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5f, 4f)) else null)
        }
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}
