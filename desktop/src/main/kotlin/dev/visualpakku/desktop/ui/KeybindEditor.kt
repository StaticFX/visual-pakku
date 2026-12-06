package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.keybinds.KeybindSync
import dev.visualpakku.core.studio.options.Keybinds
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.event.KeyEvent as AwtKey

/** Keys set for one pack only: blue, apart from the green of keys in use and the yellow of double ones. */
internal val PackOnlyColor = Color(0xFF4F8FE0)

/** Keybinds to compare with (Global, the pack defaults, another pack's): what differs is marked. */
class KeyCompare(val name: String, val binds: Map<String, String>)

/** Where an action's key comes from. */
enum class KeySource { GAME, MINE, PACK }

/** An action and its key. [value] null: not set by Visual Pakku, the game's own key applies. */
data class BoundAction(val action: String, val value: String?, val source: KeySource) {
    /** The key without modifier, or null when it's not on a key. */
    val key: String? get() = value?.let { KeybindSync.split(it).first }?.takeIf { it != Keybinds.UNBOUND && it.isNotBlank() }
}

/** What putting keybinds into an instance did, in one or two lines; null when there's nothing to say. */
fun keybindSummary(r: KeybindSync.Report): String? = r.skipped ?: buildList {
    val n = r.changed.size
    if (n > 0) add(trn(n, "1 keybind written to the game config.", "$n keybinds written to the game config.", "1 Keybind in die Spiel-Config geschrieben.", "$n Keybinds in die Spiel-Config geschrieben."))
    if (r.conflicts.isNotEmpty()) add(trn(r.conflicts.size, "1 key is now bound twice.", "${r.conflicts.size} keys are now bound twice.",
        "1 Taste ist jetzt doppelt belegt.", "${r.conflicts.size} Tasten sind jetzt doppelt belegt."))
}.takeIf { it.isNotEmpty() }?.joinToString(" ")

/** "Shift + G", "Middle Click", "—". */
fun keyValueLabel(value: String): String {
    val (key, mod) = KeybindSync.split(value)
    val k = KeyboardLayouts.keyLabel(key)
    return mod?.let { it.lowercase().replaceFirstChar(Char::uppercase) + " + " + k } ?: k
}

// -- names --

private val vanilla: Map<String, () -> String> = mapOf(
    "key.forward" to { tr("Walk forward", "Vorwärts") }, "key.back" to { tr("Walk back", "Rückwärts") },
    "key.left" to { tr("Strafe left", "Links") }, "key.right" to { tr("Strafe right", "Rechts") },
    "key.jump" to { tr("Jump", "Springen") }, "key.sneak" to { tr("Sneak", "Schleichen") }, "key.sprint" to { tr("Sprint", "Sprinten") },
    "key.inventory" to { tr("Inventory", "Inventar") }, "key.swapOffhand" to { tr("Swap hands", "Hände tauschen") },
    "key.drop" to { tr("Drop item", "Fallen lassen") }, "key.use" to { tr("Use item", "Benutzen") }, "key.attack" to { tr("Attack", "Angreifen") },
    "key.pickItem" to { tr("Pick block", "Block auswählen") }, "key.chat" to { tr("Chat", "Chat") }, "key.playerlist" to { tr("Player list", "Spielerliste") },
    "key.command" to { tr("Command", "Befehl") }, "key.socialInteractions" to { tr("Social", "Soziales") },
    "key.screenshot" to { tr("Screenshot", "Screenshot") }, "key.togglePerspective" to { tr("Perspective", "Perspektive") },
    "key.smoothCamera" to { tr("Cinematic camera", "Filmische Kamera") }, "key.fullscreen" to { tr("Fullscreen", "Vollbild") },
    "key.spectatorOutlines" to { tr("Highlight players", "Spieler hervorheben") }, "key.advancements" to { tr("Advancements", "Fortschritte") },
    "key.saveToolbarActivator" to { tr("Save hotbar", "Leiste speichern") }, "key.loadToolbarActivator" to { tr("Load hotbar", "Leiste laden") },
)

