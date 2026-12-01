package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.tr
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.graph.GraphLayout
import dev.visualpakku.core.graph.GraphSlices
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlin.math.roundToInt

private enum class GraphMode {
    FOCUS, OVERVIEW;

    val label: String get() = if (this == FOCUS) tr("Focus", "Fokus") else tr("Overview", "Übersicht")
}

private data class GNode(val id: String, val name: String, val entryId: String?, val iconUrl: String?)
private data class GEdge(val from: String, val to: String, val type: DependencyType)
private data class NodeSize(val w: Dp, val h: Dp, val gapX: Dp, val gapY: Dp, val compact: Boolean)

private val FocusSize = NodeSize(204.dp, 44.dp, 28.dp, 70.dp, compact = false)
private val OverviewSize = NodeSize(150.dp, 28.dp, 14.dp, 40.dp, compact = true)
private const val MAX_SHOWN_DEPENDENTS = 12

/**
 * Dependency graph with two modes, because the full graph of a real pack is unreadable:
 * - Focus: one project, its dependencies (3 levels) and its dependents.
 * - Overview: compact nodes; libraries with many dependents (Fabric API, …) are listed as chips
 *   instead of drawing dozens of edges into them.
 */
@Composable
fun GraphView(
    details: PackDetails,
    graph: DependencyGraph?,
    meta: Map<String, ProjectMeta>,
    selected: String?,
    onSelect: (String?) -> Unit,
    /** Open focused on this project ("Show in dependency graph") without selecting it. */
    focus: String? = null,
) {
    val extra = AppTheme.extra
    if (graph == null) {
        CenteredMessage(tr("Loading dependencies …", "Lade Abhängigkeiten …"), icon = Icons.Layers)
        return
    }
    var mode by remember { mutableStateOf(if ((focus ?: selected) != null) GraphMode.FOCUS else GraphMode.OVERVIEW) }
    var focusId by remember { mutableStateOf(focus ?: selected) }
    LaunchedEffect(focus) { if (focus != null) { focusId = focus; mode = GraphMode.FOCUS } }
    var showOptional by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(selected) { if (selected != null) { focusId = selected; mode = GraphMode.FOCUS } }

    val (nodes, edges) = remember(details, graph, showOptional, meta) {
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
            val target = d.installedEntryId ?: "missing:${d.platformId}".also { id -> ns.getOrPut(id) { GNode(id, d.name, null, d.iconUrl) } }
            es += GEdge(e.id, target, d.type)
        }
        ns.values.toList() to es
    }
    val byId = remember(nodes) { nodes.associateBy { it.id } }
    val dependentCount = remember(edges) { edges.groupingBy { it.to }.eachCount() }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmented(GraphMode.entries, mode, { it.label }, { mode = it })
            SearchField(query, { query = it }, tr("Search mod …", "Mod suchen …"), Modifier.width(220.dp), leadingIcon = Icons.Search)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(showOptional, { showOptional = it }, Modifier.size(28.dp))
                Text(tr("Optional", "Optionale"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            Spacer(Modifier.weight(1f))
            Legend()
        }
        Spacer(Modifier.height(10.dp))

        // Search results jump straight into focus mode.
        if (query.isNotBlank()) {
            val hits = nodes.filter { it.name.contains(query, ignoreCase = true) }.take(12)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hits.isEmpty()) Text(tr("No match.", "Kein Treffer."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                hits.forEach { n -> NodeChip(n, null) { focusId = n.id; mode = GraphMode.FOCUS; query = ""; n.entryId?.let(onSelect) } }
            }
        }

        when (mode) {
            GraphMode.FOCUS -> {
                val center = focusId?.takeIf { it in byId }
                if (center == null) {
                    FocusPicker(nodes, dependentCount) { n -> focusId = n.id; n.entryId?.let(onSelect) }
                } else {
                    val dependencyEdges = edges.filter { it.type != DependencyType.INCOMPATIBLE }.map { it.from to it.to }
                    val dependents = dependencyEdges.filter { it.second == center }.map { it.first }
                    // A library many mods depend on would fan out into dozens of nodes: summarize instead.
                    val collapse = dependents.size > MAX_SHOWN_DEPENDENTS
                    val keep = GraphSlices.focus(dependencyEdges, center, depthUp = if (collapse) 0 else 1) +
                        edges.filter { it.type == DependencyType.INCOMPATIBLE && (it.from == center || it.to == center) }.flatMap { listOf(it.from, it.to) }
                    val summaryId = "summary:$center"
                    val visible = nodes.filter { it.id in keep } +
                        if (collapse) listOf(GNode(summaryId, tr("Needed by ${dependents.size}", "Gebraucht von ${dependents.size}"), null, null)) else emptyList()
                    val shownEdges = edges.filter { it.from in keep && it.to in keep } +
                        if (collapse) listOf(GEdge(summaryId, center, DependencyType.REQUIRED)) else emptyList()
                    GraphCanvas(visible, shownEdges, FocusSize, selected = center, onSelect = { id ->
                        if (id == summaryId) byId[center]?.entryId?.let(onSelect)
                        else { focusId = id; byId[id]?.entryId?.let(onSelect) }
                    })
                }
            }
            GraphMode.OVERVIEW -> {
                val hubs = remember(edges) { GraphSlices.hubs(edges.filter { it.type == DependencyType.REQUIRED }.map { it.from to it.to }) }
                if (hubs.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                        Text(tr("Shared libraries", "Gemeinsame Bibliotheken"), style = MaterialTheme.typography.labelMedium, color = extra.muted)
                        Spacer(Modifier.width(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            hubs.entries.sortedByDescending { it.value }.forEach { (id, count) ->
                                byId[id]?.let { n -> NodeChip(n, count) { focusId = id; mode = GraphMode.FOCUS; n.entryId?.let(onSelect) } }
                            }
                        }
                    }
                }
                val shownEdges = edges.filter { it.to !in hubs }
                val linked = shownEdges.flatMap { listOf(it.from, it.to) }.toSet()
                val visible = nodes.filter { it.id in linked }
                if (visible.isEmpty()) {
                    CenteredMessage(tr("No further connections", "Keine weiteren Verbindungen"), tr("All dependencies go through the libraries above.", "Alle Abhängigkeiten laufen über die Bibliotheken oben."), icon = Icons.Layers)
                } else {
                    GraphCanvas(visible, shownEdges, OverviewSize, selected = selected, onSelect = { id ->
                        focusId = id; mode = GraphMode.FOCUS; byId[id]?.entryId?.let(onSelect)
                    })
                }
            }
        }
    }
}

