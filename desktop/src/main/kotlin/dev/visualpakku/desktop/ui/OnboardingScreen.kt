package dev.visualpakku.desktop.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.FoundAccount
import dev.visualpakku.desktop.state.InstanceImport
import dev.visualpakku.desktop.state.LoginState
import dev.visualpakku.desktop.state.OnboardingViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Pixel
import kotlin.math.max
import kotlin.math.min

/** One content width for every tour step, so they share a left edge. */
private val TourWidth = 940.dp

/** Waits [ms] on the frame clock (not wall time), so animations are deterministic and testable. */
private suspend fun frameDelay(ms: Long) {
    val start = withFrameNanos { it }
    while (withFrameNanos { it } - start < ms * 1_000_000) Unit
}

/**
 * First-run guide: opening animation, an animated tour, import of found launcher instances,
 * accounts (GitHub, CurseForge), and a finish screen. Full-window on the first start; can be
 * skipped any time and reopened from Settings. Enter continues, Esc goes back (on the intro: skip).
 */
@Composable
fun OnboardingScreen(
    vm: OnboardingViewModel,
    githubLogin: String?,
    githubSource: String?,
    loginState: LoginState,
    onDetectGitHub: () -> Unit,
    onUseExisting: (FoundAccount) -> Unit,
    onBrowserLogin: () -> Unit,
    onFinish: () -> Unit,
    /** For previews/tests. */
    initialStep: Int = 0,
    animate: Boolean = true,
    curseForgeSource: String? = null,
    onSaveCurseForgeKey: suspend (String) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    onLanguage: (dev.visualpakku.desktop.i18n.Language) -> Unit = {},
    onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit = {},
    window: java.awt.Frame? = null,
) {
    var step by remember { mutableStateOf(initialStep) }
    val running by vm.running.collectAsState()
    val last = 4
    LaunchedEffect(step) {
        if (step == 2) vm.discover()
        if (step == 3 && githubLogin == null && loginState == LoginState.Idle) onDetectGitHub()
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(step) { runCatching { focus.requestFocus() } }
    fun next() { if (step == 2 && running) return; if (step < last) step++ else onFinish() }
    fun back() { if (step == 0) onFinish() else step-- }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    androidx.compose.ui.input.key.Key.Enter -> { next(); true }
                    androidx.compose.ui.input.key.Key.Escape -> { back(); true }
                    else -> false
                }
            },
    ) {
        AnimatedContent(step, transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { s ->
            when (s) {
                0 -> Welcome(animate, onStart = { step = 1 }, onSkip = onFinish, onLanguage = onLanguage)
                else -> Column(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 28.dp)) {
                    TourHeader(s, last, onSkip = onFinish, onStep = { if (it < s) step = it })
                    Spacer(Modifier.height(24.dp))
                    Box(Modifier.weight(1f)) {
                        when (s) {
                            1 -> Features(animate)
                            2 -> Instances(vm, window, onOpenPack, animate)
                            3 -> AccountsStep(githubLogin, githubSource, loginState, onDetectGitHub, onUseExisting, onBrowserLogin, curseForgeSource, onSaveCurseForgeKey, onOpenUrl)
                            else -> DoneStep(vm, githubLogin, curseForgeSource, animate, onOpenPack, onFinish)
                        }
                    }
                    if (s < last) TourFooter(
                        onBack = { step = s - 1 },
                        next = tr("Continue", "Weiter"),
                        nextEnabled = !(s == 2 && running),
                        onNext = { step = s + 1 },
                    )
                }
            }
        }
    }
}

// -- 0. WELCOME --