private fun isVanilla(action: String) = action in vanilla || Regex("key\\.hotbar\\.\\d").matches(action)

/** The action as people know it: "Jump", "Hotbar 3", "Map" (for a mod's key, without the mod's name). */
fun actionName(action: String): String {
    vanilla[action]?.let { return it() }
    Regex("key\\.hotbar\\.(\\d)").matchEntire(action)?.let { return tr("Hotbar ", "Leiste ") + it.groupValues[1] }
    return Keybinds.actionLabel(action).substringAfter(": ")
}

/** "Minecraft" or the mod's name as its key names it ("Journeymap"). */
fun actionGroup(action: String): String =
    if (isVanilla(action)) "Minecraft" else Keybinds.actionLabel(action).let { if (it.contains(": ")) it.substringBefore(": ") else tr("Other", "Andere") }

private fun fullName(action: String) = fullActionName(action)

/** "Jump", or "Journeymap: Map" for a mod's action. */
fun fullActionName(action: String) = if (isVanilla(action)) actionName(action) else actionGroup(action) + ": " + actionName(action)

// -- the keyboard --

private data class Cap(val key: String, val label: String, val x: Float, val y: Float, val w: Float = 1f, val h: Float = 1f)

private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/**
 * A full-size keyboard without the number pad (keypad keys bound show up as chips below it), labelled
 * for [layout]: ISO layouts get the key left of Z and the tall Enter.
 */
private fun capsFor(layout: KbLayout): List<Cap> = buildList {
    fun row(y: Float, x0: Float, vararg keys: Triple<String?, String, Float>) {
        var x = x0
        for ((k, label, w) in keys) { if (k != null) add(Cap("key.keyboard.$k", layout.label(k) ?: label, x, y, w)); x += w }
    }
    fun k(name: String, label: String = name.uppercase(), w: Float = 1f) = Triple<String?, String, Float>(name, label, w)
    fun gap(w: Float) = Triple<String?, String, Float>(null, "", w)
    val win = if (isMac) "Cmd" else "Win"
    val alt = if (isMac) "Opt" else "Alt"
    row(0f, 0f, k("escape", "Esc"), gap(1f), *(1..4).map { k("f$it", "F$it") }.toTypedArray(), gap(0.5f),
        *(5..8).map { k("f$it", "F$it") }.toTypedArray(), gap(0.5f), *(9..12).map { k("f$it", "F$it") }.toTypedArray())
    val y1 = 1.25f
    row(y1, 0f, k("grave.accent", "`"), *(1..9).map { k("$it", "$it") }.toTypedArray(), k("0", "0"), k("minus", "-"), k("equal", "="), k("backspace", "⌫", 2f))
    if (layout.iso) {
        row(y1 + 1, 0f, k("tab", "Tab", 1.5f), *"qwertyuiop".map { k("$it") }.toTypedArray(), k("left.bracket", "["), k("right.bracket", "]"))
        add(Cap("key.keyboard.enter", "Enter", 13.75f, y1 + 1, 1.25f, 2f))
        row(y1 + 2, 0f, k("caps.lock", "Caps", 1.75f), *"asdfghjkl".map { k("$it") }.toTypedArray(), k("semicolon", ";"), k("apostrophe", "'"), k("backslash", "\\"))
        row(y1 + 3, 0f, k("left.shift", "Shift", 1.25f), k("world.2", "<"), *"zxcvbnm".map { k("$it") }.toTypedArray(), k("comma", ","), k("period", "."), k("slash", "/"), k("right.shift", "Shift", 2.75f))
    } else {
        row(y1 + 1, 0f, k("tab", "Tab", 1.5f), *"qwertyuiop".map { k("$it") }.toTypedArray(), k("left.bracket", "["), k("right.bracket", "]"), k("backslash", "\\", 1.5f))
        row(y1 + 2, 0f, k("caps.lock", "Caps", 1.75f), *"asdfghjkl".map { k("$it") }.toTypedArray(), k("semicolon", ";"), k("apostrophe", "'"), k("enter", "Enter", 2.25f))
        row(y1 + 3, 0f, k("left.shift", "Shift", 2.25f), *"zxcvbnm".map { k("$it") }.toTypedArray(), k("comma", ","), k("period", "."), k("slash", "/"), k("right.shift", "Shift", 2.75f))
    }
    row(y1 + 4, 0f, k("left.control", "Ctrl", 1.25f), k("left.win", win, 1.25f), k("left.alt", alt, 1.25f), k("space", tr("Space", "Leertaste"), 6.25f),
        k("right.alt", alt, 1.25f), k("right.win", win, 1.25f), k("menu", "Menu", 1.25f), k("right.control", "Ctrl", 1.25f))
    val nx = 15.4f
    row(0f, nx, k("print.screen", "Prt"), k("scroll.lock", "Scr"), k("pause", "Pse"))
    row(y1, nx, k("insert", "Ins"), k("home", "Home"), k("page.up", "PgUp"))
    row(y1 + 1, nx, k("delete", "Del"), k("end", "End"), k("page.down", "PgDn"))
    row(y1 + 3, nx, gap(1f), k("up", "↑"))
    row(y1 + 4, nx, k("left", "←"), k("down", "↓"), k("right", "→"))
}
private const val BOARD_W = 18.4f
private const val BOARD_H = 6.25f
private val mouse = listOf("key.mouse.left" to { tr("Left click", "Linksklick") }, "key.mouse.right" to { tr("Right click", "Rechtsklick") },
    "key.mouse.middle" to { tr("Middle click", "Mittelklick") }, "key.mouse.4" to { tr("Mouse 4 (back)", "Maus 4 (zurück)") },
    "key.mouse.5" to { tr("Mouse 5 (forward)", "Maus 5 (vor)") })
