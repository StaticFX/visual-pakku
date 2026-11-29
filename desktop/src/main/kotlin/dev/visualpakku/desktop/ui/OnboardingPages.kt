package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The tour pages for the bigger features: one launcher-independent pack, the update manager
 * (as a live graph of how conflicts are found), and a page of the smaller helpers.
 */

/** Where [t] is between [from] and [to], as 0..1. */
private fun span(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

private fun ease(p: Float) = 1f - (1f - p) * (1f - p)


// -- THE STAGE: shared layout of the tour slides --

/**
 * A slide's own clock: 0..1 over [durationMs], looping. [seek] jumps to a phase (clicking a phase
 * label). Without animation it stands at [still].
 */
@Stable
internal class TourClock(private val durationMs: Long, still: Float) {
    var t by mutableStateOf(still)
        private set
    private var origin = Long.MIN_VALUE
    private var pending: Float? = null
    private var running = false

    suspend fun run() {
        running = true
        while (true) withFrameMillis { now ->
            if (origin == Long.MIN_VALUE) origin = now
            pending?.let { origin = now - (it * durationMs).toLong(); pending = null }
            t = ((now - origin) % durationMs) / durationMs.toFloat()
        }
    }

    fun seek(to: Float) { if (running) pending = to else t = to }
}

@Composable
internal fun rememberTourClock(animate: Boolean, durationMs: Long, still: Float): TourClock {
    val clock = remember { TourClock(durationMs, still) }
    if (animate) LaunchedEffect(clock) { clock.run() }
    return clock
}

/** A phase of a slide: where it starts on the clock and what it's called. */
internal class Phase(val at: Float, val label: String)

/**
 * Every tour slide: a one-word title, one big stage with the animation, the phases below it (the
 * current one lit and filling up, each clickable), and at most one tip.
 */
@Composable
internal fun TourStage(title: String, phases: List<Phase>, clock: TourClock, tip: String? = null, stage: @Composable BoxScope.() -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StepTitle(title)
        Box(Modifier.fillMaxWidth().height(400.dp).clip(MaterialTheme.shapes.large).background(extra.card), content = stage)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val t = clock.t
            val current = phases.indexOfLast { t >= it.at }.coerceAtLeast(0)
            phases.forEachIndexed { i, ph ->
                val end = phases.getOrNull(i + 1)?.at ?: 1f
                val fill = when { i < current -> 1f; i > current -> 0f; else -> span(t, ph.at, end) }
                val active = i == current
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable { clock.seek(ph.at + 0.001f) }.padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(3.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                        Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                    }
                    Text("${i + 1}  ${ph.label}", style = MaterialTheme.typography.labelLarge,
                        color = if (active) MaterialTheme.colorScheme.onSurface else extra.subtle, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        tip?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Icons.Info, extra.warning, 14.dp)
                Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}

/** The pack as a Minecraft chest, drawn in pixels: the thread through the whole tour. */
@Composable
internal fun Chest(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val px = kotlin.math.floor(this.size.width / 14f).coerceAtLeast(1f)
        val o = (this.size.width - px * 14) / 2
        fun r(x: Int, y: Int, w: Int, h: Int, c: Color) = drawRect(c, Offset(o + x * px, o + y * px), Size(w * px, h * px))
        val edge = Color(0xFF2A1A0B); val wood = Color(0xFF9C6A35); val dark = Color(0xFF6E4520); val light = Color(0xFFB98345)
        r(0, 1, 14, 12, edge)
        r(1, 2, 12, 4, wood); r(1, 2, 12, 1, light)          // lid
        r(1, 6, 12, 1, edge)                                   // seam
        r(1, 7, 12, 5, wood); r(1, 11, 12, 1, dark)           // body
        r(6, 5, 2, 3, Color(0xFFCFCFCF)); r(6, 7, 2, 1, Color(0xFF8E8E8E)) // latch
    }
}

// -- 1. COLLECT --

private class Src(val name: String, val color: Color, val icon: @Composable (Color, androidx.compose.ui.unit.Dp) -> Unit)
private class Item(val name: String, val src: Int, val update: Boolean = false)

@Composable
internal fun CollectPage(animate: Boolean) {
    val clock = rememberTourClock(animate, 30_000, 0.99f)
    TourStage(
        tr("Collect", "Sammeln"),
        listOf(Phase(0f, tr("From every source", "Aus jeder Quelle")), Phase(0.46f, tr("Updates from each", "Updates von jeder")),
            Phase(0.74f, tr("Export for both", "Für beide exportieren"))),
        clock,
        tip = tr("CurseForge without a key: download on curseforge.com like always, Visual Pakku picks the file up.",
            "CurseForge ohne Key: Lade wie gewohnt auf curseforge.com, Visual Pakku übernimmt die Datei."),
    ) { ChestStage(clock.t) }
}

@Composable
private fun ChestStage(t: Float) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    val sources = listOf(
        Src("Modrinth", extra.modrinth) { c, d -> PixelIcon(PixelIcons.Modrinth, d, color = c) },
        Src("CurseForge", extra.curseForge) { c, d -> PixelIcon(PixelIcons.CurseForge, d, color = c) },
        Src("GitHub", extra.github) { c, d -> PixelIcon(PixelIcons.GitHub, d, color = c) },
        Src(tr("Local file", "Lokale Datei"), extra.muted) { c, d -> AppIcon(Icons.FilePlus, c, d) },
    )
    val items = listOf(
        Item("Sodium", 0, update = true), Item("Just Enough Items", 1), Item("Create", 0), Item("Simple Voice Chat", 2, update = true),
        Item("my-tweaks.jar", 3), Item("Iris Shaders", 0), Item("Waystones", 1, update = true), Item("Jade", 1), Item("Lithium", 0),
        Item("Xaero's Minimap", 1, update = true), Item("server-utils.jar", 3), Item("FerriteCore", 0), Item("Mod Menu", 0), Item("Distant Horizons", 2),
    )
    fun land(i: Int) = 0.03f + i * 0.026f
    fun fly(i: Int) = span(t, land(i) - 0.05f, land(i))
    val sweep = span(t, 0.48f, 0.66f)
    val export1 = span(t, 0.76f, 0.86f); val export2 = span(t, 0.81f, 0.91f)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        fun Float.px() = with(d) { this@px.dp.toPx() }
        val w = constraints.maxWidth.toFloat()
        val slot = 46f.px(); val gap = 4f.px(); val pad = 12f.px()
        val invW = 9 * slot + 8 * gap + 2 * pad
        // inventory plus the export column, centred on the stage
        val groupW = invW + 90f.px() + 170f.px()
        val invLeft = (w - groupW) / 2; val invTop = 140f.px()
        val headerH = 26f.px()
        fun slotTopLeft(i: Int) = Offset(invLeft + pad + (i % 9) * (slot + gap), invTop + headerH + (i / 9) * (slot + gap))
        val tileW = 140f.px(); val tileH = 44f.px()
        fun tileAt(k: Int) = Offset(invLeft + k * ((groupW - tileW) / 3f), 30f.px())
        val exportX = invLeft + invW + 90f.px()
        val files = listOf(Offset(exportX, 120f.px()), Offset(exportX, 250f.px()))

        Canvas(Modifier.fillMaxSize()) {
            // items on their way down
            items.forEachIndexed { i, it ->
                val p = fly(i)
                if (p <= 0f || p >= 1f) return@forEachIndexed
                val from = tileAt(it.src) + Offset(tileW / 2, tileH)
                val to = slotTopLeft(i) + Offset(slot / 2, slot / 2)
                val c = Offset((from.x + to.x) / 2, from.y - 20f)
                val e = ease(p)
                val q = from * ((1 - e) * (1 - e)) + c * (2 * (1 - e) * e) + to * (e * e)
                val col = sources[it.src].color
                drawRect(col.copy(alpha = 0.25f), q - Offset(12f, 12f), Size(24f, 24f))
                drawRect(col, q - Offset(7f, 7f), Size(14f, 14f))
            }
            // export: two curves out of the chest
            listOf(export1, export2).forEachIndexed { k, g ->
                if (g <= 0f) return@forEachIndexed
                val from = Offset(invLeft + invW, invTop + headerH + slot * 1.5f + gap)
                val to = files[k] + Offset(0f, 24f.px())
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(from.x, from.y); cubicTo(from.x + 50f.px(), from.y, to.x - 50f.px(), to.y, to.x, to.y) }
                val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
                val seg = androidx.compose.ui.graphics.Path().also { m.getSegment(0f, m.length * ease(g), it, true) }
                drawPath(seg, green.copy(alpha = 0.8f), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), -t * 900f)))
            }
        }
        // the sources
        sources.forEachIndexed { k, src ->
            val busy = items.withIndex().any { (i, it) -> it.src == k && fly(i) in 0.01f..0.99f }
            val glow by animateFloatAsState(if (busy) 1f else 0f, tween(150))
            Row(
                Modifier.offset { tileAt(k).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }.width(140.dp).height(44.dp)
                    .slot(border = src.color.copy(alpha = 0.35f + 0.65f * glow)).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                src.icon(src.color, 18.dp)
                Text(src.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // the chest's inventory
        val landed = items.indices.count { t >= land(it) }
        Column(Modifier.offset { IntOffset(invLeft.roundToInt(), invTop.roundToInt()) }.panel().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
            Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chest(16.dp)
                Text(tr("Your pack", "Dein Pack"), style = MaterialTheme.typography.labelMedium, color = extra.muted)
                Text("$landed", style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                if (sweep > 0f) {
                    val found = items.withIndex().count { (i, it) -> it.update && (i % 9 + 0.5f) / 9f <= sweep }
                    Text(tr("· $found updates", "· $found Updates"), style = MaterialTheme.typography.labelSmall, color = green)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(9) { c ->
                            val i = r * 9 + c
                            val item = items.getOrNull(i)
                            val here = item != null && t >= land(i)
                            // the update check passing over this column
                            val lit = sweep > 0f && sweep < 1f && kotlin.math.abs(sweep - (c + 0.5f) / 9f) < 0.08f
                            val col = item?.let { sources[it.src].color } ?: extra.subtle
                            Box(Modifier.size(46.dp).slot(border = if (here) col.copy(alpha = 0.8f) else null)
                                .background(if (lit) col.copy(alpha = 0.25f) else Color.Transparent), contentAlignment = Alignment.Center) {
                                if (here) {
                                    Text(item!!.name.filter { it.isLetter() }.take(2).let { it[0].uppercase() + it.drop(1).lowercase() },
                                        fontFamily = dev.visualpakku.desktop.theme.Pixel, style = MaterialTheme.typography.labelLarge, color = col)
                                    if (item.update && (c + 0.5f) / 9f <= sweep) Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp).background(green),
                                        contentAlignment = Alignment.Center) { AppIcon(Icons.ArrowUp, Color(0xFF0F1A0A), 11.dp) }
                                }
                            }
                        }
                    }
                }
            }
        }
        // a Minecraft tooltip on the item that just landed
        val latest = items.indices.lastOrNull { t >= land(it) }?.takeIf { t < 0.46f && t - land(it) < 0.05f }
        latest?.let { i ->
            val item = items[i]
            val at = slotTopLeft(i) + Offset(slot * 0.7f, -30f.px())
            Column(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }
                .background(Color(0xF0100010)).border(2.dp, Color(0xFF3A0F8A)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(item.name, style = MaterialTheme.typography.labelMedium, color = Color.White, fontFamily = dev.visualpakku.desktop.theme.Pixel)
                Text(sources[item.src].name, style = MaterialTheme.typography.labelSmall, color = sources[item.src].color)
            }
        }
        // the two exports
        listOf(Triple(".mrpack", "Modrinth", 0), Triple(".zip", "CurseForge", 1)).forEachIndexed { k, (ext, name, src) ->
            val a = span(listOf(export1, export2)[k], 0.7f, 1f)
            Row(
                Modifier.offset { IntOffset(files[k].x.roundToInt(), files[k].y.roundToInt()) }.alpha(a).width(170.dp).height(48.dp)
                    .slot(border = sources[src].color.copy(alpha = 0.8f)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                sources[src].icon(sources[src].color, 20.dp)
                Column {
                    Text(ext, style = MaterialTheme.typography.labelLarge, fontFamily = dev.visualpakku.desktop.theme.Pixel)
                    Text(name, style = MaterialTheme.typography.labelSmall, color = extra.muted)
                }
            }
        }
    }
}