/** Starting point for focus mode: the most depended-on projects first. */
@Composable
private fun FocusPicker(nodes: List<GNode>, dependents: Map<String, Int>, onPick: (GNode) -> Unit) {
    Column {
        Text(tr("Pick a mod to see its dependencies.", "Wähle einen Mod, um seine Abhängigkeiten zu sehen."), color = AppTheme.extra.muted, modifier = Modifier.padding(bottom = 10.dp))
        LazyVerticalGrid(GridCells.Adaptive(200.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(nodes.filter { it.entryId != null }.sortedWith(compareByDescending<GNode> { dependents[it.id] ?: 0 }.thenBy { it.name.lowercase() }), key = { it.id }) { n ->
                NodeChip(n, dependents[n.id], Modifier.fillMaxWidth()) { onPick(n) }
            }
        }
    }
}

@Composable
private fun NodeChip(n: GNode, count: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.hoverScale(1.03f).clip(androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(AppTheme.extra.card)
            .border(1.dp, if (n.entryId == null) AppTheme.extra.warning else MaterialTheme.colorScheme.outline, androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(n.iconUrl, n.name, 20.dp, 5.dp)
        Spacer(Modifier.width(6.dp))
        // mod names in the body font, like everywhere else
        Text(n.name, style = MaterialTheme.typography.bodySmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
        if (count != null && count > 0) {
            Spacer(Modifier.width(6.dp))
            Pill("$count", AppTheme.extra.muted, filled = true)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GraphCanvas(visibleNodes: List<GNode>, edges: List<GEdge>, size: NodeSize, selected: String?, onSelect: (String) -> Unit) {
    val extra = AppTheme.extra
    val layout = remember(visibleNodes, edges) {
        GraphLayout.layoutComponents(
            visibleNodes.map { it.id }, edges.filter { it.type != DependencyType.INCOMPATIBLE }.map { it.from to it.to },
            maxWidth = if (size.compact) 14 else 8, maxPerRow = if (size.compact) 6 else 8,
        )
    }
    var scale by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var hovered by remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val nodeW = with(density) { size.w.toPx() }; val nodeH = with(density) { size.h.toPx() }
    val gapX = with(density) { size.gapX.toPx() }; val gapY = with(density) { size.gapY.toPx() }

    val contentW = layout.width * (nodeW + gapX)
    fun pos(id: String): Offset? = layout.positions[id]?.let { p -> Offset(p.x * (nodeW + gapX), p.y * (nodeH + gapY)) }
    val contentH = layout.height * (nodeH + gapY)

    fun fit() {
        if (viewport.width == 0 || contentW == 0f) return
        scale = minOf(viewport.width / (contentW + gapX * 2), viewport.height / (contentH + gapY), 1.1f).coerceIn(0.3f, 1.1f)
        pan = Offset((viewport.width - contentW * scale) / 2, gapY * 0.4f)
    }
    LaunchedEffect(layout, viewport) { fit() }

    val focus = hovered ?: selected
    val focusEdges = edges.filter { it.from == focus || it.to == focus }.toSet()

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
                val c = change.position
                pan = c - (c - pan) * (newScale / scale)
                scale = newScale
            },
    ) {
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
                        path, color.copy(alpha = if (dimmed) color.alpha * 0.3f else color.alpha),
                        style = Stroke(
                            width = (if (highlighted) 2.2f else 1.2f) * density.density,
                            pathEffect = if (e.type != DependencyType.REQUIRED) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
                        ),
                    )
                }
            }
            for (n in visibleNodes) {
                val p = pos(n.id) ?: continue
                val related = focus == null || n.id == focus || focusEdges.any { it.from == n.id || it.to == n.id }
                GraphNode(
                    n, size, selected = n.id == selected, dimmed = !related,
                    onHover = { h -> hovered = if (h) n.id else if (hovered == n.id) null else hovered },
                    onClick = { onSelect(n.id) },
                    modifier = Modifier.offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) },
                )
            }
        }
        IconAction(Icons.Search, tr("Fit to view", "Einpassen"), extra.muted, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) { fit() }
    }
}