@Composable
private fun Welcome(animate: Boolean, onStart: () -> Unit, onSkip: () -> Unit, onLanguage: (dev.visualpakku.desktop.i18n.Language) -> Unit = {}) {
    val build = remember { Animatable(if (animate) 0f else 1f) }
    var showTitle by remember { mutableStateOf(!animate) }
    var showRest by remember { mutableStateOf(!animate) }
    LaunchedEffect(Unit) {
        if (!animate) return@LaunchedEffect
        frameDelay(250)
        build.animateTo(1f, tween(1900, easing = LinearEasing))
        showTitle = true
        frameDelay(350)
        showRest = true
    }
    val glow = rememberInfiniteTransition()
    val pulse by glow.animateFloat(0.55f, 1f, infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse))

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // language right away, before reading anything
        Box(Modifier.align(Alignment.TopEnd).padding(24.dp)) {
            Segmented(dev.visualpakku.desktop.i18n.Language.entries, dev.visualpakku.desktop.i18n.I18n.language, { it.label }, { lang ->
                dev.visualpakku.desktop.i18n.I18n.language = lang; onLanguage(lang)
            }, color = { MaterialTheme.colorScheme.onSurface })
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                // soft light behind the block once it stands
                Canvas(Modifier.size(360.dp).alpha(min(1f, build.value * 1.4f - 0.4f).coerceAtLeast(0f) * pulse)) {
                    drawCircle(Brush.radialGradient(listOf(Color(0x557BC74D), Color.Transparent)), radius = size.minDimension / 2)
                }
                BlockBuild(build.value, 224.dp)
            }
            Spacer(Modifier.height(28.dp))
            // Text keeps its space from the start (only fades in), so the block never jumps.
            val titleIn by androidx.compose.animation.core.animateFloatAsState(if (showTitle) 1f else 0f, tween(500))
            val restIn by androidx.compose.animation.core.animateFloatAsState(if (showRest) 1f else 0f, tween(600))
            Text("Visual Pakku", fontFamily = Pixel, fontSize = 44.sp, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.graphicsLayer { alpha = titleIn; translationY = (1f - titleIn) * 24.dp.toPx() })
            Spacer(Modifier.height(10.dp))
            run {
                Column(Modifier.graphicsLayer { alpha = restIn }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Build, manage and share Minecraft modpacks.", "Minecraft-Modpacks bauen, verwalten und teilen."),
                        style = MaterialTheme.typography.titleMedium, color = AppTheme.extra.muted)
                    Spacer(Modifier.height(30.dp))
                    BlockButton(onClick = onStart, enabled = showRest) { IconLabel(Icons.ChevronRight, tr("Get started", "Los geht's")) }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onSkip, enabled = showRest) { Text(tr("Skip tour", "Tour überspringen"), color = AppTheme.extra.muted) }
                    Text(tr("Enter to continue · Esc to go back", "Enter: weiter · Esc: zurück"), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
                }
            }
        }
    }
}

/** The grass block assembles from falling pixels, bottom row first. [progress] 0..1. */
@Composable
private fun BlockBuild(progress: Float, size: Dp) {
    val order = remember {
        // bottom rows land first; a little jitter so it feels hand-placed
        val rnd = java.util.Random(11)
        AppLogo.rows.indices.flatMap { y -> AppLogo.rows[y].indices.filter { AppLogo.rows[y][it] != '.' }.map { x -> Triple(x, y, rnd.nextFloat()) } }
            .associate { (x, y, j) -> (x to y) to (((15 - y) * 0.052f) + j * 0.06f) }
    }
    val maxDelay = order.values.max()
    Canvas(Modifier.size(size)) {
        val px = kotlin.math.floor(this.size.width / 16f)
        val fall = this.size.height * 0.55f
        for ((pos, d) in order) {
            val (x, y) = pos
            val t = ((progress * (maxDelay + 0.28f) - d) / 0.28f).coerceIn(0f, 1f)
            if (t <= 0f) continue
            // ease-out with a tiny overshoot when the pixel lands
            val e = 1f - (1f - t) * (1f - t) * (1f - t)
            val bounce = if (t > 0.8f) kotlin.math.sin((t - 0.8f) / 0.2f * Math.PI.toFloat()) * px * 0.18f else 0f
            val yOff = -(1f - e) * fall - bounce
            val color = AppLogo.palette[AppLogo.rows[y][x]] ?: continue
            drawRect(color.copy(alpha = min(1f, t * 2.5f)), Offset(x * px, y * px + yOff), Size(px, px))
        }
    }
}

// -- shared chrome --

