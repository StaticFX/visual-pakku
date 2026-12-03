package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.studio.ModRequirement
import dev.visualpakku.core.studio.ftbquests.Chapter
import dev.visualpakku.core.studio.ftbquests.Quest
import dev.visualpakku.core.studio.ftbquests.QuestBook
import dev.visualpakku.core.studio.items.ItemIndex
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*
import java.nio.file.Files
import kotlin.io.path.isRegularFile
import kotlin.math.roundToInt

/**
 * "Quests" for FTB Quests: the book's chapters, each as a canvas of quests with their dependency
 * lines. Drag a quest to move it, Shift-click another to make it a dependency (again to remove it),
 * edit texts in the inspector, add and delete quests. Edits change only what they touch in the files.
 */
object QuestTool : StudioTool {
    override val id = "ftbquests"
    override val title get() = tr("Quests", "Quests")
    override val subtitle get() = tr("Your FTB Quests book: chapters, quests and how they lead into each other.", "Dein FTB-Quests-Buch: Kapitel, Quests und wie sie aufeinander aufbauen.")
    override val icon = Icons.ListChecks
    override val fillsEditor = true
    // FTB's mods are on CurseForge only
    override val requirements = listOf(ModRequirement("FTB Quests", setOf("ftbquests"), curseforge = "ftb-quests-forge"))

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun Content(ctx: StudioContext) {
        val extra = AppTheme.extra
        val index by produceState(ItemIndex.EMPTY, ctx.details) { value = runCatching { ctx.itemIndex() }.getOrDefault(ItemIndex.EMPTY) }
        val paths = remember(ctx.details) {
            val dir = ctx.packDir.resolve(QuestBook.DIR)
            if (!Files.isDirectory(dir)) emptyList()
            else Files.walk(dir).use { s -> s.filter { it.isRegularFile() && it.toString().endsWith(".snbt") }.map { ctx.packDir.relativize(it).toString().replace('\\', '/') }.toList() }
        }
        // the book as it will be after the planned changes
        val book = remember(paths, ctx.staged) { QuestBook.read(paths, ctx.effectiveText) }
        if (book == null) {
            EditorLayout {
                CanvasHint(tr("No quest book yet", "Noch kein Quest-Buch"),
                    tr("Start the game once with FTB Quests and open the quest book in edit mode. Then edit it here.",
                        "Starte das Spiel einmal mit FTB Quests und öffne das Quest-Buch im Bearbeitungsmodus. Danach hier bearbeiten."), Icons.ListChecks)
            }
            return
        }
        // all of the tool's edits are one planned change, file by file
        fun commit(files: Map<String, String>) {
            if (files.isEmpty()) return
            ctx.stage(Change.EditFiles(
                tool = id, label = tr("Edit the quest book", "Quest-Buch bearbeiten"),
                files = (ctx.staged?.files.orEmpty() + files), overrides = mapOf("config" to OverrideScope.COMMON),
                summary = trn((ctx.staged?.files.orEmpty() + files).size, "1 quest file", "${(ctx.staged?.files.orEmpty() + files).size} quest files", "1 Quest-Datei", "${(ctx.staged?.files.orEmpty() + files).size} Quest-Dateien"),
            ))
        }
        var chapterId by remember(book.chapters.map { it.id }) { mutableStateOf(book.chapters.firstOrNull()?.id) }
        var selected by remember { mutableStateOf<String?>(null) }
        var adding by remember { mutableStateOf(false) }
        val chapter = book.chapters.firstOrNull { it.id == chapterId }

        // tools: select & move, link (click a quest: it needs the selected one), add
        var tool by remember { mutableStateOf("select") }
        EditorLayout(
            left = {
                PanelSection(tr("Chapters", "Kapitel"), Modifier.weight(1f), count = book.chapters.size) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                        book.chapters.forEach { c ->
                            OutlinerRow(Icons.ListChecks, c.label, c.id == chapterId, trailing = {
                                Text("${c.quests.size}", style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                            }) { chapterId = c.id; selected = null }
                        }
                    }
                }
            },
            tools = listOf(
                EditorTool("select", Icons.MousePointer, tr("Select and move", "Auswählen und verschieben")),
                EditorTool("link", Icons.Link2, tr("Link: click a quest to make it need the selected one", "Verknüpfen: Klicke eine Quest, damit sie die gewählte braucht")),
                EditorTool("add", Icons.Plus, tr("Add a quest", "Quest hinzufügen")),
            ),
            activeTool = tool,
            onTool = { t -> if (t == "add") { if (chapter != null) adding = true } else tool = t },
            canvasBar = {
                Text(chapter?.label ?: "", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                Text(if (tool == "link") tr("Click a quest: it needs the selected one (click again to undo)", "Klicke eine Quest: Sie braucht die gewählte (nochmal klicken hebt es auf)")
                    else tr("Drag to move · scroll to zoom · Shift-click to link", "Ziehen zum Verschieben · Scrollen zum Zoomen · Umschalt-Klick zum Verknüpfen"),
                    style = MaterialTheme.typography.labelSmall, color = extra.subtle)
            },
            right = {
                PanelSection(tr("Quest", "Quest"), Modifier.weight(1f)) {
                    val q = selected?.let(book::quest)
                    if (q == null) Text(tr("Select a quest on the map.", "Wähle eine Quest auf der Karte."), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(10.dp))
                    else Inspector(q, book, Modifier.fillMaxSize(),
                        onText = { t, sub -> commit(book.setText(q.id, t, sub)) },
                        onRemoveDependency = { d -> commit(book.setDependency(q.id, d, add = false)) },
                        onDelete = { commit(book.deleteQuest(q.id)); selected = null })
                }
            },
            grid = false,
        ) {
            if (chapter != null) QuestCanvas(chapter, selected, Modifier.fillMaxSize(), linking = tool == "link",
                onSelect = { selected = it },
                onToggleDependency = { q, dep -> commit(book.setDependency(q, dep, add = dep !in (book.quest(q)?.dependencies ?: emptyList()))) },
                onMove = { q, x, y -> commit(book.move(q, x, y)) })
            else CanvasHint(tr("No chapter", "Kein Kapitel"), tr("This quest book has no chapters yet.", "Dieses Quest-Buch hat noch keine Kapitel."))
        }
        if (adding && chapter != null) AddQuestDialog(index, { adding = false }) { title, item, count, reward ->
            // to the right of what's there, on the same row as the selected quest
            val x = (chapter.quests.maxOfOrNull { it.x } ?: -1.0) + 1.5
            val y = selected?.let(book::quest)?.y ?: 0.0
            val (newId, files) = book.addQuest(chapter.id, x, y, title, item, count, reward)
            // a new quest after the selected one needs it
            val withDep = selected?.let { sel ->
                QuestBook.read(paths) { files[it] ?: ctx.effectiveText(it) }?.setDependency(newId, sel, add = true)
            }.orEmpty()
            commit(files + withDep)
            selected = newId; adding = false
        }
    }