@Composable
private fun GraphNode(n: GNode, size: NodeSize, selected: Boolean, dimmed: Boolean, onHover: (Boolean) -> Unit, onClick: () -> Unit, modifier: Modifier) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(isHovered) { onHover(isHovered) }
    val summary = n.id.startsWith("summary:")
    val missing = n.entryId == null && !summary
    val border by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.primary
            missing -> extra.warning
            isHovered -> extra.muted
            else -> MaterialTheme.colorScheme.outline
        },
    )
    val shape = RoundedCornerShape(if (size.compact) 7.dp else 10.dp)
    Row(
        modifier.size(size.w, size.h).hoverScale(1.05f)
            .graphicsLayer { alpha = if (dimmed) 0.35f else 1f }
            .clip(shape)
            .background(if (missing) MaterialTheme.colorScheme.background else if (summary) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else extra.card)
            .border(if (selected) 2.dp else 1.dp, border, shape)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = if (size.compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (summary) AppIcon(Icons.Layers, MaterialTheme.colorScheme.primary, if (size.compact) 16.dp else 22.dp)
        else ProjectIcon(n.iconUrl, n.name, if (size.compact) 16.dp else 26.dp, if (size.compact) 4.dp else 7.dp)
        Spacer(Modifier.width(if (size.compact) 5.dp else 8.dp))
        Column(Modifier.weight(1f)) {
            Text(n.name, style = if (size.compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (missing && !size.compact) Text(tr("missing from pack", "fehlt im Pack"), style = MaterialTheme.typography.labelSmall, color = extra.warning)
        }
    }
}

@Composable
private fun Legend() {
    val extra = AppTheme.extra
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem(tr("required", "benötigt"), extra.subtle, dashed = false)
        LegendItem(tr("optional", "optional"), extra.subtle, dashed = true)
        LegendItem(tr("conflict", "Konflikt"), MaterialTheme.colorScheme.error, dashed = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).border(1.dp, extra.warning, androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)))
            Spacer(Modifier.width(6.dp))
            Text(tr("missing", "fehlt"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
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
