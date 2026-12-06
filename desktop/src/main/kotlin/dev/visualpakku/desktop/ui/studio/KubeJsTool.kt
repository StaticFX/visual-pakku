package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.studio.ModRequirement
import dev.visualpakku.core.studio.StudioCatalog
import dev.visualpakku.core.studio.items.ItemIndex
import dev.visualpakku.core.studio.kubejs.*
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/**
 * "Recipes & tags" with KubeJS, as an editor: the pack's recipe rules, tags and hidden items in the
 * outliner, a tool per kind of rule, the rule itself on the canvas (a crafting grid for recipes),
 * its properties on the right and the pack's items at the bottom, to put into the selected slot.
 * Every change is written right away as KubeJS scripts; hand-written scripts stay as they are.
 */
object KubeJsTool : StudioTool {
    override val id = "kubejs"
    override val title get() = tr("Recipes & tags", "Rezepte & Tags")
    override val subtitle get() = tr("Change recipes, edit tags, hide items. Saved as KubeJS scripts.", "Rezepte ändern, Tags bearbeiten, Items verstecken. Als KubeJS-Skripte gespeichert.")
    override val icon = Icons.Pickaxe
    override val fillsEditor = true
    val KUBEJS = ModRequirement("KubeJS", setOf("kubejs"), modrinth = "kubejs", curseforge = "kubejs")
    override val requirements = listOf(KUBEJS)

    private val JEI = ModRequirement("JEI", setOf("jei"), modrinth = "jei")
    private val REI = ModRequirement("REI", setOf("roughlyenoughitems"), modrinth = "rei")
    private val EMI = ModRequirement("EMI", setOf("emi"), modrinth = "emi")

    /** What the canvas shows: a rule of the pack, or a new one being made with a tool. */
    private sealed interface Sel {
        data class Recipe(val i: Int) : Sel
        data class Tag(val i: Int) : Sel
        data class Hidden(val i: Int) : Sel
        data class New(val tool: String) : Sel
    }

    private val TOOLS get() = listOf(
        EditorTool("shaped", Icons.LayoutGrid, tr("Shaped recipe", "Geformtes Rezept")),
        EditorTool("shapeless", Icons.Shuffle, tr("Shapeless recipe", "Formloses Rezept")),
        EditorTool("replace", Icons.ArrowRightLeft, tr("Replace an ingredient", "Zutat ersetzen")),
        EditorTool("remove", Icons.Minus, tr("Remove recipes", "Rezepte entfernen")),
        EditorTool("tag", Icons.Tag, tr("Edit a tag", "Tag bearbeiten")),
        EditorTool("hide", Icons.EyeOff, tr("Hide an item", "Item verstecken")),
    )

