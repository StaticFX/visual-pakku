package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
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
        Box(Modifier.fillMaxWidth().height(480.dp).clip(MaterialTheme.shapes.large).background(extra.card), content = stage)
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

// -- THE TOUR: one continuous film --

private class Src(val name: String, val color: Color, val icon: @Composable (Color, androidx.compose.ui.unit.Dp) -> Unit)

// Where each scene sits on the film's clock (0..1).
private const val SOURCES_IN = 0.06f
private const val PULL = 0.12f
private const val PACK = 0.24f
private const val LAUNCHERS_IN = 0.36f
private const val TO_UPDATES = 0.56f
private const val UPDATES = 0.62f

/**
 * The whole tour in one animation: Visual Pakku in the middle, the sources come down from the top
 * and their mods are pulled in, out comes one pack, the pack goes into every launcher, then the
 * picture cleanly turns into the update check.
 */
@Composable
internal fun TourFilm(animate: Boolean) {
    val clock = rememberTourClock(animate, 64_000, 0.5f)
    val t = clock.t
    val g = span(t, UPDATES, 1f)   // the update graph's own clock
    val caption = when {
        t < PULL -> tr("Visual Pakku manages your modpack.", "Visual Pakku verwaltet dein Modpack.")
        t < PACK -> tr("It pulls mods from Modrinth, CurseForge, GitHub and your own files …", "Es holt Mods von Modrinth, CurseForge, GitHub und aus deinen eigenen Dateien …")
        t < LAUNCHERS_IN -> tr("… and makes one pack out of them.", "… und macht daraus ein Pack.")
        t < TO_UPDATES -> tr("The pack goes into every launcher and stays up to date there.", "Das Pack kommt in jeden Launcher und bleibt dort aktuell.")
        t < UPDATES -> tr("Before an update goes in …", "Bevor ein Update reinkommt …")
        g < 0.25f -> tr("… every mod file is read: who needs whom.", "… wird jede Mod-Datei gelesen: wer braucht wen.")
        g < 0.5f -> tr("An update breaks a rule: High Skies needs Aeronautics 1.3.2.", "Ein Update bricht eine Regel: High Skies braucht Aeronautics 1.3.2.")
        g < 0.75f -> tr("Updating High Skies too fixes it: both are selected together.", "Das Update von High Skies behebt es: beide werden zusammen ausgewählt.")
        else -> tr("No fix yet: the update is left out, you decide.", "Noch keine Lösung: Das Update bleibt weg, du entscheidest.")
    }
    TourStage(
        tr("How Visual Pakku works", "So funktioniert Visual Pakku"),
        listOf(Phase(0f, tr("Sources", "Quellen")), Phase(PACK, tr("One pack", "Ein Pack")),
            Phase(LAUNCHERS_IN, tr("Every launcher", "Jeder Launcher")), Phase(TO_UPDATES, tr("Safe updates", "Sichere Updates"))),
        clock,
    ) {
        // a clean cut: scene 1 shrinks away completely, then the update graph grows in
        val mid = (TO_UPDATES + UPDATES) / 2
        val out = span(t, TO_UPDATES, mid)
        val into = span(t, mid, UPDATES)
        if (out < 1f) Box(Modifier.fillMaxSize().alpha(1f - ease(out)).scale(1f - 0.1f * ease(out))) { PackScene(t, animate) }
        if (into > 0f) Box(Modifier.fillMaxSize().alpha(ease(into)).scale(0.94f + 0.06f * ease(into))) { CompatGraph(g, Modifier.fillMaxSize()) }
        // what's happening, in one line
        androidx.compose.animation.AnimatedContent(caption, Modifier.align(Alignment.TopStart).padding(16.dp),
            transitionSpec = { fadeIn(tween(350, delayMillis = 250)) togetherWith androidx.compose.animation.fadeOut(tween(200)) }) { text ->
            Text(text, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
        }
    }
}

@Composable
private fun PackScene(t: Float, animate: Boolean) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    val sources = listOf(
        Src("Modrinth", extra.modrinth) { c, d -> PixelIcon(PixelIcons.Modrinth, d, color = c) },
        Src("CurseForge", extra.curseForge) { c, d -> PixelIcon(PixelIcons.CurseForge, d, color = c) },
        Src("GitHub", extra.github) { c, d -> PixelIcon(PixelIcons.GitHub, d, color = c) },
        Src(tr("Your files", "Deine Dateien"), extra.muted) { c, d -> AppIcon(Icons.FilePlus, c, d) },
    )
    val launchers = listOf(LauncherKind.PRISM, LauncherKind.CURSEFORGE, LauncherKind.MODRINTH_APP, LauncherKind.GDLAUNCHER)
    // the mods being pulled in: which source each comes from
    val mods = listOf(0, 1, 0, 2, 3, 0, 1, 1, 0, 2, 3, 0, 1, 0)
    fun pullAt(i: Int) = PULL + 0.006f + i * 0.0078f
    fun pull(i: Int) = span(t, pullAt(i), pullAt(i) + 0.022f)
    val packOut = span(t, PACK, PACK + 0.05f)
    fun launcherIn(i: Int) = span(t, LAUNCHERS_IN + i * 0.012f, LAUNCHERS_IN + i * 0.012f + 0.03f)
    fun sendAt(i: Int) = LAUNCHERS_IN + 0.05f + i * 0.03f
    fun send(i: Int) = span(t, sendAt(i), sendAt(i) + 0.06f)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        fun Float.px() = with(d) { this@px.dp.toPx() }
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val logo = Offset(w / 2, h * 0.36f)
        val chest = Offset(w / 2, h * 0.62f)
        fun srcAt(k: Int) = Offset(w * (0.17f + k * 0.22f), h * 0.15f)
        fun launcherAt(k: Int) = Offset(w * (0.17f + k * 0.22f), h * 0.88f)
        val srcIn = { k: Int -> span(t, SOURCES_IN + k * 0.01f, SOURCES_IN + k * 0.01f + 0.035f) }

        Canvas(Modifier.fillMaxSize()) {
            // sources -> logo: a faint line while it pulls, and the mods travelling down it
            sources.indices.forEach { k ->
                val a = srcIn(k)
                if (a <= 0f) return@forEach
                val from = srcAt(k) + Offset(0f, 22f.px())
                val to = logo - Offset(0f, 46f.px())
                val active = t in PULL..PACK + 0.02f
                drawLine((if (active) sources[k].color else extra.subtle).copy(alpha = 0.35f * a), from, to, 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), -t * 900f))
            }
            mods.forEachIndexed { i, k ->
                val p = pull(i)
                if (p <= 0f || p >= 1f) return@forEachIndexed
                val from = srcAt(k) + Offset(0f, 22f.px()); val to = logo
                val q = from + (to - from) * ease(p)
                val col = sources[k].color
                drawRect(col.copy(alpha = 0.25f), q - Offset(10f, 10f), Size(20f, 20f))
                drawRect(col, q - Offset(6f, 6f), Size(12f, 12f))
            }
            // logo -> pack
            if (packOut > 0f) drawLine(green.copy(alpha = 0.5f), logo + Offset(0f, 46f.px()), logo + (chest - logo) * ease(packOut) - Offset(0f, 30f.px() * packOut),
                2.dp.toPx())
            // pack -> launchers
            launchers.indices.forEach { k ->
                if (launcherIn(k) <= 0f) return@forEach
                val from = chest + Offset(0f, 34f.px()); val to = launcherAt(k) - Offset(0f, 28f.px())
                val c = Offset(to.x, from.y + (to.y - from.y) * 0.2f)
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(from.x, from.y); quadraticTo(c.x, c.y, to.x, to.y) }
                val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
                val done = send(k) >= 1f
                drawPath(path, (if (done) green else extra.subtle).copy(alpha = if (done) 0.6f else 0.35f),
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), -t * 900f)))
                val p = send(k)
                if (p > 0f && p < 1f) {
                    val q = m.getPosition(m.length * ease(p))
                    drawRect(green.copy(alpha = 0.25f), q - Offset(11f, 11f), Size(22f, 22f))
                    drawRect(green, q - Offset(7f, 7f), Size(14f, 14f))
                }
            }
        }

        // the sources, coming down from the top
        sources.forEachIndexed { k, src ->
            val a = srcIn(k)
            val busy = mods.withIndex().any { (i, m) -> m == k && pull(i) in 0.01f..0.99f }
            val glow by animateFloatAsState(if (busy) 1f else 0f, tween(200))
            Row(
                Modifier.offset { (srcAt(k) - Offset(75f.px(), 22f.px()) - Offset(0f, (1f - ease(a)) * 90f.px())).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                    .alpha(a).width(150.dp).height(44.dp).slot(border = src.color.copy(alpha = 0.35f + 0.65f * glow)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                src.icon(src.color, 18.dp)
                Text(src.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }

        // Visual Pakku in the middle; it pulses with each mod it takes in
        val intro = if (animate) span(t, 0f, 0.04f) else 1f
        val gulp = mods.indices.maxOfOrNull { i -> val p = span(t, pullAt(i) + 0.022f, pullAt(i) + 0.03f); if (p in 0.01f..0.99f) sin(p * Math.PI.toFloat()) else 0f } ?: 0f
        Column(Modifier.offset { IntOffset((logo.x - 60f.px()).roundToInt(), (logo.y - 46f.px()).roundToInt()) }.width(120.dp).alpha(intro),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PixelSlot(92.dp, Modifier.scale((0.6f + 0.4f * ease(intro)) * (1f + 0.06f * gulp))) { AppLogoIcon(60.dp) }
            Text("Visual Pakku", fontFamily = dev.visualpakku.desktop.theme.Pixel, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.background(extra.card).padding(horizontal = 6.dp))
        }

        // the pack it makes
        if (packOut > 0f) {
            val at = logo + (chest - logo) * ease(packOut)
            val inPack = mods.indices.count { t >= pullAt(it) + 0.022f }
            Row(Modifier.offset { IntOffset((at.x - 110f.px()).roundToInt(), (at.y - 28f.px()).roundToInt()) }.width(220.dp).alpha(packOut)
                .panel().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chest(36.dp)
                Column {
                    Text(tr("Your pack", "Dein Pack"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(tr("$inPack mods · 4 sources", "$inPack Mods · 4 Quellen"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
                }
            }
        }

        // the launchers, coming up from the bottom
        launchers.forEachIndexed { k, kind ->
            val a = launcherIn(k)
            if (a <= 0f) return@forEachIndexed
            val done = send(k) >= 1f
            val glow by animateFloatAsState(if (done) 1f else 0f, tween(300))
            Row(
                Modifier.offset { (launcherAt(k) - Offset(80f.px(), 26f.px()) + Offset(0f, (1f - ease(a)) * 90f.px())).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                    .alpha(a).width(160.dp).height(52.dp).slot(border = green.copy(alpha = 0.25f + 0.75f * glow)).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PixelIcons.of(kind)?.let { PixelIcon(it, 24.dp, color = launcherColor(kind)) }
                Column {
                    Text(kind.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.alpha(0.5f + 0.5f * glow)) {
                        AppIcon(if (done) Icons.Check else Icons.RefreshCw, if (done) green else extra.subtle, 10.dp)
                        Text(if (done) tr("up to date", "aktuell") else tr("waiting …", "wartet …"), style = MaterialTheme.typography.labelSmall,
                            color = if (done) green else extra.subtle)
                    }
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
