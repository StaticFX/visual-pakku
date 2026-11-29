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

// -- OVERVIEW --

@Composable
internal fun OverviewPage(animate: Boolean) {
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StepTitle(tr("What Visual Pakku does for you", "Was Visual Pakku für dich tut"),
            tr("A visual home for your Pakku modpacks. Everything stays plain files.", "Ein visuelles Zuhause für deine Pakku-Modpacks. Alles bleibt in normalen Dateien."))
        OverviewHub(animate, Modifier.fillMaxWidth().height(440.dp))
    }
}

private class HubItem(val icon: @Composable (Color) -> Unit, val title: String, val body: String, val angle: Float)

/** Visual Pakku in the middle; its three foundations appear around it one after the other, joined by live lines. */
@Composable
private fun OverviewHub(animate: Boolean, modifier: Modifier) {
    val items = listOf(
        HubItem({ c -> PixelIcon(PixelIcons.GitHub, 22.dp, color = c) }, tr("Pack sharing", "Packs teilen"),
            tr("The pack is a git repo: save versions, put it on GitHub, sync with friends.", "Das Pack ist ein Git-Repo: Versionen sichern, auf GitHub stellen, mit Freunden abgleichen."), -145f),
        HubItem({ c -> AppIcon(Icons.FilePlus, c, 22.dp) }, tr("Local jar files", "Lokale Jar-Dateien"),
            tr("Mods from anywhere, not just Modrinth and CurseForge. Their source is found when there is one.",
                "Mods von überall, nicht nur Modrinth und CurseForge. Ihre Quelle wird gefunden, wenn es eine gibt."), -35f),
        HubItem({ c -> AppIcon(Icons.Link2, c, 22.dp) }, tr("Dependency resolution", "Abhängigkeiten auflösen"),
            tr("Add a mod and what it needs comes along. Missing pieces are shown before you apply.",
                "Füge einen Mod hinzu, und was er braucht, kommt mit. Fehlendes siehst du, bevor du anwendest."), 90f),
    )
    // each item: its line grows out of the centre, then the card fades in
    val appear = remember { androidx.compose.animation.core.Animatable(if (animate) 0f else items.size.toFloat()) }
    LaunchedEffect(Unit) {
        frameDelay(300)
        appear.animateTo(items.size.toFloat(), tween(items.size * 650, easing = androidx.compose.animation.core.LinearEasing))
    }
    val shown = appear.value
    val t = loop(animate, 2400, 0.3f)
    val green = MaterialTheme.colorScheme.primary
    val line = AppTheme.extra.subtle
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val center = Offset(w / 2, h / 2 - 10f)
        val rx = w * 0.34f; val ry = h * 0.40f
        fun at(i: Int) = Math.toRadians(items[i].angle.toDouble()).let { a -> center + Offset((kotlin.math.cos(a) * rx).toFloat(), (sin(a) * ry).toFloat()) }
        Canvas(Modifier.fillMaxSize()) {
            items.indices.forEach { i ->
                val grow = (shown - i).coerceIn(0f, 1f)
                if (grow <= 0f) return@forEach
                val to = at(i)
                val d = to - center
                val c = (center + to) / 2f + Offset(-d.y, d.x) * 0.12f
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(center.x, center.y); quadraticTo(c.x, c.y, to.x, to.y) }
                val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
                val seg = androidx.compose.ui.graphics.Path().also { m.getSegment(0f, m.length * ease(span(grow, 0f, 0.6f)), it, true) }
                drawPath(seg, line.copy(alpha = 0.7f), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), -t * 64f)))
                // a pulse running outwards once the line is there
                if (grow >= 0.6f) {
                    val p = m.getPosition(m.length * ((t + i * 0.33f) % 1f))
                    drawRect(green, p - Offset(4f, 4f), Size(8f, 8f))
                    drawRect(green.copy(alpha = 0.25f), p - Offset(8f, 8f), Size(16f, 16f))
                }
            }
        }
        // the app
        Column(Modifier.offset { IntOffset((center.x - 60.dp.toPx()).roundToInt(), (center.y - 52.dp.toPx()).roundToInt()) }.width(120.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val pulse = if (animate) 1f + 0.04f * sin(t * 2 * Math.PI.toFloat()) else 1f
            PixelSlot(80.dp, Modifier.scale(pulse)) { AppLogoIcon(52.dp) }
            Text("Visual Pakku", fontFamily = dev.visualpakku.desktop.theme.Pixel, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        items.forEachIndexed { i, item ->
            val a = span(shown - i, 0.45f, 0.9f)
            val cardW = 270.dp
            val p = at(i)
            Column(
                Modifier.width(cardW).offset {
                    IntOffset((p.x - cardW.toPx() / 2).roundToInt(), (p.y - 44.dp.toPx() + (1f - a) * 12.dp.toPx()).roundToInt())
                }.alpha(a).panel().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(34.dp).clip(MaterialTheme.shapes.medium).background(green.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { item.icon(green) }
                    Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Text(item.body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            }
        }
    }
}

// -- LAUNCHERS --

@Composable
internal fun LaunchersPage(animate: Boolean) {
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StepTitle(tr("One pack, any launcher", "Ein Pack, jeder Launcher"),
            tr("The pack lives as plain Pakku files, not inside a launcher. Visual Pakku puts it into Prism, CurseForge, the Modrinth App or GDLauncher and keeps it up to date there.",
                "Das Pack liegt als normale Pakku-Dateien vor, nicht in einem Launcher. Visual Pakku bringt es nach Prism, CurseForge, in die Modrinth App oder nach GDLauncher und hält es dort aktuell."))
        LauncherHub(animate, Modifier.fillMaxWidth().height(250.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Point(Icons.Search, tr("Instance check", "Instanz-Check"),
                tr("Compares the instance file by file: what's missing, changed or extra.", "Vergleicht die Instanz Datei für Datei: was fehlt, geändert oder zu viel ist."))
            Point(Icons.RefreshCw, tr("One-click update", "Mit einem Klick aktuell"),
                tr("Brings the instance to the pack. Configs you changed there are never overwritten without asking.",
                    "Bringt die Instanz auf den Stand des Packs. Configs, die du dort geändert hast, werden nie ungefragt überschrieben."))
            Point(Icons.Link2, tr("Switch any time", "Jederzeit wechseln"),
                tr("Link another instance or another launcher. The pack stays the same.", "Verknüpfe eine andere Instanz oder einen anderen Launcher. Das Pack bleibt dasselbe."))
        }
    }
}

/** The pack in the middle; updates travel along the lines into each launcher, which lights up. */
@Composable
private fun LauncherHub(animate: Boolean, modifier: Modifier) {
    val t = loop(animate, 5200, 0.999f)
    val green = MaterialTheme.colorScheme.primary
    val line = AppTheme.extra.subtle
    val launchers = listOf(LauncherKind.PRISM, LauncherKind.CURSEFORGE, LauncherKind.MODRINTH_APP, LauncherKind.GDLAUNCHER)
    // left column top/bottom, right column top/bottom
    val spots = listOf(Offset(0.13f, 0.24f), Offset(0.13f, 0.76f), Offset(0.87f, 0.24f), Offset(0.87f, 0.76f))
    fun leave(i: Int) = 0.08f + i * 0.14f
    fun arrive(i: Int) = leave(i) + 0.3f
    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val center = Offset(w / 2, h / 2)
        Canvas(Modifier.fillMaxSize()) {
            spots.forEachIndexed { i, s ->
                val to = Offset(s.x * w, s.y * h)
                val done = t >= arrive(i)
                drawLine(if (done) green.copy(alpha = 0.55f) else line.copy(alpha = 0.5f), center, to, 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), -t * 160f))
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
        val pulse = if (animate) 1f + 0.05f * sin(t * 2 * Math.PI.toFloat() * 3) else 1f
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelSlot(76.dp, Modifier.scale(pulse)) { AppLogoIcon(48.dp) }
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

@Composable
private fun RowScope.Point(icon: ImageVector, title: String, body: String) {
    Column(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).background(AppTheme.extra.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(icon, MaterialTheme.colorScheme.primary, 16.dp)
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

// -- UPDATE MANAGER --

@Composable
internal fun UpdatesPage(animate: Boolean) {
    // one loop through four phases; still frames show the "fix" phase
    val t = loop(animate, 12_000, 0.62f)
    val phase = (t * 4).toInt().coerceIn(0, 3)
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StepTitle(tr("Updates that don't break your pack", "Updates, die dein Pack nicht kaputt machen"),
            tr("Before an update goes in, Visual Pakku opens every mod file and reads which versions of other mods it needs. Conflicts show up here, not as a crash.",
                "Bevor ein Update reinkommt, öffnet Visual Pakku jede Mod-Datei und liest, welche Versionen anderer Mods sie braucht. Konflikte siehst du hier, nicht als Absturz."))
        Row(Modifier.fillMaxWidth().height(300.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CompatGraph(t, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(300.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PhaseLine(0, phase, Icons.Search, tr("Read every jar", "Jede Datei lesen"),
                    tr("Who needs whom, and in which versions.", "Wer wen braucht, und in welchen Versionen."))
                PhaseLine(1, phase, Icons.TriangleAlert, tr("An update breaks a rule", "Ein Update bricht eine Regel"),
                    tr("High Skies needs Aeronautics exactly 1.3.2.", "High Skies braucht Aeronautics genau 1.3.2."))
                PhaseLine(2, phase, Icons.Plus, tr("Another update fixes it", "Ein anderes Update behebt es"),
                    tr("They're selected together.", "Sie werden zusammen ausgewählt."))
                PhaseLine(3, phase, Icons.X, tr("No fix yet: left out", "Noch kein Fix: bleibt weg"),
                    tr("Shown as a conflict; you decide.", "Steht als Konflikt da; du entscheidest."))
            }
        }
    }
}

@Composable
private fun PhaseLine(index: Int, current: Int, icon: ImageVector, title: String, body: String) {
    val active = index == current
    val color = when (index) { 1, 3 -> MaterialTheme.colorScheme.error; 2 -> AppTheme.extra.warning; else -> MaterialTheme.colorScheme.primary }
    val bg by animateColorAsState(if (active) color.copy(alpha = 0.12f) else Color.Transparent, tween(300))
    val a by animateFloatAsState(if (active || index < current) 1f else 0.45f, tween(300))
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(bg).padding(horizontal = 12.dp, vertical = 10.dp).alpha(a),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(22.dp).border(1.dp, color, RoundedCornerShape(2.dp)), contentAlignment = Alignment.Center) {
            Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = color)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(icon, color, 13.dp)
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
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

    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)) {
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
                        pathEffect = if (bad) PathEffect.dashPathEffect(floatArrayOf(10f, 7f), -t * 300f) else null))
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
                drawCircle(red.copy(alpha = 0.3f), 20f + 8f * sin(t * 60f), m + Offset(0f, 6f), style = Stroke(3f))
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
        val bob = if (t in 0.02f..0.22f) 0f else 3f * sin(t * 40f)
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

// -- MORE --

@Composable
internal fun MorePage(animate: Boolean) {
    val items = listOf(
        Triple(Icons.Pin, tr("Pin a version", "Version festhalten"),
            tr("Hold a mod where it is: updates skip it until you let go.", "Halte einen Mod, wo er ist: Updates überspringen ihn, bis du loslässt.")),
        Triple(Icons.Download, tr("CurseForge without a key", "CurseForge ohne Key"),
            tr("Download on curseforge.com like always; Visual Pakku picks the files up from your Downloads.",
                "Lade wie gewohnt auf curseforge.com herunter; Visual Pakku holt sich die Dateien aus deinen Downloads.")),
        Triple(Icons.GitBranch, tr("Versions and friends", "Versionen und Freunde"),
            tr("Save versions to GitHub and sync with friends. Reset to GitHub's state any time; nothing saved gets lost.",
                "Sichere Versionen auf GitHub und gleiche mit Freunden ab. Jederzeit auf den GitHub-Stand zurück; nichts Gesichertes geht verloren.")),
        Triple(Icons.Link2, tr("Dependency graph", "Abhängigkeits-Graph"),
            tr("See which mod pulls in which, and what breaks if you remove one.", "Sieh, welcher Mod welchen mitbringt, und was bricht, wenn du einen entfernst.")),
        Triple(Icons.RefreshCw, tr("Instance follows the pack", "Instanz folgt dem Pack"),
            tr("Optional: when the pack changes, the instance updates itself while the launcher is closed.",
                "Optional: Ändert sich das Pack, aktualisiert sich die Instanz selbst, solange der Launcher zu ist.")),
        Triple(Icons.Sparkles, tr("Source finder", "Quellen-Finder"),
            tr("Local jars are matched to their Modrinth or CurseForge project, so they get updates too.",
                "Lokale Jars werden ihrem Modrinth- oder CurseForge-Projekt zugeordnet und bekommen so auch Updates.")),
    )
    var shown by remember { mutableStateOf(if (animate) 0 else items.size) }
    LaunchedEffect(Unit) { while (shown < items.size) { frameDelay(110); shown++ } }
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StepTitle(tr("And a few more helpers", "Und noch ein paar Helfer"),
            tr("Small things that save a lot of clicking.", "Kleine Dinge, die viele Klicks sparen."))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items.chunked(3).forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEachIndexed { c, (icon, title, body) ->
                        Box(Modifier.weight(1f).fillMaxHeight()) { HelperCard(icon, title, body, visible = r * 3 + c < shown) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HelperCard(icon: ImageVector, title: String, body: String, visible: Boolean) {
    AnimatedVisibility(visible, enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 4 }) {
        Column(Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(AppTheme.extra.card).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(38.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center) { AppIcon(icon, MaterialTheme.colorScheme.primary, 20.dp) }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
        }
    }
}