// -- 2. CHECK --

@Composable
internal fun CheckPage(animate: Boolean) {
    val clock = rememberTourClock(animate, 26_000, 0.62f)
    TourStage(
        tr("Check", "Prüfen"),
        listOf(Phase(0f, tr("Read every jar", "Jede Datei lesen")), Phase(0.25f, tr("A rule breaks", "Eine Regel bricht")),
            Phase(0.5f, tr("Fixed together", "Zusammen behoben")), Phase(0.75f, tr("Left out", "Bleibt weg"))),
        clock,
        tip = tr("Pin a mod and updates skip it until you let go.", "Halte einen Mod fest, dann überspringen ihn Updates, bis du loslässt."),
    ) { CompatGraph(clock.t, Modifier.fillMaxSize()) }
}

// -- 3. PLAY --

@Composable
internal fun PlayPage(animate: Boolean) {
    val clock = rememberTourClock(animate, 13_000, 0.999f)
    TourStage(
        tr("Play", "Spielen"),
        listOf(Phase(0f, tr("Into every launcher", "In jeden Launcher")), Phase(0.8f, tr("All up to date", "Alle aktuell"))),
        clock,
        tip = tr("The instance check compares the instance file by file; configs you changed there are never overwritten without asking.",
            "Der Instanz-Check vergleicht Datei für Datei; Configs, die du dort geändert hast, werden nie ungefragt überschrieben."),
    ) { LauncherHub(clock.t, animate, Modifier.fillMaxSize()) }
}