private fun onBoard(caps: List<Cap>): Set<String> = caps.map { it.key }.toSet() + mouse.map { it.first }

@Composable
private fun KeyCap(label: String, bound: List<BoundAction>, selected: Boolean, highlighted: Boolean, picking: Boolean,
                   width: Dp, height: Dp, differs: Boolean = false, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    val conflict = bound.size > 1
    val fill = when {
        conflict -> extra.warning.copy(alpha = 0.28f)
        bound.isNotEmpty() -> green.copy(alpha = 0.24f)
        else -> extra.slot
    }
    val border = when {
        selected || highlighted -> green
        picking -> green.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    }
    val cap: @Composable () -> Unit = {
        Column(
            Modifier.size(width, height).clip(MaterialTheme.shapes.small).background(fill)
                .border(if (selected || highlighted) 2.dp else 1.dp, border, MaterialTheme.shapes.small)
                .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), fontSize = 9.sp, lineHeight = 10.sp, color = extra.muted, maxLines = 1)
                // differs from what it's compared with
                if (differs) Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(PackOnlyColor))
            }
            Spacer(Modifier.weight(1f))
            bound.firstOrNull()?.let { b ->
                val base = actionName(b.action)
                val name = base + if (bound.size > 1) " +${bound.size - 1}" else ""
                // two lines only between words: a single word is cut with "…", never split
                val words = base.contains(' ')
                Text(name, fontSize = 9.sp, lineHeight = 10.sp, color = if (conflict) extra.warning else MaterialTheme.colorScheme.onSurface,
                    maxLines = if (words) 2 else 1, softWrap = words, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (bound.isEmpty()) cap() else WithTooltip(bound.joinToString("\n") { fullName(it.action) }) { cap() }
}

/**
 * Keybinds on a drawn keyboard. Click a key to see and change what it does; pick an action in the list,
 * then press its key (or click it on the keyboard, or a mouse button) to give it that key.
 *
 * Keys are named the way Java reports them, which follows the keyboard layout: on QWERTZ or AZERTY a few
 * letters can end up as the neighbouring key in the game. Clicking the key on the drawing avoids that.
 */
@Composable
fun KeyboardEditor(
    actions: List<BoundAction>,
    onSet: (action: String, value: String) -> Unit,
    /** What resetting [BoundAction] means (tooltip), or null when it can't be reset. */
    resetLabel: (BoundAction) -> String?,
    onReset: (BoundAction) -> Unit,
    /** Shown at the end of the colour legend's line (the pack's status). */
    legendEnd: @Composable () -> Unit = {},
    /** Writes a key set in the pack back to the global keys; null: not offered. */
    onWriteBack: ((BoundAction) -> Unit)? = null,
    /** Marks what differs from these keybinds, with a way to take theirs. */
    compare: KeyCompare? = null,
) {
    val extra = AppTheme.extra
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    val byKey = remember(actions) { actions.filter { it.key != null }.groupBy { it.key!! } }
    val byAction = remember(actions) { actions.associateBy { it.action } }
    val layout = KeyboardLayouts.active
    val caps = remember(layout) { capsFor(layout) }
    // action -> the compared keybind, where it's set differently there
    val differs = remember(actions, compare) {
        compare?.let { c -> actions.mapNotNull { a -> c.binds[a.action]?.takeIf { it != a.value }?.let { a.action to it } }.toMap() }.orEmpty()
    }
    val differKeys = remember(differs, byAction) { differs.keys.mapNotNull { byAction[it]?.key }.toSet() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(picking) { if (picking != null) runCatching { focus.requestFocus() } }
    fun assign(key: String) { picking?.let { a -> onSet(a, key); selectedKey = KeybindSync.split(key).first; picking = null } ?: run { selectedKey = key } }

    Column(
        Modifier.fillMaxWidth().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            val a = picking ?: return@onPreviewKeyEvent false
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
            if (e.key == Key.Escape) { picking = null; return@onPreviewKeyEvent true }
            val awt = e.nativeKeyEvent as? AwtKey ?: return@onPreviewKeyEvent true
            // the typed character through the layout (QWERTZ's Y is the game's Z), else the key code
            val typed = awt.keyChar.takeIf { it != AwtKey.CHAR_UNDEFINED && !awt.isControlDown && !awt.isAltDown && !awt.isMetaDown }
                ?.let { KeyboardLayouts.active.keyFor(it) }
            (typed ?: McKeys.fromAwt(awt))?.let { k ->
                val mod = if (awt.keyCode in McKeys.modifierCodes) null else when {
                    awt.isControlDown -> "CONTROL"; awt.isShiftDown -> "SHIFT"; awt.isAltDown -> "ALT"; else -> null
                }
                onSet(a, if (mod != null) "$k:$mod" else k); selectedKey = k; picking = null
            }
            true
        },
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // the colours, and while an action waits for its key, just that
        if (picking == null) Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(compare?.name)
            Spacer(Modifier.weight(1f))
            LayoutPicker()
            Spacer(Modifier.width(16.dp))
            legendEnd()
        }
        else Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Keyboard, MaterialTheme.colorScheme.primary, 16.dp)
            Text(tr("Press a key for ", "Taste drücken für ") + fullName(picking!!), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            TextLink(tr("No key", "Keine Taste"), { onSet(picking!!, Keybinds.UNBOUND); picking = null })
            TextLink(tr("Cancel", "Abbrechen"), { picking = null })
        }

        // keyboard and mouse
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val mouseW = 120.dp
            val unit = ((maxWidth - mouseW - 16.dp) / BOARD_W).coerceIn(28.dp, 52.dp)
            val gap = 3.dp
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(unit * BOARD_W, unit * BOARD_H)) {
                    caps.forEach { c ->
                        Box(Modifier.offset(unit * c.x, unit * c.y)) {
                            KeyCap(c.label, byKey[c.key].orEmpty(), selectedKey == c.key, picking != null && byAction[picking!!]?.key == c.key,
                                picking != null, unit * c.w - gap, unit * c.h - gap, c.key in differKeys) { assign(c.key) }
                        }
                    }
                }
                Column(Modifier.width(mouseW), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Text(tr("Mouse", "Maus"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
                    mouse.forEach { (k, label) ->
                        KeyCap(label(), byKey[k].orEmpty(), selectedKey == k, picking != null && byAction[picking!!]?.key == k, picking != null,
                            mouseW, unit - gap, k in differKeys) { assign(k) }
                    }
                }
            }
        }
        // bound keys the drawing doesn't have (the number pad, F13+, …)
        val others = byKey.keys.filter { it !in onBoard(caps) }.sorted()
        if (others.isNotEmpty()) @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Off-board:", "Außerhalb:"), style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(top = 6.dp))
            others.forEach { k -> KeyCap(KeyboardLayouts.keyLabel(k), byKey.getValue(k), selectedKey == k, false, false, 120.dp, 36.dp, k in differKeys) { assign(k) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ActionList(actions, picking, Modifier.weight(1.3f), differs, compare?.name) { a -> picking = if (picking == a) null else a; byAction[a]?.key?.let { selectedKey = it } }
            KeyPanel(selectedKey, byKey[selectedKey].orEmpty(), actions, Modifier.weight(1f), resetLabel, onReset, onWriteBack, differs, compare?.name, onSet, { selectedKey = it },
                onUnbind = { a -> onSet(a, Keybinds.UNBOUND) }, onAdd = { a -> selectedKey?.let { onSet(a, it) } })
        }
    }
}