@Composable
private fun TourHeader(step: Int, last: Int, onSkip: () -> Unit, onStep: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogoIcon(28.dp)
            Spacer(Modifier.width(10.dp))
            Text("Visual Pakku", fontFamily = Pixel, fontSize = 20.sp)
            Spacer(Modifier.weight(1f))
            Stepper(listOf(tr("What it does", "Was es kann"), tr("Instances", "Instanzen"), tr("Accounts", "Konten"), tr("Done", "Fertig")),
                step - 1, onStep = { onStep(it + 1) })
            Spacer(Modifier.width(16.dp))
            if (step < last) TextButton(onClick = onSkip) { Text(tr("Skip tour", "Tour überspringen")) }
        }
        // overall progress, eases between steps
        val p by androidx.compose.animation.core.animateFloatAsState(step / last.toFloat(), tween(450))
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
            Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
    }
}



@Composable
private fun TourFooter(onBack: () -> Unit, next: String, nextEnabled: Boolean, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BackLink(tr("Back", "Zurück"), onBack)
        Spacer(Modifier.weight(1f))
        BlockButton(onClick = onNext, enabled = nextEnabled) { IconLabel(Icons.ChevronRight, next) }
    }
}

@Composable
private fun StepTitle(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(body, color = AppTheme.extra.muted)
    }
}

// -- 1. FEATURES --

private data class Feature(val icon: ImageVector, val title: String, val body: String, val demo: (@Composable () -> Unit)? = null)