    @Composable
    override fun Content(ctx: StudioContext) {
        val extra = AppTheme.extra
        val index by produceState(ItemIndex.EMPTY, ctx.details) { value = runCatching { ctx.itemIndex() }.getOrDefault(ItemIndex.EMPTY) }
        val jarIds by produceState(emptyMap<String, Set<String>>(), ctx.details) { value = withContext(Dispatchers.IO) { ctx.jarModIds() } }
        var tick by remember { mutableStateOf(0) }
        val rules = remember(ctx.details, tick) { KubeRules.decode(ctx.effectiveText(KubeRules.PATH)) }
        val version = KubeVersion.forMinecraft(ctx.mcVersion)
        fun has(r: ModRequirement) = StudioCatalog.matches(r, ctx.details.projects, jarIds).isNotEmpty()
        val viewer = when { has(JEI) -> RecipeViewer.JEI; has(REI) -> RecipeViewer.REI; has(EMI) -> RecipeViewer.EMI; else -> RecipeViewer.NONE }
        val ownScripts = remember(ctx.details) {
            listOf("server_scripts", "client_scripts", "startup_scripts").flatMap { d ->
                ctx.packDir.resolve("kubejs/$d").takeIf { Files.isDirectory(it) }?.let { dir -> Files.list(dir).use { s -> s.filter { it.isRegularFile() && it.name.endsWith(".js") }.toList() } }.orEmpty()
            }.map { ctx.packDir.relativize(it).toString().replace('\\', '/') }.filter { it !in ScriptWriter.ALL }
        }
        fun save(r: KubeRules, label: String) {
            val scripts = ScriptWriter.write(r, version, viewer).filter { (path, text) -> text != null || ctx.effectiveText(path) != null }
            ctx.stage(Change.EditFiles(tool = id, label = label, files = scripts + (KubeRules.PATH to r.encode()), overrides = mapOf("kubejs" to OverrideScope.COMMON)))
            tick++
        }

        // opens on the first rule, so there's something on the canvas right away
        var sel by remember { mutableStateOf<Sel?>(if (rules.recipes.isNotEmpty()) Sel.Recipe(0) else null) }
        // the slot the item palette fills: 0–8 the grid, 9 the result; other editors use their own numbers
        var focus by remember { mutableStateOf<Int?>(null) }
        // a new rule being made (not in the pack until "Add")
        val draft = remember { Draft() }
        fun startNew(tool: String) { draft.reset(); sel = Sel.New(tool); focus = if (tool == "shaped" || tool == "shapeless") 9 else 0 }

        // the canvas edits these; for rules of the pack every change is saved right away
        val editing: Draft = when (val s = sel) {
            is Sel.Recipe -> remember(s, rules) { Draft.of(rules.recipes.getOrNull(s.i)) }
            is Sel.Tag -> remember(s, rules) { Draft.of(rules.tags.getOrNull(s.i)) }
            is Sel.Hidden -> remember(s, rules) { Draft().also { d -> d.result = rules.hidden.getOrNull(s.i) } }
            else -> draft
        }
        val kind = when (val s = sel) {
            is Sel.Recipe -> when (rules.recipes.getOrNull(s.i)) { is RecipeRule.Shaped -> "shaped"; is RecipeRule.Shapeless -> "shapeless"; is RecipeRule.Replace -> "replace"; is RecipeRule.Remove -> "remove"; null -> null }
            is Sel.Tag -> "tag"; is Sel.Hidden -> "hide"; is Sel.New -> s.tool; null -> null
        }
        fun commit() {
            val built = editing.build(kind ?: return) ?: return
            when (val s = sel) {
                is Sel.Recipe -> (built as? RecipeRule)?.let { r -> if (rules.recipes[s.i] != r) save(rules.copy(recipes = rules.recipes.toMutableList().also { it[s.i] = r }), tr("Change a recipe", "Rezept ändern")) }
                is Sel.Tag -> (built as? TagEdit)?.let { t -> if (rules.tags[s.i] != t) save(rules.copy(tags = rules.tags.toMutableList().also { it[s.i] = t }), tr("Change a tag", "Tag ändern")) }
                is Sel.Hidden -> (built as? String)?.let { h -> if (rules.hidden[s.i] != h) save(rules.copy(hidden = rules.hidden.toMutableList().also { it[s.i] = h }), tr("Change a hidden item", "Verstecktes Item ändern")) }
                else -> Unit
            }
        }
        fun add() {
            when (val built = draft.build(kind ?: return)) {
                is RecipeRule -> { save(rules.copy(recipes = rules.recipes + built), tr("Add a recipe rule", "Rezept-Regel hinzufügen")); sel = Sel.Recipe(rules.recipes.size) }
                is TagEdit -> { save(rules.copy(tags = rules.tags + built), tr("Edit a tag", "Tag bearbeiten")); sel = Sel.Tag(rules.tags.size) }
                is String -> { save(rules.copy(hidden = (rules.hidden + built).distinct()), tr("Hide an item", "Item verstecken")); sel = Sel.Hidden(rules.hidden.size) }
                else -> Unit
            }
        }
        fun delete() {
            when (val s = sel) {
                is Sel.Recipe -> save(rules.copy(recipes = rules.recipes.filterIndexed { j, _ -> j != s.i }), tr("Delete a recipe rule", "Rezept-Regel löschen"))
                is Sel.Tag -> save(rules.copy(tags = rules.tags.filterIndexed { j, _ -> j != s.i }), tr("Delete a tag edit", "Tag-Änderung löschen"))
                is Sel.Hidden -> save(rules.copy(hidden = rules.hidden.filterIndexed { j, _ -> j != s.i }), tr("Show an item again", "Item wieder zeigen"))
                else -> Unit
            }
            sel = null
        }
        // the item palette puts its pick into the focused slot, then moves on to the next empty one
        fun place(item: String) {
            val f = focus ?: return
            editing.set(kind ?: return, f, item)
            if (sel !is Sel.New) commit()
            if (f < 9 && (kind == "shaped" || kind == "shapeless")) focus = (f + 1 until 9).firstOrNull { editing.slots[it] == null } ?: f
            else if (f == 9 && (kind == "shaped" || kind == "shapeless")) focus = (0 until 9).firstOrNull { editing.slots[it] == null } ?: 9
        }

        EditorLayout(
            left = {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    PanelSection(tr("Recipes", "Rezepte"), count = rules.recipes.size, actions = { IconAction(Icons.Plus, tr("New recipe", "Neues Rezept"), extra.muted) { startNew("shaped") } }) {
                        rules.recipes.forEachIndexed { i, r ->
                            OutlinerRow(iconOf(r), describe(r), sel == Sel.Recipe(i), trailing = {
                                if (unknownIn(r, index).isNotEmpty()) AppIcon(Icons.TriangleAlert, extra.warning, 12.dp)
                            }) { sel = Sel.Recipe(i); focus = null }
                        }
                        if (rules.recipes.isEmpty()) EmptyRow(tr("No recipe changes yet", "Noch keine Rezept-Änderungen"))
                    }
                    PanelSection(tr("Tags", "Tags"), count = rules.tags.size, actions = { IconAction(Icons.Plus, tr("Edit a tag", "Tag bearbeiten"), extra.muted) { startNew("tag") } }) {
                        rules.tags.forEachIndexed { i, t -> OutlinerRow(Icons.Tag, "#${t.tag}", sel == Sel.Tag(i)) { sel = Sel.Tag(i); focus = null } }
                        if (rules.tags.isEmpty()) EmptyRow(tr("No tag changes", "Keine Tag-Änderungen"))
                    }
                    PanelSection(tr("Hidden", "Versteckt"), count = rules.hidden.size, actions = { IconAction(Icons.Plus, tr("Hide an item", "Item verstecken"), extra.muted) { startNew("hide") } }) {
                        rules.hidden.forEachIndexed { i, h -> OutlinerRow(Icons.EyeOff, itemLabel(h), sel == Sel.Hidden(i)) { sel = Sel.Hidden(i); focus = 0 } }
                        if (rules.hidden.isEmpty()) EmptyRow(tr("Nothing hidden", "Nichts versteckt"))
                    }
                    if (ownScripts.isNotEmpty()) PanelSection(tr("Your scripts", "Deine Skripte"), count = ownScripts.size) {
                        ownScripts.forEach { OutlinerRow(Icons.FileDiff, it.substringAfterLast('/'), false) {} }
                    }
                }
            },
            tools = TOOLS, activeTool = (sel as? Sel.New)?.tool, onTool = ::startNew,
            canvasBar = {
                Text(when (val s = sel) {
                    null -> tr("Recipes & tags", "Rezepte & Tags")
                    is Sel.New -> TOOLS.first { it.id == s.tool }.label
                    is Sel.Recipe -> rules.recipes.getOrNull(s.i)?.let(::describe) ?: ""
                    is Sel.Tag -> "#" + (rules.tags.getOrNull(s.i)?.tag ?: "")
                    is Sel.Hidden -> tr("Hidden", "Versteckt") + " · " + (rules.hidden.getOrNull(s.i)?.let(::itemLabel) ?: "")
                }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(listOf("KubeJS ${if (version == KubeVersion.V6) "6" else "7"}", viewer.name.takeIf { viewer != RecipeViewer.NONE } ?: tr("no recipe viewer", "kein Rezept-Viewer"),
                    if (index == ItemIndex.EMPTY) tr("reading items …", "lese Items …") else trn(index.items.size, "1 item", "${index.items.size} items", "1 Item", "${index.items.size} Items")).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = extra.subtle)
            },
            bottom = { ItemPalette(index, enabled = focus != null && kind != null) { place(it) } },
            right = {
                PanelSection(tr("Properties", "Eigenschaften"), Modifier.weight(1f)) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (kind == null) Text(tr("Select a rule on the left, or pick a tool to make a new one.", "Wähle links eine Regel oder ein Werkzeug für eine neue."),
                            style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(10.dp))
                        else Properties(kind, editing, index, isNew = sel is Sel.New, onChange = { if (sel !is Sel.New) commit() }, onAdd = ::add, onDelete = ::delete)
                        if (viewer == RecipeViewer.NONE && kind == "hide") Text(tr("The pack has no recipe viewer (JEI, REI or EMI), so hiding does nothing.",
                            "Das Pack hat keinen Rezept-Viewer (JEI, REI oder EMI), Verstecken wirkt also nicht."), style = MaterialTheme.typography.bodySmall, color = extra.warning, modifier = Modifier.padding(10.dp))
                    }
                }
            },
        ) {
            if (kind == null) CanvasHint(tr("Recipes & tags", "Rezepte & Tags"),
                tr("Pick a tool on the left to make a recipe, or select one in the list.", "Wähle links ein Werkzeug für ein Rezept oder eines aus der Liste."), Icons.Pickaxe)
            else Box(Modifier.align(Alignment.Center)) {
                CanvasEditor(kind, editing, index, focus, onFocus = { focus = it }, onClear = { i -> editing.set(kind, i, null); if (sel !is Sel.New) commit() },
                    onChange = { if (sel !is Sel.New) commit() })
            }
        }
    }

    // -- the rule being edited --

    /** A rule as the canvas edits it: grid slots, a result, a count, and the fields of the other kinds. */
    private class Draft {
        val slots = mutableStateListOf<String?>(*arrayOfNulls(9))
        var result by mutableStateOf<String?>(null)
        var count by mutableStateOf(1)
        var filterBy by mutableStateOf("output")
        var text by mutableStateOf("")
        var outputs by mutableStateOf(false)
        var to by mutableStateOf<String?>(null)
        var mod by mutableStateOf("")
        val items = mutableStateListOf<String>()
        var adding by mutableStateOf(true)
        var clear by mutableStateOf(false)

        fun reset() { for (i in 0 until 9) slots[i] = null; result = null; count = 1; filterBy = "output"; text = ""; outputs = false; to = null; mod = ""; items.clear(); adding = true; clear = false }

        /** Puts [item] where [slot] says, for this [kind] of rule. */
        fun set(kind: String, slot: Int, item: String?) {
            when (kind) {
                "shaped", "shapeless" -> if (slot == 9) result = item else slots[slot] = item
                "replace" -> if (slot == 0) result = item else to = item
                "remove" -> if (filterBy == "output" || filterBy == "input") result = item
                "tag" -> if (item == null) Unit else if (slot == 0 && item.startsWith("#")) text = item.removePrefix("#") else if (item !in items) items += item
                "hide" -> result = item
            }
        }

        /** The rule, or null while something it needs is missing. */
        fun build(kind: String): Any? = when (kind) {
            "shaped" -> result?.takeIf { slots.any { it != null } }?.let { res ->
                // one letter per distinct item; rows and columns that are empty all the way are dropped
                val letters = slots.filterNotNull().distinct().mapIndexed { i, id -> id to ('A' + i) }.toMap()
                val grid = (0 until 3).map { r -> (0 until 3).map { c -> slots[r * 3 + c]?.let { letters.getValue(it) } ?: ' ' } }
                val rows = grid.indices.filter { r -> grid[r].any { it != ' ' } }
                val cols = (0 until 3).filter { c -> grid.any { it[c] != ' ' } }
                RecipeRule.Shaped(res, count, (rows.first()..rows.last()).map { r -> (cols.first()..cols.last()).map { c -> grid[r][c] }.joinToString("") },
                    letters.entries.associate { (id, ch) -> ch.toString() to id })
            }
            "shapeless" -> result?.takeIf { slots.any { it != null } }?.let { RecipeRule.Shapeless(it, count, slots.filterNotNull()) }
            "replace" -> if (result != null && to != null) RecipeRule.Replace(outputs, RecipeFilter(mod = mod.trim().ifBlank { null }), result!!, to!!) else null
            "remove" -> when (filterBy) {
                "output" -> result?.let { RecipeRule.Remove(RecipeFilter(output = it)) }
                "input" -> result?.let { RecipeRule.Remove(RecipeFilter(input = it)) }
                "mod" -> text.trim().takeIf { it.isNotEmpty() }?.let { RecipeRule.Remove(RecipeFilter(mod = it)) }
                else -> text.trim().takeIf { it.isNotEmpty() }?.let { RecipeRule.Remove(RecipeFilter(id = it)) }
            }
            "tag" -> text.trim().removePrefix("#").takeIf { it.isNotEmpty() }?.let { t ->
                TagEdit(t, add = if (adding) items.toList() else emptyList(), remove = if (adding) emptyList() else items.toList(), removeAll = clear)
            }
            "hide" -> result
            else -> null
        }

        companion object {
            fun of(r: RecipeRule?) = Draft().apply {
                when (r) {
                    is RecipeRule.Shaped -> {
                        result = r.result; count = r.count
                        r.pattern.take(3).forEachIndexed { row, line -> line.take(3).forEachIndexed { col, ch -> slots[row * 3 + col] = r.key[ch.toString()] } }
                    }
                    is RecipeRule.Shapeless -> { result = r.result; count = r.count; r.ingredients.take(9).forEachIndexed { i, id -> slots[i] = id } }
                    is RecipeRule.Replace -> { result = r.from; to = r.to; outputs = r.outputs; mod = r.filter.mod.orEmpty() }
                    is RecipeRule.Remove -> {
                        val f = r.filter
                        when { f.output != null -> { filterBy = "output"; result = f.output }; f.input != null -> { filterBy = "input"; result = f.input }
                            f.mod != null -> { filterBy = "mod"; text = f.mod!! }; else -> { filterBy = "id"; text = f.id.orEmpty() } }
                    }
                    null -> Unit
                }
            }
            fun of(t: TagEdit?) = Draft().apply {
                if (t != null) { text = t.tag; adding = t.remove.isEmpty(); items.addAll(if (t.remove.isEmpty()) t.add else t.remove); clear = t.removeAll }
            }
        }
    }

    // -- canvas --

    @Composable
    private fun CanvasEditor(kind: String, d: Draft, index: ItemIndex, focus: Int?, onFocus: (Int) -> Unit, onClear: (Int) -> Unit, onChange: () -> Unit) {
        val extra = AppTheme.extra
        @Composable fun slot(i: Int, id: String?, size: Dp = 64.dp, count: Int? = null) =
            CanvasSlot(id, index, focus == i, size, count, onClick = { onFocus(i) }, onClear = { onClear(i) })
        Column(Modifier.panel(extra.card, corner = 4.dp).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (kind) {
                "shaped", "shapeless" -> {
                    Text(if (kind == "shaped") tr("CRAFTING · SHAPED", "WERKBANK · GEFORMT") else tr("CRAFTING · SHAPELESS", "WERKBANK · FORMLOS"), style = PixelSection, color = extra.muted)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (r in 0 until 3) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (c in 0 until 3) slot(r * 3 + c, d.slots[r * 3 + c]) }
                        }
                        AppIcon(Icons.ArrowRight, extra.muted, 30.dp)
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            slot(9, d.result, 88.dp, d.count)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconAction(Icons.Minus, tr("Fewer", "Weniger"), enabled = d.count > 1) { d.count--; onChange() }
                                Text("× ${d.count}", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(44.dp), textAlign = TextAlign.Center)
                                IconAction(Icons.Plus, tr("More", "Mehr"), enabled = d.count < 64) { d.count++; onChange() }
                            }
                        }
                    }
                }
                "replace" -> {
                    Text(if (d.outputs) tr("REPLACE IN RESULTS", "IN ERGEBNISSEN ERSETZEN") else tr("REPLACE IN INGREDIENTS", "IN ZUTATEN ERSETZEN"), style = PixelSection, color = extra.muted)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        slot(0, d.result, 88.dp); AppIcon(Icons.ArrowRight, extra.muted, 30.dp); slot(1, d.to, 88.dp)
                    }
                    Text(tr("In every recipe", "In jedem Rezept") + (d.mod.takeIf { it.isNotBlank() }?.let { tr(" of $it", " von $it") } ?: ""), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                "remove" -> {
                    Text(tr("REMOVE RECIPES", "REZEPTE ENTFERNEN"), style = PixelSection, color = extra.muted)
                    if (d.filterBy == "output" || d.filterBy == "input") {
                        slot(0, d.result, 88.dp)
                        Text(if (d.filterBy == "output") tr("Every recipe that makes this", "Jedes Rezept, das dies herstellt") else tr("Every recipe that uses this", "Jedes Rezept, das dies verwendet"),
                            style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    } else Text(if (d.filterBy == "mod") tr("Every recipe of the mod \"${d.text}\"", "Jedes Rezept des Mods „${d.text}“") else tr("The recipe ${d.text}", "Das Rezept ${d.text}"),
                        color = extra.muted)
                }
                "tag" -> {
                    Text("#" + d.text.ifBlank { "…" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                    Text(if (d.adding) tr("ITEMS ADDED", "HINZUGEFÜGTE ITEMS") else tr("ITEMS TAKEN OUT", "ENTFERNTE ITEMS"), style = PixelSection, color = extra.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        d.items.forEach { id -> CanvasSlot(id, index, false, 64.dp, null, onClick = {}, onClear = { d.items.remove(id); onChange() }) }
                        slot(1, null)
                    }
                    if (d.clear) Text(tr("The tag is emptied first.", "Der Tag wird vorher geleert."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                "hide" -> {
                    Text(tr("HIDDEN IN THE RECIPE VIEWER", "IM REZEPT-VIEWER VERSTECKT"), style = PixelSection, color = extra.muted)
                    slot(0, d.result, 88.dp)
                }
            }
            Text(tr("Click a slot, then an item below. Right-click empties a slot.", "Klicke ein Feld, dann ein Item unten. Rechtsklick leert ein Feld."),
                style = MaterialTheme.typography.labelSmall, color = extra.subtle)
        }
    }

    /** A slot on the canvas: click selects it (the palette fills it), right-click empties it. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun CanvasSlot(id: String?, index: ItemIndex, focused: Boolean, size: Dp, count: Int?, onClick: () -> Unit, onClear: () -> Unit) {
        val extra = AppTheme.extra
        val unknown = id != null && index != ItemIndex.EMPTY && !index.contains(id)
        WithTooltip(id?.let { it + if (unknown) tr("\nNot in this pack", "\nNicht in diesem Pack") else "" } ?: tr("Empty: click, then pick an item below", "Leer: klicken, dann unten ein Item wählen")) {
            Box(Modifier.size(size).slot(focused = focused, border = when { focused -> MaterialTheme.colorScheme.primary; unknown -> extra.warning; else -> null })
                .clickable(onClick = onClick)
                .onPointerEvent(PointerEventType.Press) { e -> if (e.buttons.isSecondaryPressed) onClear() }
                .padding(4.dp), contentAlignment = Alignment.Center) {
                if (id != null) Text(itemLabel(id), fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = if (id.startsWith("#")) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                if (count != null && count > 1) Text("$count", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomEnd))
            }
        }
    }

    // -- properties --

    @Composable
    private fun Properties(kind: String, d: Draft, index: ItemIndex, isNew: Boolean, onChange: () -> Unit, onAdd: () -> Unit, onDelete: () -> Unit) {
        val extra = AppTheme.extra
        when (kind) {
            "shaped", "shapeless" -> {
                PropertyRow(tr("Type", "Art")) { Text(if (kind == "shaped") tr("Shaped", "Geformt") else tr("Shapeless", "Formlos"), style = MaterialTheme.typography.bodySmall) }
                PropertyRow(tr("Result", "Ergebnis")) { Text(d.result ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                PropertyRow(tr("Count", "Anzahl")) { TextInput("${d.count}", { v -> v.toIntOrNull()?.coerceIn(1, 64)?.let { d.count = it; onChange() } }, Modifier.width(70.dp)) }
                PropertyRow(tr("Ingredients", "Zutaten")) { Text("${d.slots.count { it != null }}", style = MaterialTheme.typography.bodySmall) }
            }
            "replace" -> {
                PropertyRow(tr("Replace in", "Ersetzen in")) { Segmented(listOf(false, true), d.outputs, { if (it) tr("Results", "Ergebnissen") else tr("Ingredients", "Zutaten") }, { d.outputs = it; onChange() }) }
                PropertyRow(tr("Only mod", "Nur Mod")) { TextInput(d.mod, { d.mod = it; onChange() }, Modifier.weight(1f), placeholder = tr("all mods", "alle Mods")) }
            }
            "remove" -> {
                PropertyRow(tr("Match by", "Nach")) {
                    Select(d.filterBy, listOf("output", "input", "mod", "id"), { when (it) { "output" -> tr("Result", "Ergebnis"); "input" -> tr("Ingredient", "Zutat"); "mod" -> tr("Mod", "Mod"); else -> tr("Recipe id", "Rezept-ID") } },
                        { d.filterBy = it; onChange() }, Modifier.weight(1f))
                }
                if (d.filterBy == "mod" || d.filterBy == "id") PropertyRow(if (d.filterBy == "mod") tr("Mod", "Mod") else tr("Recipe id", "Rezept-ID")) {
                    TextInput(d.text, { d.text = it; onChange() }, Modifier.weight(1f), placeholder = if (d.filterBy == "mod") "create" else "minecraft:stick")
                }
            }
            "tag" -> {
                PropertyRow(tr("Tag", "Tag")) { TextInput(d.text, { d.text = it.removePrefix("#"); onChange() }, Modifier.weight(1f), placeholder = "c:ingots/copper") }
                PropertyRow(tr("Items", "Items")) { Segmented(listOf(true, false), d.adding, { if (it) tr("Add", "Hinzufügen") else tr("Take out", "Entfernen") }, { d.adding = it; onChange() }) }
                PropertyRow(tr("Empty first", "Erst leeren")) { Checkbox(d.clear, { d.clear = it; onChange() }, Modifier.size(28.dp)) }
            }
            "hide" -> PropertyRow(tr("Item", "Item")) { Text(d.result ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 2) }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isNew) BlockButton(enabled = d.build(kind) != null, onClick = onAdd) { IconLabel(Icons.Plus, tr("Add", "Hinzufügen")) }
            else BlockButton(variant = BlockVariant.Secondary, onClick = onDelete) { IconLabel(Icons.Trash2, tr("Delete", "Löschen")) }
        }
        if (!isNew) Text(tr("Changes save right away.", "Änderungen werden sofort gespeichert."), style = MaterialTheme.typography.labelSmall, color = extra.subtle, modifier = Modifier.padding(horizontal = 10.dp))
    }

    // -- item palette --

    /** The pack's items along the bottom: search, then click one to put it into the selected slot. */
    @Composable
    private fun ItemPalette(index: ItemIndex, enabled: Boolean, onPick: (String) -> Unit) {
        val extra = AppTheme.extra
        var query by remember { mutableStateOf("") }
        val hits = remember(query, index) {
            if (query.isBlank()) index.items.asSequence().sortedWith(compareBy({ !it.startsWith("minecraft:") }, { it })).take(48).toList() else index.search(query, 48)
        }
        PanelSection(tr("Items", "Items"), count = index.items.size.takeIf { it > 0 }, actions = {
            SearchField(query, { query = it }, tr("Search items or #tags", "Items oder #Tags suchen"), Modifier.width(260.dp).height(26.dp), leadingIcon = Icons.Search)
        }) {
            Box(Modifier.fillMaxWidth().height(132.dp).padding(8.dp)) {
                when {
                    index == ItemIndex.EMPTY -> Text(tr("Reading the pack's items …", "Lese die Items des Packs …"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    hits.isEmpty() -> Text(tr("No items found. You can type a full id like mod:item.", "Keine Items gefunden. Du kannst eine volle ID wie mod:item eingeben."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    else -> FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        hits.forEach { id ->
                            WithTooltip(id) {
                                Box(Modifier.size(width = 92.dp, height = 36.dp).slot().clickable(enabled = enabled) { onPick(id) }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                                    Text(itemLabel(id), fontSize = 10.sp, lineHeight = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                        color = if (!enabled) extra.subtle else if (id.startsWith("#")) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        // a full id that isn't known still works
                        query.trim().takeIf { ':' in it && it !in hits }?.let { typed ->
                            Box(Modifier.height(36.dp).slot(border = extra.warning).clickable(enabled = enabled) { onPick(typed) }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                Text(typed, fontSize = 10.sp, color = extra.warning)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun EmptyRow(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))

    private fun iconOf(r: RecipeRule) = when (r) {
        is RecipeRule.Shaped -> Icons.LayoutGrid; is RecipeRule.Shapeless -> Icons.Shuffle
        is RecipeRule.Replace -> Icons.ArrowRightLeft; is RecipeRule.Remove -> Icons.Minus
    }

    private fun describe(r: RecipeRule): String = when (r) {
        is RecipeRule.Remove -> tr("Remove", "Entfernen") + " · " + filterText(r.filter)
        is RecipeRule.Shaped -> "${r.count}× ${itemLabel(r.result)}"
        is RecipeRule.Shapeless -> "${r.count}× ${itemLabel(r.result)}"
        is RecipeRule.Replace -> "${itemLabel(r.from)} → ${itemLabel(r.to)}"
    }

    private fun filterText(f: RecipeFilter) = listOfNotNull(
        f.output?.let(::itemLabel), f.input?.let { tr("uses ${itemLabel(it)}", "mit ${itemLabel(it)}") },
        f.mod?.let { tr("mod $it", "Mod $it") }, f.id,
    ).joinToString(", ").ifEmpty { tr("all", "alle") }

    private fun unknownIn(r: RecipeRule, index: ItemIndex): List<String> {
        if (index == ItemIndex.EMPTY) return emptyList()
        val ids = when (r) {
            is RecipeRule.Remove -> listOfNotNull(r.filter.output, r.filter.input)
            is RecipeRule.Shaped -> r.key.values + r.result
            is RecipeRule.Shapeless -> r.ingredients + r.result
            is RecipeRule.Replace -> listOf(r.from, r.to)
        }
        return ids.filter { !index.contains(it) }
    }
}