/** Which keyboard the drawing shows: the system's (detected) or a chosen one. */
@Composable
private fun LayoutPicker() {
    val extra = AppTheme.extra
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand).clickable { open = true }.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(Icons.Keyboard, extra.muted, 14.dp)
            Text(KeyboardLayouts.active.title + if (KeyboardLayouts.chosen == null) tr(" (system)", " (System)") else "",
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            AppIcon(Icons.ChevronDown, extra.muted, 12.dp)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Like the system (${KeyboardLayouts.detected.title})", "Wie das System (${KeyboardLayouts.detected.title})")) },
                leadingIcon = { if (KeyboardLayouts.chosen == null) AppIcon(Icons.Check, size = 14.dp) else Spacer(Modifier.width(14.dp)) },
                onClick = { open = false; KeyboardLayouts.choose(null) })
            KbLayout.entries.forEach { l ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(l.title) },
                    leadingIcon = { if (KeyboardLayouts.chosen == l) AppIcon(Icons.Check, size = 14.dp) else Spacer(Modifier.width(14.dp)) },
                    onClick = { open = false; KeyboardLayouts.choose(l) })
            }
        }
    }
}

/** What the colours mean, in one line. */
@Composable
private fun Legend(compareName: String?) {
    val extra = AppTheme.extra
    @Composable fun swatch(color: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(12.dp).clip(MaterialTheme.shapes.extraSmall).background(color))
        Text(label, style = MaterialTheme.typography.bodySmall, color = extra.muted)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        swatch(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), tr("Bound", "Belegt"))
        swatch(extra.warning.copy(alpha = 0.6f), tr("Conflict", "Konflikt"))
        if (compareName != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(PackOnlyColor))
            Text("≠ $compareName", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
    }
}