@Composable
private fun Features(animate: Boolean) {
    val features = listOf(
        Feature(Icons.FolderInput, tr("Import from anywhere", "Von überall importieren"),
            tr("Prism, CurseForge, Modrinth App and GDLauncher instances, .mrpack and CurseForge files, or search modpacks.",
                "Instanzen aus Prism, CurseForge, Modrinth App und GDLauncher, .mrpack- und CurseForge-Dateien oder Modpacks suchen."),
            demo = { ImportDemo(animate) }),
        Feature(Icons.Pickaxe, tr("Change manager", "Änderungs-Manager"),
            tr("Collect changes first, see the exact diff, then apply them in one go with live progress.",
                "Erst Änderungen sammeln, den genauen Diff sehen, dann alles auf einmal anwenden mit Live-Fortschritt."),
            demo = { MiniDiff(animate) }),
        Feature(Icons.TriangleAlert, tr("Problems caught early", "Probleme früh erkannt"),
            tr("Missing dependencies, side conflicts and duplicates are shown before you apply anything.",
                "Fehlende Abhängigkeiten, Seiten-Konflikte und Duplikate siehst du, bevor du etwas anwendest."),
            demo = { ProblemsDemo(animate) }),
        Feature(Icons.Monitor, tr("Export to your launcher", "In deinen Launcher exportieren"),
            tr("Into Prism, CurseForge, Modrinth App or GDLauncher, or as .mrpack, CurseForge zip or server pack.",
                "Nach Prism, CurseForge, Modrinth App oder GDLauncher, oder als .mrpack, CurseForge-Zip oder Server-Pack."),
            demo = { ExportDemo(animate) }),
        Feature(Icons.GitBranch, tr("Git built in", "Git eingebaut"),
            tr("Every pack has a history. Branches, pull and push to GitHub, and share it with friends.",
                "Jedes Pack hat eine Historie. Branches, Pull und Push zu GitHub, und mit Freunden teilen."),
            demo = { GitDemo(animate) }),
    )
    var shown by remember { mutableStateOf(if (animate) 0 else features.size) }
    LaunchedEffect(Unit) { while (shown < features.size) { frameDelay(110); shown++ } }

    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StepTitle(tr("What Visual Pakku does for you", "Was Visual Pakku für dich tut"),
            tr("A visual home for your Pakku modpacks. Everything stays plain files you can put in git.",
                "Ein visuelles Zuhause für deine Pakku-Modpacks. Alles bleibt in normalen Dateien, die du in git ablegen kannst."))
        // rows of two with equal heights, so the grid ends on one line
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            features.chunked(3).forEachIndexed { r, group ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    group.forEachIndexed { c, f -> Box(Modifier.weight(1f).fillMaxHeight()) { FeatureCard(f, visible = r * 3 + c < shown) } }
                    repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun FeatureCard(f: Feature, visible: Boolean) {
    val extra = AppTheme.extra
    AnimatedVisibility(visible, enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 4 }) {
        Column(
            Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(extra.card).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(38.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center) { AppIcon(f.icon, MaterialTheme.colorScheme.primary, 20.dp) }
                Text(f.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(f.body, style = MaterialTheme.typography.bodyMedium, color = extra.muted)
            f.demo?.invoke()
        }
    }
}

/** A tiny diff that types itself, to show what reviewing changes looks like. */
@Composable
private fun MiniDiff(animate: Boolean) {
    val lines = listOf(
        Triple("-", "sodium-fabric-0.5.11.jar", MaterialTheme.colorScheme.error),
        Triple("+", "sodium-fabric-0.6.0.jar", MaterialTheme.colorScheme.primary),
        Triple("+", "indium-1.0.36.jar  (dependency)", MaterialTheme.colorScheme.primary),
    )
    var n by remember { mutableStateOf(if (animate) 0 else lines.size) }
    LaunchedEffect(Unit) { frameDelay(500); while (n < lines.size) { frameDelay(420); n++ } }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.background).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        lines.take(n).forEach { (sign, text, color) ->
            Row(Modifier.fillMaxWidth().background(color.copy(alpha = 0.10f)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(sign, style = MaterialTheme.typography.bodySmall, fontFamily = Pixel, color = color, modifier = Modifier.width(16.dp))
                Text(text, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
        if (n < lines.size) Text("▍", color = AppTheme.extra.subtle, style = MaterialTheme.typography.bodySmall)
    }
}

/** A looping 0..1 phase on the frame clock; fixed at [still] when not animating. */
@Composable
private fun loop(animate: Boolean, ms: Int, still: Float = 1f): Float {
    if (!animate) return still
    val t = rememberInfiniteTransition()
    val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Restart))
    return v
}

@Composable
private fun DemoFrame(content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.fillMaxWidth().height(64.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.background).padding(10.dp), content = content)

/** Files fly into a pack. */
@Composable
private fun ImportDemo(animate: Boolean) {
    val t = loop(animate, 2600, 0.99f)
    val green = MaterialTheme.colorScheme.primary; val muted = AppTheme.extra.muted
    DemoFrame {
        Canvas(Modifier.fillMaxSize()) {
            val box = Size(size.height * 0.9f, size.height * 0.9f)
            val bx = size.width - box.width - 4f; val by = (size.height - box.height) / 2
            drawRect(green.copy(alpha = 0.18f), Offset(bx, by), box); drawRect(green, Offset(bx, by), Size(box.width, 3f))
            repeat(3) { i ->
                val p = ((t * 1.4f - i * 0.22f).coerceIn(0f, 1f))
                val e = 1f - (1f - p) * (1f - p)
                val x = 8f + e * (bx + box.width / 2 - 8f - 10f); val y = size.height / 2 - 10f + kotlin.math.sin(p * Math.PI.toFloat()) * -14f + (i - 1) * 6f * (1 - e)
                drawRect((if (p >= 1f) green else muted).copy(alpha = if (p >= 1f) 0.9f else 1f), Offset(x, y), Size(16f, 20f))
            }
        }
    }
}

/** A problem turns into a fix. */
@Composable
private fun ProblemsDemo(animate: Boolean) {
    val t = loop(animate, 3000, 0.9f)
    val fixed = t > 0.55f
    DemoFrame {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(if (fixed) Icons.CircleCheck else Icons.TriangleAlert, if (fixed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, 16.dp)
            Text(if (fixed) tr("Fabric API added", "Fabric API hinzugefügt") else tr("Sodium needs Fabric API", "Sodium braucht Fabric API"),
                style = MaterialTheme.typography.bodySmall, color = if (fixed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            if (!fixed) Pill(tr("Fix", "Beheben"), MaterialTheme.colorScheme.primary, filled = true)
        }
    }
}

/** A progress bar runs into a launcher. */
@Composable
private fun ExportDemo(animate: Boolean) {
    val t = loop(animate, 2400, 1f)
    val green = MaterialTheme.colorScheme.primary
    DemoFrame {
        Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.Monitor, AppTheme.extra.muted, 14.dp)
                Text(if (t >= 0.98f) tr("Prism · ready to play", "Prism · spielbereit") else tr("Exporting to Prism …", "Exportiere nach Prism …"),
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                Box(Modifier.fillMaxWidth(min(1f, t * 1.15f)).fillMaxHeight().background(green))
            }
        }
    }
}

/** Commits appear on a branch. */
@Composable
private fun GitDemo(animate: Boolean) {
    val t = loop(animate, 3200, 0.99f)
    val green = MaterialTheme.colorScheme.primary; val line = AppTheme.extra.muted
    DemoFrame {
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height / 2; val n = 6; val gap = (size.width - 20f) / (n - 1)
            val shown = (t * (n + 1)).toInt().coerceAtMost(n)
            if (shown > 1) drawRect(line, Offset(10f, y - 1f), Size(gap * (shown - 1), 2f))
            repeat(shown) { i -> drawCircle(if (i == shown - 1) green else line, 6f, Offset(10f + i * gap, y)) }
        }
    }
}

// -- 2. INSTANCES --

@Composable
private fun Instances(vm: OnboardingViewModel, window: java.awt.Frame?, onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit, animate: Boolean = true) {
    val extra = AppTheme.extra
    val instances by vm.instances.collectAsState()
    val selected by vm.selected.collectAsState()
    val progress by vm.progress.collectAsState()
    val running by vm.running.collectAsState()
    val stats by vm.stats.collectAsState()
    val packDir by vm.packDir.collectAsState()
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StepTitle(tr("Bring in your instances", "Hol deine Instanzen rein"),
            tr("Each one becomes a Visual Pakku pack. Mods are matched on Modrinth, everything else stays a local file, configs come along. Your launchers aren't changed.",
                "Jede wird ein Visual-Pakku-Pack. Mods werden auf Modrinth erkannt, der Rest bleibt eine lokale Datei, Configs kommen mit. Deine Launcher bleiben unverändert."))
        // where new packs go
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.FolderOpen, extra.muted, 16.dp)
            Text(tr("New packs go to", "Neue Packs landen in"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Text(packDir.toString(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TextButton(onClick = { FolderPicker.pick(tr("Folder for your packs", "Ordner für deine Packs"), window, packDir)?.let(vm::setPackDir) }, enabled = !running) {
                Text(tr("Change …", "Ändern …"))
            }
        }
        val list = instances
        var scanning by remember { mutableStateOf(animate && !vm.scanShown) }
        // rows slide in one after another once the scan is done
        val reveal = remember { Animatable(if (scanning) 0f else 1f) }
        LaunchedEffect(scanning, list) { if (!scanning && list != null) reveal.animateTo(1f, tween(120 * (list.size + 2), easing = LinearEasing)) }
        when {
            scanning || list == null -> LauncherScan(list, animate) { vm.scanShown = true; scanning = false }
            list.isEmpty() -> Text(tr("No launcher instances found. You can import or create packs any time from the home page.",
                "Keine Launcher-Instanzen gefunden. Packs kannst du jederzeit auf der Startseite importieren oder erstellen."), color = extra.muted)
            else -> {
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val selectable = list.filter { it.root !in progress }
                    Checkbox(selectable.isNotEmpty() && selectable.all { it.root in selected }, { vm.selectAll(it) }, enabled = !running && selectable.isNotEmpty())
                    Text(trn(list.size, "1 instance found", "${list.size} instances found", "1 Instanz gefunden", "${list.size} Instanzen gefunden"),
                        color = extra.muted, modifier = Modifier.weight(1f))
                    BlockButton(onClick = vm::importSelected, enabled = selected.isNotEmpty() && !running) {
                        IconLabel(Icons.FolderInput, if (selected.isEmpty()) tr("Import selected", "Auswahl importieren")
                            else trn(selected.size, "Import 1 pack", "Import ${selected.size} packs", "1 Pack importieren", "${selected.size} Packs importieren"))
                    }
                }
                // overall progress while importing
                if (progress.isNotEmpty()) {
                    val finished = progress.values.count { it is InstanceImport.Done || it is InstanceImport.Failed }
                    val frac by androidx.compose.animation.core.animateFloatAsState(finished / progress.size.toFloat(), tween(400))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                        }
                        Text(if (running) tr("$finished of ${progress.size}", "$finished von ${progress.size}")
                            else trn(progress.values.count { it is InstanceImport.Done }, "1 pack imported", "${progress.values.count { it is InstanceImport.Done }} packs imported",
                                "1 Pack importiert", "${progress.values.count { it is InstanceImport.Done }} Packs importiert"),
                            style = MaterialTheme.typography.bodySmall, color = if (running) extra.muted else MaterialTheme.colorScheme.primary)
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(list, key = { it.root.toString() }) { inst ->
                        val state = progress[inst.root]
                        val st = stats[inst.root]
                        val index = list.indexOf(inst)
                        val shown = ((reveal.value * (list.size + 2)) - index).coerceIn(0f, 1f)
                        Row(
                            Modifier.fillMaxWidth().graphicsLayer { alpha = shown; translationY = (1f - shown) * 18.dp.toPx() }
                                .clip(MaterialTheme.shapes.medium).background(extra.card)
                                .clickable(enabled = state == null && !running) { vm.toggle(inst) }.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(inst.root in selected || state is InstanceImport.Done, { vm.toggle(inst) }, enabled = state == null && !running)
                            LocalImageIcon(inst.iconPath, inst.name, 36.dp, 8.dp)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(inst.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    if (state == null && vm.alreadyImported(inst)) WithTooltip(tr("You already have a pack with this name", "Es gibt schon ein Pack mit diesem Namen")) {
                                        Pill(tr("already a pack", "schon ein Pack"), extra.muted)
                                    }
                                }
                                Text(listOfNotNull(
                                    inst.mcVersion?.let { "Minecraft $it" }, inst.loader?.let(::loaderName),
                                    st?.let { trn(it.mods, "1 mod", "${it.mods} mods", "1 Mod", "${it.mods} Mods") },
                                    st?.takeIf { it.bytes > 0 }?.let { if (it.bytes < 1_048_576) "< 1 MB" else "%.0f MB".format(it.bytes / 1_048_576.0) },
                                ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                            }
                            Box(Modifier.width(130.dp)) { LauncherChip(inst.launcher) }
                            if (progress.isNotEmpty()) Box(Modifier.width(190.dp), contentAlignment = Alignment.CenterEnd) { ImportStatus(state, onOpenPack) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportStatus(state: InstanceImport?, onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit) {
    val extra = AppTheme.extra
    when (state) {
        null -> Unit
        InstanceImport.Waiting -> Text(tr("Waiting …", "Wartet …"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        is InstanceImport.Working -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Text(state.label, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        is InstanceImport.Done -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
            Text(tr("${state.recognized} mods", "${state.recognized} Mods"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = { onOpenPack(state.pack) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(24.dp)) {
                Text(tr("Open", "Öffnen"), style = MaterialTheme.typography.labelMedium)
            }
        }
        is InstanceImport.Failed -> WithTooltip(state.message) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.CircleX, MaterialTheme.colorScheme.error, 14.dp)
                Text(tr("Failed", "Fehlgeschlagen"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * "Searching your launchers": one launcher after another gets a spinner, then its real count.
 * Staged on the frame clock so it reads as a scan even when the lookup itself takes milliseconds.
 */
@Composable
private fun LauncherScan(found: List<dev.visualpakku.core.instances.GameInstance>?, animate: Boolean, onDone: () -> Unit) {
    val extra = AppTheme.extra
    val launchers = listOf(
        dev.visualpakku.core.instances.LauncherKind.PRISM, dev.visualpakku.core.instances.LauncherKind.CURSEFORGE,
        dev.visualpakku.core.instances.LauncherKind.MODRINTH_APP, dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER,
    )
    val control = LocalLaunchers.current
    var checked by remember { mutableStateOf(if (animate) 0 else launchers.size) }
    LaunchedEffect(found) {
        if (found == null) return@LaunchedEffect
        while (checked < launchers.size) { frameDelay(380); checked++ }
        frameDelay(450)
        onDone()
    }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tr("Searching your launchers …", "Durchsuche deine Launcher …"), style = MaterialTheme.typography.titleMedium)
        launchers.forEachIndexed { i, kind ->
            val done = found != null && i < checked
            val active = !done && (i == checked || found == null && i == 0)
            val count = found?.count { it.launcher == kind } ?: 0
            val installed = control?.let { it.executable(kind) != null }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.graphicsLayer { alpha = if (done || active) 1f else 0.45f }) {
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    when {
                        done -> AppIcon(if (count > 0) Icons.CircleCheck else Icons.X, if (count > 0) MaterialTheme.colorScheme.primary else extra.subtle, 16.dp)
                        active -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        else -> Box(Modifier.size(6.dp).clip(CircleShape).background(extra.subtle))
                    }
                }
                Box(Modifier.size(8.dp).clip(CircleShape).background(launcherColor(kind)))
                Text(kind.displayName, modifier = Modifier.width(150.dp))
                Text(
                    when {
                        !done -> if (active) tr("looking …", "suche …") else ""
                        count > 0 -> trn(count, "1 instance", "$count instances", "1 Instanz", "$count Instanzen")
                        installed == false -> tr("not installed", "nicht installiert")
                        else -> tr("no instances", "keine Instanzen")
                    },
                    style = MaterialTheme.typography.bodySmall, color = if (done && count > 0) MaterialTheme.colorScheme.primary else extra.muted,
                )
            }
        }
    }
}

// -- 3. ACCOUNTS --

@Composable
private fun AccountsStep(
    login: String?, source: String?, loginState: LoginState,
    onDetect: () -> Unit, onUse: (FoundAccount) -> Unit, onBrowser: () -> Unit,
    curseForgeSource: String?, onSaveKey: suspend (String) -> Unit, onOpenUrl: (String) -> Unit,
) {
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        StepTitle(tr("Connect your accounts", "Verbinde deine Konten"),
            tr("Both are optional and can be changed any time in Settings.", "Beides ist optional und jederzeit in den Einstellungen änderbar."))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AccountCard(PixelIcons.GitHub, "GitHub",
                tr("Back up packs with full history, share them, work on them together.", "Packs mit Historie sichern, teilen und gemeinsam bearbeiten."),
                done = login?.let { tr("Connected as @$it", "Verbunden als @$it") + (source?.let { s -> tr(" via $s", " über $s") } ?: "") }) {
                when (loginState) {
                    is LoginState.Choosing -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { ChooseLogin(loginState, onUse, onBrowser, onDetect) }
                    LoginState.Idle -> BlockButton(onClick = onDetect) { IconLabel(Icons.Search, tr("Look for a login", "Nach Anmeldung suchen")) }
                    else -> Text(tr("Finish signing in in the dialog …", "Anmeldung im Dialog abschließen …"), color = AppTheme.extra.muted)
                }
            }
            AccountCard(PixelIcons.CurseForge, "CurseForge",
                tr("Search and add CurseForge mods and modpacks too. Without a key, Visual Pakku uses Modrinth.",
                    "Auch CurseForge-Mods und -Modpacks suchen und hinzufügen. Ohne Key nutzt Visual Pakku Modrinth."),
                done = curseForgeSource?.let { tr("Key set ($it)", "Key gesetzt ($it)") }) {
                KeyInput(onSaveKey, onOpenUrl)
            }
        }
    }
}

@Composable
private fun RowScope.AccountCard(icon: PixelArt, title: String, body: String, done: String?, action: @Composable () -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).background(extra.card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PixelSlot(48.dp) { PixelIcon(icon, 32.dp, color = MaterialTheme.colorScheme.onSurface) }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (done != null) AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 20.dp)
        }
        Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (done != null) Text(done, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) else action()
    }
}

@Composable
private fun KeyInput(onSave: suspend (String) -> Unit, onOpenUrl: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput(key, { key = it; error = null }, Modifier.weight(1f), placeholder = tr("Paste API key", "API-Key einfügen"), secret = true)
            BlockButton(enabled = key.isNotBlank() && !checking, onClick = {
                checking = true
                scope.launch { val problem = dev.visualpakku.core.config.CurseForgeKey.verify(key); if (problem == null) onSave(key.trim()) else error = problem; checking = false }
            }) { if (checking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) else Text(tr("Check & save", "Prüfen & speichern")) }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        TextButton(onClick = { onOpenUrl(dev.visualpakku.core.config.CurseForgeKey.CONSOLE_URL) }, contentPadding = PaddingValues(0.dp)) {
            IconLabel(Icons.ExternalLink, tr("Where do I get a key?", "Wo bekomme ich einen Key?"))
        }
    }
}

// -- 4. DONE --

@Composable
private fun DoneStep(
    vm: OnboardingViewModel, githubLogin: String?, curseForgeSource: String?, animate: Boolean,
    onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit, onFinish: () -> Unit,
) {
    val extra = AppTheme.extra
    val progress by vm.progress.collectAsState()
    val imported = progress.values.filterIsInstance<InstanceImport.Done>()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Celebration(animate, Modifier.matchParentSize())
        Column(Modifier.widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppLogoIcon(96.dp)
            Text(tr("You're all set", "Alles bereit"), fontFamily = Pixel, fontSize = 32.sp)
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CheckLine(imported.isNotEmpty(), if (imported.isNotEmpty()) trn(imported.size, "1 pack imported", "${imported.size} packs imported", "1 Pack importiert", "${imported.size} Packs importiert")
                    else tr("No instances imported (you can do it any time)", "Keine Instanzen importiert (geht jederzeit)"))
                CheckLine(githubLogin != null, githubLogin?.let { tr("GitHub connected as @$it", "GitHub verbunden als @$it") } ?: tr("GitHub not connected", "GitHub nicht verbunden"))
                CheckLine(curseForgeSource != null, if (curseForgeSource != null) tr("CurseForge key set", "CurseForge-Key gesetzt") else tr("CurseForge: Modrinth only for now", "CurseForge: vorerst nur Modrinth"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BlockButton(variant = if (imported.isEmpty()) BlockVariant.Primary else BlockVariant.Secondary, onClick = onFinish) {
                    IconLabel(Icons.House, tr("Go to my packs", "Zu meinen Packs"))
                }
                imported.firstOrNull()?.let { first ->
                    BlockButton(onClick = { onFinish(); onOpenPack(first.pack) }) {
                        IconLabel(Icons.ChevronRight, tr("Open ${first.name}", "${first.name} öffnen"))
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppIcon(if (ok) Icons.CircleCheck else Icons.Clock, if (ok) MaterialTheme.colorScheme.primary else AppTheme.extra.subtle, 16.dp)
        Text(text, color = if (ok) MaterialTheme.colorScheme.onSurface else AppTheme.extra.muted)
    }
}

/** Grass and dirt pixels burst out once and fall with gravity. */
@Composable
private fun Celebration(animate: Boolean, modifier: Modifier) {
    val t = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) { if (animate) t.animateTo(1f, tween(2200, easing = LinearEasing)) }
    val bits = remember {
        val rnd = java.util.Random(7)
        val colors = AppLogo.palette.values.toList()
        List(70) { Triple(rnd.nextFloat() * 2f * Math.PI.toFloat(), 0.45f + rnd.nextFloat() * 0.8f, colors[rnd.nextInt(colors.size)]) }
    }
    if (t.value >= 1f) return
    Canvas(modifier) {
        val cx = size.width / 2; val cy = size.height * 0.32f
        val p = t.value
        for ((angle, speed, color) in bits) {
            val d = speed * p * size.minDimension * 0.55f
            val x = cx + kotlin.math.cos(angle) * d
            val y = cy + kotlin.math.sin(angle) * d + 900f * p * p   // gravity
            drawRect(color.copy(alpha = (1f - p).coerceIn(0f, 1f)), Offset(x, y), Size(10f, 10f))
        }
    }
}

private fun loaderName(id: String) = when (id.lowercase()) {
    "neoforge" -> "NeoForge"
    "fabric" -> "Fabric"
    "forge" -> "Forge"
    "quilt" -> "Quilt"
    else -> id.replaceFirstChar { it.uppercase() }
}