    private const val UNIT = 56f // dp per grid cell

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun QuestCanvas(chapter: Chapter, selected: String?, modifier: Modifier, linking: Boolean = false, onSelect: (String?) -> Unit,
                            onToggleDependency: (String, String) -> Unit, onMove: (String, Double, Double) -> Unit) {
        val extra = AppTheme.extra
        val density = androidx.compose.ui.platform.LocalDensity.current
        var pan by remember(chapter.id) { mutableStateOf(Offset.Zero) }
        var zoom by remember(chapter.id) { mutableStateOf(1f) }
        var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        // a quest being dragged: where it is now (grid units), not yet written
        var dragging by remember { mutableStateOf<Pair<String, Offset>?>(null) }
        val unitPx = with(density) { UNIT.dp.toPx() } * zoom
        fun toScreen(x: Double, y: Double) = Offset(size.width / 2f + pan.x + x.toFloat() * unitPx, size.height / 2f + pan.y + y.toFloat() * unitPx)
        fun pos(q: Quest) = dragging?.takeIf { it.first == q.id }?.second?.let { toScreen(it.x.toDouble(), it.y.toDouble()) } ?: toScreen(q.x, q.y)
        val byId = chapter.quests.associateBy { it.id }
        val lineColor = extra.muted.copy(alpha = 0.6f)
        val activeLine = MaterialTheme.colorScheme.primary

        Box(modifier.background(extra.slot).canvasGrid().clipToBounds()
            .onPointerEvent(PointerEventType.Scroll) { e ->
                val d = e.changes.first().scrollDelta.y
                zoom = (zoom * (if (d > 0) 0.9f else 1.1f)).coerceIn(0.3f, 2.5f)
            }
            .pointerInput(chapter.id) { detectDragGestures { c, drag -> c.consume(); pan += drag } }
            .androidxOnSize { size = it }) {
            // dependency lines, under the nodes
            Canvas(Modifier.matchParentSize()) {
                for (q in chapter.quests) for (d in q.dependencies) {
                    val from = byId[d] ?: continue
                    val hot = q.id == selected || d == selected
                    drawLine(if (hot) activeLine else lineColor, pos(from), pos(q), strokeWidth = (if (hot) 3f else 2f) * zoom)
                }
            }
            val nodeDp = (UNIT * 0.72f * zoom).dp
            for (q in chapter.quests) {
                val p = pos(q)
                val isSel = q.id == selected
                val half = with(density) { nodeDp.toPx() } / 2
                WithTooltip(q.label + (q.tasks.firstOrNull()?.item?.let { "\n$it" } ?: "")) {
                    Box(Modifier.offset { IntOffset((p.x - half).roundToInt(), (p.y - half).roundToInt()) }.size(nodeDp)
                        .clip(if (q.shape == "circle") androidx.compose.foundation.shape.CircleShape else MaterialTheme.shapes.small)
                        .background(if (isSel) MaterialTheme.colorScheme.primaryContainer else extra.card)
                        .border(if (isSel) 2.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else extra.outlineHard,
                            if (q.shape == "circle") androidx.compose.foundation.shape.CircleShape else MaterialTheme.shapes.small)
                        .onPointerEvent(PointerEventType.Press) { e ->
                            // Shift-click: this quest needs the selected one (again: not anymore)
                            if ((linking || e.keyboardModifiers.isShiftPressed) && selected != null && selected != q.id) onToggleDependency(q.id, selected) else onSelect(q.id)
                        }
                        .pointerInput(q.id, zoom) {
                            detectDragGestures(
                                onDragStart = { onSelect(q.id); dragging = q.id to Offset(q.x.toFloat(), q.y.toFloat()) },
                                onDragEnd = {
                                    dragging?.let { (id, at) ->
                                        // snapped to half cells, like FTB's grid
                                        val x = (at.x * 2).roundToInt() / 2.0; val y = (at.y * 2).roundToInt() / 2.0
                                        if (x != q.x || y != q.y) onMove(id, x, y)
                                    }
                                    dragging = null
                                },
                                onDragCancel = { dragging = null },
                            ) { c, drag -> c.consume(); dragging = dragging?.let { (id, at) -> id to (at + drag / unitPx) } }
                        },
                        contentAlignment = Alignment.Center) {
                        Text(q.label.take(2).uppercase(), fontSize = (12 * zoom).coerceAtLeast(7f).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                            color = if (q.optional) extra.subtle else MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    }
                }
            }
            if (chapter.quests.isEmpty()) Text(tr("No quests in this chapter yet.", "Noch keine Quests in diesem Kapitel."), color = extra.subtle, modifier = Modifier.align(Alignment.Center))
        }
    }

    @Composable
    private fun Inspector(q: Quest, book: QuestBook, modifier: Modifier, onText: (String, String) -> Unit, onRemoveDependency: (String) -> Unit, onDelete: () -> Unit) {
        val extra = AppTheme.extra
        var title by remember(q.id, q.title) { mutableStateOf(q.title.orEmpty()) }
        var subtitle by remember(q.id, q.subtitle) { mutableStateOf(q.subtitle.orEmpty()) }
        var confirm by remember(q.id) { mutableStateOf(false) }
        Column(modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(q.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(q.id, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            FieldLabel(tr("Title", "Titel")); TextInput(title, { title = it })
            FieldLabel(tr("Subtitle", "Untertitel")); TextInput(subtitle, { subtitle = it })
            BlockButton(variant = BlockVariant.Secondary, enabled = title != q.title.orEmpty() || subtitle != q.subtitle.orEmpty(), onClick = { onText(title, subtitle) }) {
                Text(tr("Save texts", "Texte übernehmen"))
            }
            Text(tr("&-colour codes like &a work as in FTB Quests.", "&-Farbcodes wie &a funktionieren wie in FTB Quests."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            HorizontalDivider(color = extra.hairline)
            FieldLabel(tr("Tasks", "Aufgaben"))
            q.tasks.forEach { t -> Text("${t.type}${t.item?.let { ": ${t.count ?: 1}× $it" } ?: ""}", style = MaterialTheme.typography.bodySmall) }
            if (q.tasks.isEmpty()) Text("—", color = extra.subtle)
            FieldLabel(tr("Rewards", "Belohnungen"))
            q.rewards.forEach { r -> Text("${r.type}${r.item?.let { ": ${r.count ?: 1}× $it" } ?: ""}", style = MaterialTheme.typography.bodySmall) }
            if (q.rewards.isEmpty()) Text("—", color = extra.subtle)
            HorizontalDivider(color = extra.hairline)
            FieldLabel(tr("Needs first", "Braucht zuerst"))
            q.dependencies.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(book.quest(d)?.label ?: d, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    IconAction(Icons.X, tr("Doesn't need it", "Braucht sie nicht"), extra.subtle) { onRemoveDependency(d) }
                }
            }
            if (q.dependencies.isEmpty()) Text(tr("Nothing: it's open from the start.", "Nichts: Sie ist von Anfang an offen."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            Spacer(Modifier.height(6.dp))
            BlockButton(variant = BlockVariant.Secondary, onClick = { confirm = true }) { IconLabel(Icons.Trash2, tr("Delete quest", "Quest löschen")) }
        }
        if (confirm) Modal({ confirm = false }, width = 440.dp) {
            DialogTitle(tr("Delete \"${q.label}\"?", "„${q.label}“ löschen?"), tr("Quests that need it won't anymore. Players who finished it keep their rewards.", "Quests, die sie brauchen, tun es dann nicht mehr. Spieler, die sie erledigt haben, behalten ihre Belohnungen."))
            DialogButtons(tr("Delete", "Löschen"), { confirm = false; onDelete() }, { confirm = false }, destructive = true)
        }
    }

    @Composable
    private fun AddQuestDialog(index: ItemIndex, onDismiss: () -> Unit, onAdd: (String, String, Long, String?) -> Unit) {
        var title by remember { mutableStateOf("") }
        var item by remember { mutableStateOf("") }
        var count by remember { mutableStateOf("1") }
        var reward by remember { mutableStateOf("") }
        Modal(onDismiss, width = 520.dp) {
            DialogTitle(tr("New quest", "Neue Quest"), tr("A quest to get an item. If a quest is selected, the new one needs it first.", "Eine Quest, ein Item zu besorgen. Ist eine Quest gewählt, braucht die neue sie zuerst."))
            FieldLabel(tr("Title", "Titel")); TextInput(title, { title = it }, placeholder = tr("Get some wood", "Besorge Holz"))
            FieldLabel(tr("Item to get", "Zu besorgendes Item"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ItemPicker(item, { item = it }, index, Modifier.weight(1f))
                TextInput(count, { count = it.filter(Char::isDigit) }, Modifier.width(80.dp), placeholder = "1")
            }
            FieldLabel(tr("Reward item (optional)", "Belohnungs-Item (optional)")); ItemPicker(reward, { reward = it }, index, Modifier.fillMaxWidth(), placeholder = "")
            DialogButtons(tr("Add", "Hinzufügen"), {
                if (item.contains(':')) onAdd(title.trim(), item.trim(), count.toLongOrNull()?.coerceAtLeast(1) ?: 1, reward.trim().ifBlank { null })
            }, onDismiss)
        }
    }
}

/** onSizeChanged, named for what it's used for here. */
private fun Modifier.androidxOnSize(f: (androidx.compose.ui.unit.IntSize) -> Unit) = this.onSizeChanged(f)