@Composable
private fun SourceBadge(source: KeySource) {
    val extra = AppTheme.extra
    val (text, color) = when (source) {
        KeySource.MINE -> tr("global", "global") to MaterialTheme.colorScheme.primary
        KeySource.PACK -> tr("this pack", "dieses Pack") to PackOnlyColor
        KeySource.GAME -> tr("game", "Spiel") to extra.subtle
    }
    Text(text, Modifier.clip(MaterialTheme.shapes.small).background(color.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 1.dp),
        fontSize = 10.sp, color = color)
}

/** Which actions the list shows. */
private enum class ActionFilter { ALL, CONFLICTS, DIFFERS }

@Composable
private fun ActionList(actions: List<BoundAction>, picking: String?, modifier: Modifier, differs: Map<String, String>, compareName: String?,
                       onPick: (String) -> Unit) {
    val extra = AppTheme.extra
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ActionFilter.ALL) }
    val conflicted = remember(actions) { actions.filter { it.key != null }.groupBy { it.key }.values.filter { it.size > 1 }.flatten().map { it.action }.toSet() }
    if (filter == ActionFilter.DIFFERS && compareName == null) filter = ActionFilter.ALL
    val groups = remember(actions, query, filter, differs, conflicted) {
        actions.filter { a -> when (filter) { ActionFilter.ALL -> true; ActionFilter.CONFLICTS -> a.action in conflicted; ActionFilter.DIFFERS -> a.action in differs } }
            .filter { a -> query.isBlank() || fullName(a.action).contains(query, true) || a.action.contains(query, true) ||
                a.value?.let(::keyValueLabel)?.contains(query, true) == true }
            .groupBy { actionGroup(it.action) }.toSortedMap(compareBy({ it != "Minecraft" }, { it.lowercase() }))
    }
    // groups open: Minecraft by default, all while searching or filtering
    var open by remember { mutableStateOf(setOf("Minecraft")) }
    val forceOpen = query.isNotBlank() || filter != ActionFilter.ALL
    Column(modifier.panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(query, { query = it }, tr("Search actions, mods or keys", "Aktionen, Mods oder Tasten suchen"), Modifier.weight(1f), leadingIcon = Icons.Search)
        }
        val options = buildList {
            add(ActionFilter.ALL); add(ActionFilter.CONFLICTS); if (compareName != null) add(ActionFilter.DIFFERS)
        }
        Segmented(options, filter, { f -> when (f) {
            ActionFilter.ALL -> tr("All", "Alle") + " ${actions.size}"
            ActionFilter.CONFLICTS -> tr("Conflicts", "Konflikte") + " ${actions.filter { it.action in conflicted }.mapNotNull { it.key }.toSet().size}"
            ActionFilter.DIFFERS -> "≠ $compareName ${differs.size}"
        } }, { filter = it })
        if (actions.isEmpty()) Text(tr("options.txt has no keybinds yet. Start the game once.", "options.txt hat noch keine Keybinds. Starte das Spiel einmal."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (actions.isNotEmpty() && groups.isEmpty()) Text(tr("Nothing here.", "Nichts hier."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        groups.forEach { (group, list) ->
            val isOpen = forceOpen || group in open
            val groupConflicts = list.count { it.action in conflicted }
            val groupDiffers = list.count { it.action in differs }
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand)
                .clickable(enabled = !forceOpen) { open = if (group in open) open - group else open + group }.padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(if (isOpen) Icons.ChevronDown else Icons.ChevronRight, extra.subtle, 14.dp)
                Text(group, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text("${list.size}", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                Spacer(Modifier.weight(1f))
                if (groupConflicts > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppIcon(Icons.TriangleAlert, extra.warning, 12.dp); Text("$groupConflicts", style = MaterialTheme.typography.bodySmall, color = extra.warning)
                }
                if (groupDiffers > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(PackOnlyColor))
                    Text("$groupDiffers", style = MaterialTheme.typography.bodySmall, color = PackOnlyColor)
                }
            }
            if (isOpen) list.sortedBy { actionName(it.action).lowercase() }.forEach { a ->
                val active = a.action == picking
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                    .pointerHoverIcon(PointerIcon.Hand).clickable { onPick(a.action) }.padding(start = 26.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WithTooltip(a.action) { Text(actionName(a.action), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (a.action in conflicted) AppIcon(Icons.TriangleAlert, extra.warning, 12.dp)
                    Spacer(Modifier.weight(1f))
                    differs[a.action]?.let { theirs ->
                        Text("$compareName: " + keyValueLabel(theirs), style = MaterialTheme.typography.bodySmall, color = PackOnlyColor, maxLines = 1)
                    }
                    KeyChip(if (active) tr("press a key …", "Taste drücken …") else a.value?.let(::keyValueLabel) ?: "—", active)
                }
            }
        }
    }
}

/** A key as a small cap, as in the game's controls screen. */
@Composable
private fun KeyChip(text: String, active: Boolean) {
    val extra = AppTheme.extra
    Box(Modifier.widthIn(min = 64.dp).clip(MaterialTheme.shapes.extraSmall)
        .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else extra.slot)
        .border(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), MaterialTheme.shapes.extraSmall)
        .padding(horizontal = 8.dp, vertical = 3.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun KeyPanel(key: String?, bound: List<BoundAction>, all: List<BoundAction>, modifier: Modifier,
                     resetLabel: (BoundAction) -> String?, onReset: (BoundAction) -> Unit, onWriteBack: ((BoundAction) -> Unit)?,
                     differs: Map<String, String>, compareName: String?, onSet: (String, String) -> Unit, onSelectKey: (String) -> Unit,
                     onUnbind: (String) -> Unit, onAdd: (String) -> Unit) {
    val extra = AppTheme.extra
    Column(modifier.panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (key == null) {
            // nothing picked: what needs attention, the keys that do more than one thing
            val clashes = all.filter { it.key != null }.groupBy { it.key!! }.filterValues { it.size > 1 }.toSortedMap(compareBy { KeyboardLayouts.keyLabel(it) })
            Text(tr("Conflicts", "Konflikte") + "  ${clashes.size}", fontWeight = FontWeight.SemiBold)
            if (clashes.isEmpty()) Text(tr("None.", "Keine."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            clashes.forEach { (k, list) ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).pointerHoverIcon(PointerIcon.Hand).clickable { onSelectKey(k) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyChip(KeyboardLayouts.keyLabel(k), false)
                    Text(list.joinToString(" · ") { fullName(it.action) }, style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            return@Column
        }
        Text(tr("Key: ", "Taste: ") + KeyboardLayouts.keyLabel(key), fontWeight = FontWeight.SemiBold)
        if (bound.isEmpty()) Text(tr("Unbound", "Nicht belegt"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (bound.size > 1) WarningText(tr("Conflict: ${bound.size} actions", "Konflikt: ${bound.size} Aktionen"))
        bound.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(actionName(b.action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(actionGroup(b.action) + (b.value?.let { v -> KeybindSync.split(v).second?.let { "  ·  " + keyValueLabel(v) } } ?: ""),
                        style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                    differs[b.action]?.let { theirs ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("$compareName: " + keyValueLabel(theirs), style = MaterialTheme.typography.labelSmall, color = PackOnlyColor)
                            TextLink(tr("Apply", "Übernehmen"), { onSet(b.action, theirs) })
                        }
                    }
                }
                if (b.source == KeySource.PACK) onWriteBack?.let { w -> IconAction(Icons.ArrowLeft, tr("Export to My keybinds", "In Meine Keybinds exportieren")) { w(b) } }
                resetLabel(b)?.let { IconAction(Icons.RotateCcw, it) { onReset(b) } }
                IconAction(Icons.X, tr("Unbind", "Belegung entfernen")) { onUnbind(b.action) }
            }
        }
        val others = remember(all, key) { all.filter { it.key != key } }
        Select<BoundAction>(null, others, { fullName(it.action) + (it.value?.let { v -> "  (" + keyValueLabel(v) + ")" } ?: "") }, { onAdd(it.action) },
            Modifier.fillMaxWidth(), placeholder = tr("Bind another action …", "Weitere Aktion belegen …"))
    }
}

/** Java's key codes to the game's key names (GLFW's, as in options.txt). */
object McKeys {
    val modifierCodes = setOf(AwtKey.VK_SHIFT, AwtKey.VK_CONTROL, AwtKey.VK_ALT, AwtKey.VK_META, AwtKey.VK_ALT_GRAPH)

    private val named = mapOf(
        AwtKey.VK_SPACE to "space", AwtKey.VK_TAB to "tab", AwtKey.VK_BACK_SPACE to "backspace", AwtKey.VK_INSERT to "insert",
        AwtKey.VK_DELETE to "delete", AwtKey.VK_HOME to "home", AwtKey.VK_END to "end", AwtKey.VK_PAGE_UP to "page.up",
        AwtKey.VK_PAGE_DOWN to "page.down", AwtKey.VK_LEFT to "left", AwtKey.VK_RIGHT to "right", AwtKey.VK_UP to "up",
        AwtKey.VK_DOWN to "down", AwtKey.VK_CAPS_LOCK to "caps.lock", AwtKey.VK_NUM_LOCK to "num.lock", AwtKey.VK_SCROLL_LOCK to "scroll.lock",
        AwtKey.VK_PRINTSCREEN to "print.screen", AwtKey.VK_PAUSE to "pause", AwtKey.VK_MINUS to "minus", AwtKey.VK_EQUALS to "equal",
        AwtKey.VK_OPEN_BRACKET to "left.bracket", AwtKey.VK_CLOSE_BRACKET to "right.bracket", AwtKey.VK_BACK_SLASH to "backslash",
        AwtKey.VK_SEMICOLON to "semicolon", AwtKey.VK_QUOTE to "apostrophe", AwtKey.VK_COMMA to "comma", AwtKey.VK_PERIOD to "period",
        AwtKey.VK_SLASH to "slash", AwtKey.VK_BACK_QUOTE to "grave.accent", AwtKey.VK_ADD to "keypad.add", AwtKey.VK_SUBTRACT to "keypad.subtract",
        AwtKey.VK_MULTIPLY to "keypad.multiply", AwtKey.VK_DIVIDE to "keypad.divide", AwtKey.VK_DECIMAL to "keypad.decimal",
        AwtKey.VK_CONTEXT_MENU to "menu",
    )

    /** "key.keyboard.…" for [e], or null for a key the game has no name for. */
    fun fromAwt(e: AwtKey): String? = name(e.keyCode, e.keyLocation)?.let { "key.keyboard.$it" }

    internal fun name(code: Int, location: Int): String? {
        val side = if (location == AwtKey.KEY_LOCATION_RIGHT) "right" else "left"
        return when (code) {
            in AwtKey.VK_A..AwtKey.VK_Z -> ('a' + (code - AwtKey.VK_A)).toString()
            in AwtKey.VK_0..AwtKey.VK_9 -> ('0' + (code - AwtKey.VK_0)).toString()
            in AwtKey.VK_NUMPAD0..AwtKey.VK_NUMPAD9 -> "keypad." + (code - AwtKey.VK_NUMPAD0)
            in AwtKey.VK_F1..AwtKey.VK_F12 -> "f" + (code - AwtKey.VK_F1 + 1)
            in AwtKey.VK_F13..AwtKey.VK_F24 -> "f" + (code - AwtKey.VK_F13 + 13)
            AwtKey.VK_ENTER -> if (location == AwtKey.KEY_LOCATION_NUMPAD) "keypad.enter" else "enter"
            AwtKey.VK_SHIFT -> "$side.shift"
            AwtKey.VK_CONTROL -> "$side.control"
            AwtKey.VK_ALT -> "$side.alt"
            AwtKey.VK_ALT_GRAPH -> "right.alt"
            AwtKey.VK_META, AwtKey.VK_WINDOWS -> "$side.win"
            else -> named[code]
        }
    }
}