// -- 4. SHARE --

@Composable
internal fun SharePage(animate: Boolean) {
    val clock = rememberTourClock(animate, 26_000, 0.99f)
    TourStage(
        tr("Share", "Teilen"),
        listOf(Phase(0f, tr("Save versions", "Versionen sichern")), Phase(0.34f, tr("With friends", "Mit Freunden")),
            Phase(0.67f, tr("Always a way back", "Immer ein Weg zurück"))),
        clock,
    ) { ShareStage(clock.t) }
}

@Composable
private fun ShareStage(t: Float) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    val red = MaterialTheme.colorScheme.error
    val commits = listOf(tr("Create added", "Create dazu"), tr("Sodium 0.6", "Sodium 0.6"), tr("Configs", "Configs"), tr("Iris added", "Iris dazu"))
    fun commitAt(i: Int) = 0.04f + i * 0.07f
    val upload = span(t, 0.36f, 0.46f)
    val toFriend = span(t, 0.48f, 0.60f)
    val experiment = span(t, 0.69f, 0.74f)    // a local change nobody wants
    val reset = span(t, 0.80f, 0.90f)         // reset to GitHub: it moves onto a backup branch
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        fun Float.px() = with(d) { this@px.dp.toPx() }
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val y = h * 0.36f
        val chestX = 90f.px()
        val lineFrom = chestX + 60f.px(); val lineTo = w * 0.62f
        fun cx(i: Int) = lineFrom + (lineTo - lineFrom) * (i + 1) / (commits.size + 1.5f)
        val extraX = cx(commits.size)
        val hub = Offset(w * 0.84f, y)
        val friend = Offset(w * 0.84f, h * 0.78f)
        Canvas(Modifier.fillMaxSize()) {
            val shown = commits.indices.count { t >= commitAt(it) }
            // the main line, growing with each version
            val end = if (shown == 0) lineFrom else cx(shown - 1)
            drawLine(extra.muted, Offset(lineFrom, y), Offset(end, y), 3.dp.toPx())
            commits.indices.forEach { i ->
                val p = span(t, commitAt(i), commitAt(i) + 0.03f)
                if (p > 0f) drawCircle(green, 8.dp.toPx() * ease(p), Offset(cx(i), y))
            }
            // upload to GitHub, then to the friend
            if (upload > 0f) {
                val a = Offset(cx(commits.size - 1) + 14f, y); val b = hub - Offset(40f.px(), 0f)
                drawLine(green.copy(alpha = 0.6f), a, a + (b - a) * ease(upload), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), -t * 650f))
            }
            if (toFriend > 0f) {
                val a = hub + Offset(0f, 40f.px()); val b = friend - Offset(0f, 44f.px())
                drawLine(green.copy(alpha = 0.6f), a, a + (b - a) * ease(toFriend), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), -t * 650f))
            }
            // the unwanted local change: on the line, then moved down onto a backup branch
            if (experiment > 0f) {
                val down = ease(reset) * 70f.px()
                val at = Offset(extraX, y + down)
                if (reset > 0f) drawLine(extra.subtle, Offset(cx(commits.size - 1), y), at, 2.dp.toPx())
                else drawLine(red.copy(alpha = 0.6f), Offset(cx(commits.size - 1), y), at, 3.dp.toPx())
                drawCircle(if (reset > 0f) extra.subtle else red, 8.dp.toPx() * ease(experiment), at)
            }
        }
        // labels under the versions
        commits.forEachIndexed { i, label ->
            val a = span(t, commitAt(i), commitAt(i) + 0.04f)
            Text(label, Modifier.offset { IntOffset((cx(i) - 40f.px()).roundToInt(), (y + 16f.px()).roundToInt()) }.width(80.dp).alpha(a),
                style = MaterialTheme.typography.labelSmall, color = extra.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (experiment > 0f) {
            val down = ease(reset) * 70f.px()
            Text(if (reset > 0f) tr("kept on a backup branch", "liegt im Backup-Branch") else tr("experiment", "Experiment"),
                Modifier.offset { IntOffset((extraX - 70f.px()).roundToInt(), (y + down + 16f.px()).roundToInt()) }.width(140.dp).alpha(experiment),
                style = MaterialTheme.typography.labelSmall, color = if (reset > 0f) extra.subtle else MaterialTheme.colorScheme.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        // your pack
        Column(Modifier.offset { IntOffset((chestX - 40f.px()).roundToInt(), (y - 40f.px()).roundToInt()) }.width(80.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PixelSlot(64.dp) { Chest(40.dp) }
            Text(tr("You", "Du"), style = MaterialTheme.typography.labelMedium)
        }
        // GitHub
        val online = upload >= 1f
        Column(Modifier.offset { IntOffset((hub.x - 50f.px()).roundToInt(), (hub.y - 40f.px()).roundToInt()) }.width(100.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(68.dp).border(2.dp, green.copy(alpha = if (online) 1f else 0f), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                PixelSlot(64.dp) { PixelIcon(PixelIcons.GitHub, 36.dp, color = extra.github) }
            }
            Text("GitHub", style = MaterialTheme.typography.labelMedium)
            if (reset >= 1f) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AppIcon(Icons.Undo2, green, 11.dp)
                Text(tr("reset to this", "darauf zurück"), style = MaterialTheme.typography.labelSmall, color = green)
            }
        }
        // the friend, who gets the same pack
        val got = toFriend >= 1f
        Row(Modifier.offset { IntOffset((friend.x - 90f.px()).roundToInt(), (friend.y - 32f.px()).roundToInt()) }.width(180.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelSlot(56.dp) { Face(32.dp) }
            Column {
                Text(tr("A friend", "Ein Freund"), style = MaterialTheme.typography.labelMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.alpha(if (got) 1f else 0.4f)) {
                    Chest(14.dp)
                    Text(if (got) tr("same pack", "dasselbe Pack") else tr("waiting …", "wartet …"), style = MaterialTheme.typography.labelSmall,
                        color = if (got) green else extra.subtle)
                }
            }
        }
    }
}

/** A blocky player face, drawn in pixels (not any particular skin). */
@Composable
private fun Face(size: androidx.compose.ui.unit.Dp) {
    Canvas(Modifier.size(size)) {
        val px = this.size.width / 8f
        fun r(x: Int, y: Int, w: Int, h: Int, c: Color) = drawRect(c, Offset(x * px, y * px), Size(w * px, h * px))
        r(0, 0, 8, 8, Color(0xFFC79A74))                 // skin
        r(0, 0, 8, 2, Color(0xFF4A3222)); r(0, 2, 1, 1, Color(0xFF4A3222)); r(7, 2, 1, 1, Color(0xFF4A3222)) // hair
        r(1, 4, 2, 1, Color.White); r(2, 4, 1, 1, Color(0xFF3B5BA8))   // eyes
        r(5, 4, 2, 1, Color.White); r(5, 4, 1, 1, Color(0xFF3B5BA8))
        r(3, 6, 2, 1, Color(0xFF8A5A40))                 // mouth
    }
}

// -- shared animations --

@Composable
private fun LauncherHub(t: Float, animate: Boolean, modifier: Modifier) {
    val green = MaterialTheme.colorScheme.primary
    val line = AppTheme.extra.subtle
    val launchers = listOf(LauncherKind.PRISM, LauncherKind.CURSEFORGE, LauncherKind.MODRINTH_APP, LauncherKind.GDLAUNCHER)
    // left column top/bottom, right column top/bottom
    val spots = listOf(Offset(0.13f, 0.24f), Offset(0.13f, 0.76f), Offset(0.87f, 0.24f), Offset(0.87f, 0.76f))
    fun leave(i: Int) = 0.08f + i * 0.14f
    fun arrive(i: Int) = leave(i) + 0.3f
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val center = Offset(w / 2, h / 2)
        Canvas(Modifier.fillMaxSize()) {
            spots.forEachIndexed { i, s ->
                val to = Offset(s.x * w, s.y * h)
                val done = t >= arrive(i)
                drawLine(if (done) green.copy(alpha = 0.55f) else line.copy(alpha = 0.5f), center, to, 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), -t * 350f))
                // the update on its way: a small block that eases into the launcher
                val p = span(t, leave(i), arrive(i))
                if (p > 0f && p < 1f) {
                    val e = ease(p)
                    val at = center + (to - center) * e
                    val s2 = 9.dp.toPx()
                    drawRect(green, at - Offset(s2 / 2, s2 / 2), Size(s2, s2))
                    drawRect(green.copy(alpha = 0.25f), at - Offset(s2, s2), Size(s2 * 2, s2 * 2))
                }
            }
        }
        // the pack
        val pulse = if (animate) 1f + 0.05f * sin(t * 2 * Math.PI.toFloat() * 6) else 1f
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelSlot(76.dp, Modifier.scale(pulse)) { Chest(48.dp) }
            Text(tr("Your pack", "Dein Pack"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        launchers.forEachIndexed { i, kind ->
            val done = t >= arrive(i)
            val glow by animateFloatAsState(if (done) 1f else 0f, tween(300))
            val nodeW = 150.dp
            Column(
                Modifier.width(nodeW).offset {
                    IntOffset((spots[i].x * w - nodeW.toPx() / 2).roundToInt(), (spots[i].y * h - 44.dp.toPx()).roundToInt())
                },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(56.dp).border(2.dp, green.copy(alpha = glow), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                    PixelSlot(52.dp) { PixelIcons.of(kind)?.let { PixelIcon(it, 32.dp, color = launcherColor(kind)) } }
                }
                Text(kind.displayName, style = MaterialTheme.typography.labelMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.alpha(0.4f + 0.6f * glow)) {
                    AppIcon(if (done) Icons.Check else Icons.RefreshCw, if (done) green else AppTheme.extra.subtle, 11.dp)
                    Text(if (done) tr("up to date", "aktuell") else tr("updating …", "aktualisiere …"), style = MaterialTheme.typography.labelSmall,
                        color = if (done) green else AppTheme.extra.subtle)
                }
            }
        }
    }
}


private class TourNode(val id: String, val name: String, val at: Offset, val from: String, val to: String? = null)

/**
 * The mods as a graph. Phase 0: a magnifying glass goes from mod to mod, reading each jar, and the
 * "needs" arrows grow in. 1: the Aeronautics update turns the arrow from High Skies red. 2: the
 * High Skies update arrives, both turn amber, the arrow green. 3: Sodium's update clashes with Veil
 * inside Sable: red, crossed out. The glass stays on whatever the phase is about.
 */
@Composable
private fun CompatGraph(t: Float, modifier: Modifier) {
    val green = MaterialTheme.colorScheme.primary
    val red = MaterialTheme.colorScheme.error
    val muted = AppTheme.extra.muted
    val nodes = listOf(
        TourNode("create", "Create", Offset(0.17f, 0.44f), "6.0.6"),
        TourNode("deco", "Create Deco", Offset(0.17f, 0.85f), "2.0.3"),
        TourNode("aero", "Aeronautics", Offset(0.50f, 0.15f), "1.3.2", "1.3.3"),
        TourNode("sable", "Sable · Veil", Offset(0.50f, 0.66f), "4.3.2"),
        TourNode("skies", "High Skies", Offset(0.83f, 0.44f), "0.4.2", "0.4.3"),
        TourNode("sodium", "Sodium", Offset(0.83f, 0.85f), "0.8.13", "0.8.14"),
    )
    val byId = nodes.associateBy { it.id }
    // dependent -> dependency
    val edges = listOf("aero" to "create", "skies" to "aero", "skies" to "create", "deco" to "create", "sodium" to "sable", "aero" to "sable")
    // phase 0: the glass visits the mods in list order
    val read = span(t, 0.02f, 0.22f) * nodes.size
    fun readAt(id: String) = (read - nodes.indexOfFirst { it.id == id }).coerceIn(0f, 1f)
    val p1 = span(t, 0.25f, 0.30f)   // Aeronautics updates
    val p2 = span(t, 0.50f, 0.55f)   // High Skies comes along
    val p3 = span(t, 0.75f, 0.80f)   // Sodium update clashes

    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val hw = with(density) { 70.dp.toPx() }; val hh = with(density) { 22.dp.toPx() }
        fun pos(id: String) = byId.getValue(id).at.let { Offset(it.x * w, it.y * h) }
        /** Where the line from [from] towards [to] leaves the node box around [from]. */
        fun edgeOf(from: Offset, to: Offset): Offset {
            val d = to - from
            val k = minOf(if (d.x != 0f) hw / kotlin.math.abs(d.x) else Float.MAX_VALUE, if (d.y != 0f) hh / kotlin.math.abs(d.y) else Float.MAX_VALUE)
            return from + d * (k + 0.04f)
        }
        Canvas(Modifier.fillMaxSize()) {
            edges.forEach { (from, to) ->
                val ca = pos(from); val cb = pos(to)
                // a gentle curve: the control point sits off the middle, to the left of the direction
                val d = cb - ca
                val c = (ca + cb) / 2f + Offset(-d.y, d.x) * 0.22f
                val a = edgeOf(ca, c); val b = edgeOf(cb, c)
                val grow = minOf(readAt(from), readAt(to))
                if (grow <= 0f) return@forEach
                val color = when {
                    from == "skies" && to == "aero" -> when { p2 >= 1f -> green; p1 >= 1f -> red; else -> muted }
                    from == "sodium" -> if (p3 >= 1f) red else muted
                    else -> muted
                }
                val bad = color == red
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(a.x, a.y); quadraticTo(c.x, c.y, b.x, b.y) }
                val measure = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
                val drawn = androidx.compose.ui.graphics.Path().also { measure.getSegment(0f, measure.length * ease(grow), it, true) }
                drawPath(drawn, color.copy(alpha = if (bad) 0.95f else 0.75f),
                    style = Stroke((if (bad) 3 else 2).dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        pathEffect = if (bad) PathEffect.dashPathEffect(floatArrayOf(10f, 7f), -t * 650f) else null))
                // arrow head along the curve's end tangent
                if (grow >= 1f) {
                    val dir = (b - c) / (b - c).getDistance()
                    val n = Offset(-dir.y, dir.x)
                    val head = androidx.compose.ui.graphics.Path().apply {
                        moveTo(b.x, b.y)
                        lineTo((b - dir * 13f + n * 7f).x, (b - dir * 13f + n * 7f).y)
                        lineTo((b - dir * 13f - n * 7f).x, (b - dir * 13f - n * 7f).y)
                        close()
                    }
                    drawPath(head, color)
                }
            }
            // a red pulse around the clash
            if (p3 >= 1f) {
                val m = (pos("sodium") + pos("sable")) / 2f
                drawCircle(red.copy(alpha = 0.3f), 20f + 8f * sin(t * 130f), m + Offset(0f, 6f), style = Stroke(3f))
            }
        }
        nodes.forEach { n ->
            val seen = readAt(n.id) >= 1f
            val updated = when (n.id) { "aero" -> p1 >= 1f; "skies" -> p2 >= 1f; "sodium" -> p3 >= 1f; else -> false }
            val state = when {
                n.id == "aero" && p1 >= 1f && p2 < 1f -> NodeState.BROKEN
                (n.id == "aero" || n.id == "skies") && p2 >= 1f -> NodeState.TOGETHER
                n.id == "sodium" && p3 >= 1f -> NodeState.CONFLICT
                else -> NodeState.OK
            }
            GraphNode(n, updated, state, seen, Modifier.offset {
                IntOffset((n.at.x * w - 70.dp.toPx()).roundToInt(), (n.at.y * h - 22.dp.toPx()).roundToInt())
            })
        }
        // the magnifying glass: from mod to mod while reading, then onto what each phase is about
        val focus: Offset = run {
            fun mid(x: String, y: String) = (pos(x) + pos(y)) / 2f
            val reading = nodes.map { pos(it.id) }
            val stops = listOf(
                0.00f to pos("create") - Offset(0f, h * 0.1f),
                0.25f to mid("skies", "aero"),
                0.50f to pos("skies"),
                0.75f to mid("sodium", "sable"),
            )
            if (t < 0.24f) {
                val i = read.toInt().coerceIn(0, reading.lastIndex)
                val from = if (i == 0) stops[0].second else reading[i - 1]
                from + (reading[i] - from) * ease((read - i).coerceIn(0f, 1f).let { minOf(1f, it * 1.6f) })
            } else {
                val k = stops.indexOfLast { t >= it.first }.coerceAtLeast(1)
                val prev = if (k == 1) reading.last() else stops[k - 1].second
                prev + (stops[k].second - prev) * ease(span(t, stops[k].first, stops[k].first + 0.04f))
            }
        }
        val glass = 46.dp
        val bob = if (t in 0.02f..0.22f) 0f else 3f * sin(t * 85f)
        Box(Modifier.offset {
            // the lens centre of the icon sits at about 11/24 of its size
            val g = glass.toPx(); IntOffset((focus.x - g * 0.46f).roundToInt(), (focus.y - g * 0.46f + bob).roundToInt())
        }.size(glass)) {
            Box(Modifier.offset(3.dp, 3.dp)) { AppIcon(Icons.Search, Color.Black.copy(alpha = 0.6f), glass) }
            AppIcon(Icons.Search, Color(0xFFE8E6E1), glass)
        }
    }
}

private enum class NodeState { OK, BROKEN, TOGETHER, CONFLICT }

@Composable
private fun GraphNode(n: TourNode, updated: Boolean, state: NodeState, seen: Boolean, modifier: Modifier) {
    val extra = AppTheme.extra
    val color = when (state) {
        NodeState.OK -> if (seen) MaterialTheme.colorScheme.primary else extra.subtle
        NodeState.BROKEN, NodeState.CONFLICT -> MaterialTheme.colorScheme.error
        NodeState.TOGETHER -> extra.warning
    }
    val border by animateColorAsState(color, tween(350))
    val a by animateFloatAsState(if (seen) 1f else 0.35f, tween(300))
    Column(
        modifier.width(140.dp).height(44.dp).alpha(a).slot(border = border.copy(alpha = if (state == NodeState.OK) 0.5f else 1f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(n.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val crossed = state == NodeState.CONFLICT
            Text(if (updated && n.to != null) "${n.from} → ${n.to}" else n.from, style = MaterialTheme.typography.labelSmall,
                color = if (updated) border else extra.muted, maxLines = 1,
                textDecoration = if (crossed) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
        }
    }
}
