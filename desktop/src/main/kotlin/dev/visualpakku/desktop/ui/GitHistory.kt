package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.changes.ProjectChange
import dev.visualpakku.core.changes.ProjectChangeKind
import dev.visualpakku.core.git.GraphRow
import dev.visualpakku.core.git.HistoryEntry
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

private val LaneWidth = 16.dp
private val NodeY = 21.dp

/** Lane colors: block-game greens, sky, gold, redstone … repeating. */
private val laneColors = listOf(
    Color(0xFF7BC74D), Color(0xFF5FB4E8), Color(0xFFF2C53D), Color(0xFFE0685A),
    Color(0xFFB57EDC), Color(0xFF5FD8C0), Color(0xFFE89A4F),
)
private fun laneColor(i: Int) = laneColors[i % laneColors.size]

/**
 * The pack's history as a commit graph: every branch (also those only on GitHub), with what each
 * commit did to the pack. Click a commit for the details.
 */
@Composable
fun GitHistory(
    history: List<HistoryEntry>?, modifier: Modifier = Modifier, initiallyExpanded: String? = null,
    /** Opens a changed project: its page in the pack, or a search if it's gone. */
    onOpenProject: (ProjectChange) -> Unit = {},
) {
    val extra = AppTheme.extra
    when {
        history == null -> Row(modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(tr("Reading the history …", "Lese den Verlauf …"), color = extra.muted)
        }
        history.isEmpty() -> Text(tr("No versions yet.", "Noch keine Versionen."), modifier.padding(12.dp), color = extra.muted)
        else -> {
            val graphWidth = LaneWidth * (history.maxOf { it.graph.width }.coerceAtMost(8)) + 10.dp
            var expanded by remember { mutableStateOf(initiallyExpanded) }
            LazyColumn(modifier.clip(MaterialTheme.shapes.large).background(extra.card), contentPadding = PaddingValues(vertical = 6.dp)) {
                items(history, key = { it.id }) { e ->
                    HistoryRow(e, graphWidth, expanded == e.id, onOpenProject) { expanded = if (expanded == e.id) null else e.id }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, graphWidth: Dp, expanded: Boolean, onOpenProject: (ProjectChange) -> Unit, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .background(if (expanded) MaterialTheme.colorScheme.background.copy(alpha = 0.5f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp),
    ) {
        GraphCell(e, Modifier.width(graphWidth).fillMaxHeight())
        Column(Modifier.weight(1f).padding(vertical = 7.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // subject and refs take the free space; author and time stay right-aligned in every row
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(e.subject, fontWeight = if (e.isHead) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    e.branches.forEach { RefPill(it, laneColor(e.graph.lane), current = e.isHead) }
                    e.remoteBranches.forEach { RefPill(it, extra.muted, remote = true) }
                }
                Avatar(e.author, e.authorEmail, 18.dp)
                Text(e.author, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
                WithTooltip(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.systemDefault())
                    .format(java.time.Instant.ofEpochSecond(e.timeEpochSeconds))) {
                    Text(ago(e.timeEpochSeconds * 1000), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChangeChips(e)
                if (!e.pushed) Pill(tr("not uploaded", "nicht hochgeladen"), extra.warning)
                Spacer(Modifier.weight(1f))
                Text(e.shortId, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = extra.subtle)
            }
            if (expanded) Details(e, onOpenProject)
        }
    }
}

@Composable
private fun GraphCell(e: HistoryEntry, modifier: Modifier) {
    val head = MaterialTheme.colorScheme.onSurface
    val bg = AppTheme.extra.card
    Canvas(modifier) {
        val g: GraphRow = e.graph
        val node = NodeY.toPx()
        val stroke = 2.dp.toPx()
        fun x(i: Int) = LaneWidth.toPx() * i + LaneWidth.toPx() / 2 + 2.dp.toPx()
        fun curve(from: Offset, to: Offset, color: Color) {
            if (from.x == to.x) { drawLine(color, from, to, stroke); return }
            val p = Path().apply {
                moveTo(from.x, from.y)
                val midY = from.y + (to.y - from.y) / 2
                cubicTo(from.x, midY, to.x, midY, to.x, to.y)
            }
            drawPath(p, color, style = Stroke(stroke))
        }
        // lanes coming in from above
        g.before.forEachIndexed { j, id ->
            if (id == null) return@forEachIndexed
            if (id == e.id) curve(Offset(x(j), 0f), Offset(x(g.lane), node), laneColor(j))
            else {
                val k = g.after.indexOf(id).takeIf { it >= 0 } ?: j
                curve(Offset(x(j), 0f), Offset(x(k), size.height), laneColor(j))
            }
        }
        // to the parents below
        e.parents.forEach { p ->
            val k = g.after.indexOf(p)
            if (k >= 0) curve(Offset(x(g.lane), node), Offset(x(k), size.height), laneColor(k))
        }
        val c = laneColor(g.lane)
        val center = Offset(x(g.lane), node)
        if (e.isHead) drawCircle(head, 7.5.dp.toPx(), center)
        drawCircle(c, 5.5.dp.toPx(), center)
        // not on GitHub yet: hollow
        if (!e.pushed) drawCircle(bg, 3.dp.toPx(), center)
    }
}

@Composable
private fun RefPill(name: String, color: Color, current: Boolean = false, remote: Boolean = false) {
    Row(
        Modifier.clip(MaterialTheme.shapes.small).background(color.copy(alpha = if (current) 0.25f else 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (remote) PixelIcon(PixelIcons.GitHub, 10.dp, color = color) else AppIcon(Icons.GitBranch, color, 10.dp)
        Text(name, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ChangeChips(e: HistoryEntry) {
    val extra = AppTheme.extra
    val c = e.changes
    c.createdWith?.let { n ->
        Chip(Icons.Sparkles, trn(n, "Pack created with 1 project", "Pack created with $n projects", "Pack mit 1 Projekt angelegt", "Pack mit $n Projekten angelegt"), MaterialTheme.colorScheme.primary)
        return
    }
    val added = c.count(ProjectChangeKind.ADDED)
    val removed = c.count(ProjectChangeKind.REMOVED)
    val updated = c.count(ProjectChangeKind.UPDATED)
    val sides = c.count(ProjectChangeKind.SIDE_CHANGED)
    if (added > 0) Chip(Icons.Plus, trn(added, "1 added", "$added added", "1 neu", "$added neu"), MaterialTheme.colorScheme.primary)
    if (removed > 0) Chip(Icons.Trash2, trn(removed, "1 removed", "$removed removed", "1 entfernt", "$removed entfernt"), MaterialTheme.colorScheme.error)
    if (updated > 0) Chip(Icons.RefreshCw, trn(updated, "1 updated", "$updated updated", "1 aktualisiert", "$updated aktualisiert"), MaterialTheme.colorScheme.secondary)
    if (sides > 0) Chip(Icons.Monitor, trn(sides, "1 side", "$sides sides", "1 Seite", "$sides Seiten"), extra.sideClient)
    if (c.otherFiles.isNotEmpty()) Chip(Icons.FileDiff, trn(c.otherFiles.size, "1 file", "${c.otherFiles.size} files", "1 Datei", "${c.otherFiles.size} Dateien"), extra.muted)
    if (added + removed + updated + sides == 0 && c.otherFiles.isEmpty()) Text(tr("no changes", "keine Änderungen"), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
}

@Composable
private fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AppIcon(icon, color, 11.dp)
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun Details(e: HistoryEntry, onOpenProject: (ProjectChange) -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.padding(top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (e.body.isNotBlank()) Text(e.body, style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(bottom = 4.dp))
        e.changes.projects.take(40).forEach { ChangeLine(it, onOpenProject) }
        if (e.changes.projects.size > 40) Text(tr("and ${e.changes.projects.size - 40} more", "und ${e.changes.projects.size - 40} weitere"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        if (e.changes.otherFiles.isNotEmpty()) {
            Text(tr("Files", "Dateien"), style = MaterialTheme.typography.labelSmall, color = extra.subtle, modifier = Modifier.padding(top = 4.dp))
            e.changes.otherFiles.take(15).forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (e.changes.otherFiles.size > 15) Text(tr("and ${e.changes.otherFiles.size - 15} more", "und ${e.changes.otherFiles.size - 15} weitere"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
        Text(tr("Version ${e.id}", "Version ${e.id}"), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = extra.subtle, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ChangeLine(c: ProjectChange, onOpen: (ProjectChange) -> Unit) {
    val extra = AppTheme.extra
    val (icon, color) = when (c.kind) {
        ProjectChangeKind.ADDED -> Icons.Plus to MaterialTheme.colorScheme.primary
        ProjectChangeKind.REMOVED -> Icons.Trash2 to MaterialTheme.colorScheme.error
        ProjectChangeKind.UPDATED -> Icons.RefreshCw to MaterialTheme.colorScheme.secondary
        ProjectChangeKind.SIDE_CHANGED -> Icons.Monitor to extra.sideClient
        else -> Icons.Pin to extra.muted
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(icon, color, 12.dp)
        // the name opens the project's page
        Row(
            Modifier.clip(MaterialTheme.shapes.small).pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                .clickable { onOpen(c) }.padding(horizontal = 4.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(c.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                color = MaterialTheme.colorScheme.onSurface, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
            AppIcon(Icons.ChevronRight, extra.subtle, 12.dp)
        }
        val detail = when (c.kind) {
            ProjectChangeKind.UPDATED -> "${c.before} → ${c.after}"
            ProjectChangeKind.SIDE_CHANGED -> "${sideWord(c.before)} → ${sideWord(c.after)}"
            ProjectChangeKind.ADDED -> c.after
            ProjectChangeKind.REMOVED -> c.before
            else -> null
        }
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

private fun sideWord(side: String?) = when (side?.uppercase()) {
    "CLIENT" -> tr("client", "Client")
    "SERVER" -> tr("server", "Server")
    "BOTH" -> tr("both", "beide")
    else -> side ?: "?"
}

/** GitHub avatar for noreply addresses (what Visual Pakku commits with), else initials. */
@Composable
private fun Avatar(name: String, email: String, size: Dp) {
    val id = Regex("^(\\d+)\\+[^@]+@users\\.noreply\\.github\\.com$").find(email)?.groupValues?.get(1)
    if (id != null) ProjectIcon("https://avatars.githubusercontent.com/u/$id?s=64", name, size, size / 2)
    else Box(Modifier.size(size).clip(CircleShape).background(laneColor(name.hashCode().mod(laneColors.size)).copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}
