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
internal val TourWidth = 940.dp

// The tour's pages, in order (0 is the welcome screen without header).
internal const val FEATURES = 1
internal const val LAUNCHERS = 2
internal const val UPDATES = 3
internal const val MORE = 4
internal const val INSTANCES = 5
internal const val ACCOUNTS = 6
internal const val DONE = 7

/** Waits [ms] on the frame clock (not wall time), so animations are deterministic and testable. */
internal suspend fun frameDelay(ms: Long) {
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
    val last = DONE
    LaunchedEffect(step) {
        if (step == INSTANCES) vm.discover()
        if (step == ACCOUNTS && githubLogin == null && loginState == LoginState.Idle) onDetectGitHub()
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(step) { runCatching { focus.requestFocus() } }
    fun next() { if (step == INSTANCES && running) return; if (step < last) step++ else onFinish() }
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
                            FEATURES -> Features(animate)
                            LAUNCHERS -> LaunchersPage(animate)
                            UPDATES -> UpdatesPage(animate)
                            MORE -> MorePage(animate)
                            INSTANCES -> Instances(vm, window, onOpenPack, animate)
                            ACCOUNTS -> AccountsStep(githubLogin, githubSource, loginState, onDetectGitHub, onUseExisting, onBrowserLogin, curseForgeSource, onSaveCurseForgeKey, onOpenUrl)
                            else -> DoneStep(vm, githubLogin, curseForgeSource, animate, onOpenPack, onFinish)
                        }
                    }
                    if (s < last) TourFooter(
                        onBack = { step = s - 1 },
                        next = tr("Continue", "Weiter"),
                        nextEnabled = !(s == INSTANCES && running),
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
            Stepper(listOf(tr("Overview", "Überblick"), tr("Launchers", "Launcher"), tr("Updates", "Updates"), tr("More", "Mehr"),
                tr("Instances", "Instanzen"), tr("Accounts", "Konten"), tr("Done", "Fertig")),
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
    WizardFooter(onBack) {
        BlockButton(onClick = onNext, enabled = nextEnabled) { IconLabel(Icons.ChevronRight, next) }
    }
}

@Composable
internal fun StepTitle(title: String, body: String) {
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
        Feature(Icons.Pickaxe, tr("Plan, review, apply", "Planen, prüfen, anwenden"),
            tr("Plan changes, see what they do, then apply them in one go.",
                "Änderungen planen, sehen was sie bewirken, dann alles auf einmal anwenden."),
            demo = { MiniDiff(animate) }),
        Feature(Icons.TriangleAlert, tr("Problems caught early", "Probleme früh erkannt"),
            tr("Missing dependencies, side conflicts and duplicates are shown before you apply anything.",
                "Fehlende Abhängigkeiten, Seiten-Konflikte und Duplikate siehst du, bevor du etwas anwendest."),
            demo = { ProblemsDemo(animate) }),
        Feature(Icons.Monitor, tr("Plays in your launcher", "Spielt in deinem Launcher"),
            tr("Each pack is linked to an instance in Prism, CurseForge, Modrinth App or GDLauncher and keeps it up to date.",
                "Jedes Pack ist mit einer Instanz in Prism, CurseForge, Modrinth App oder GDLauncher verknüpft und hält sie aktuell."),
            demo = { ExportDemo(animate) }),
        Feature(Icons.GitBranch, tr("Versions and sharing", "Versionen und Teilen"),
            tr("Save versions, put the pack online on GitHub and play it with friends.",
                "Versionen sichern, das Pack auf GitHub online stellen und mit Freunden spielen."),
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
internal fun loop(animate: Boolean, ms: Int, still: Float = 1f): Float {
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
 * "Searching your launchers": the launchers' app icons orbit, then spiral one after another into a
 * black hole; each one's real result appears as it's absorbed. Paced on the frame clock; waits for
 * the (fast) lookup before pulling them in.
 */
@Composable
private fun LauncherScan(found: List<dev.visualpakku.core.instances.GameInstance>?, animate: Boolean, onDone: () -> Unit) {
    val extra = AppTheme.extra
    val control = LocalLaunchers.current
    val all = listOf(
        dev.visualpakku.core.instances.LauncherKind.PRISM, dev.visualpakku.core.instances.LauncherKind.CURSEFORGE,
        dev.visualpakku.core.instances.LauncherKind.MODRINTH_APP, dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER,
    )
    // installed launchers (plus any that has instances); in previews/tests all of them
    val launchers = remember(found) {
        all.filter { k -> control == null || control.executable(k) != null || found.orEmpty().any { it.launcher == k } }.ifEmpty { all }
    }
    val icons = remember(launchers) { launchers.associateWith { k -> control?.let { LauncherIcons.of(it, k) } } }
    val tileColors = launchers.associateWith { launcherColor(it) }
    val pull = remember { Animatable(if (animate) 0f else 1f) }
    val pop = remember { Animatable(0f) }
    LaunchedEffect(found) {
        if (found == null) return@LaunchedEffect
        frameDelay(500)
        pull.animateTo(1f, tween(650 * launchers.size + 500, easing = LinearEasing))
        pop.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        onDone()
    }
    val spin = rememberInfiniteTransition()
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart))
    val disk = listOf(Color(0xFF7BC74D), Color(0xFF5FD8DA), Color(0xFFF2C53D), Color(0xFF4A872D))
    val per = 1f / launchers.size

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Searching your launchers …", "Durchsuche deine Launcher …"), style = MaterialTheme.typography.titleMedium, color = extra.muted)
        Canvas(Modifier.fillMaxWidth().height(300.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val core = 34.dp.toPx() * (1f + pop.value * 0.4f)
            val ring = 92.dp.toPx()
            // soft outer glow
            drawCircle(Brush.radialGradient(listOf(Color(0x335FD8DA), Color.Transparent), c, ring * 1.9f), ring * 1.9f, c)
            // accretion disk: pixel blocks on rotating rings, denser and brighter towards the core
            for (r in 0 until 5) {
                val radius = core + 10.dp.toPx() + r * 11.dp.toPx()
                val count = 22 + r * 6
                val speed = 1.8f - r * 0.25f
                for (k in 0 until count) {
                    val a = Math.toRadians((angle * speed + k * 360f / count + r * 7).toDouble())
                    val wobble = kotlin.math.sin((k * 1.7f + r).toDouble()).toFloat() * 3.dp.toPx()
                    val p = Offset(c.x + kotlin.math.cos(a).toFloat() * (radius + wobble), c.y + kotlin.math.sin(a).toFloat() * (radius + wobble) * 0.42f)
                    val px = (5 - r) * 0.9f + 2.5f
                    drawRect(disk[(k + r) % disk.size].copy(alpha = (0.75f - r * 0.13f) * (1f - pop.value)), Offset(p.x - px / 2, p.y - px / 2), Size(px, px))
                }
            }
            // the hole itself, with a bright rim
            drawCircle(Color(0xFF05050A), core, c)
            drawCircle(Color(0xFF7BC74D).copy(alpha = 0.55f + 0.45f * pop.value), core, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            // the launchers: orbiting, then spiralling in one after another
            launchers.forEachIndexed { i, kind ->
                val local = ((pull.value - i * per * 0.85f) / (per * 1.6f)).coerceIn(0f, 1f)
                if (local >= 1f) return@forEachIndexed
                val e = local * local
                val start = Math.toRadians((angle * 0.6f + i * 360f / launchers.size).toDouble())
                val a = start + local * Math.PI * 2.4
                val r = ring * 1.55f * (1f - e) + core * 0.4f * e
                val sizePx = 44.dp.toPx() * (1f - 0.85f * e)
                val p = Offset(c.x + kotlin.math.cos(a).toFloat() * r, c.y + kotlin.math.sin(a).toFloat() * r * 0.55f)
                val alpha = 1f - kotlin.math.max(0f, (local - 0.75f) / 0.25f)
                val img = icons[kind]
                if (img != null) drawImage(img, srcSize = androidx.compose.ui.unit.IntSize(img.width, img.height),
                    dstOffset = androidx.compose.ui.unit.IntOffset((p.x - sizePx / 2).toInt(), (p.y - sizePx / 2).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(sizePx.toInt(), sizePx.toInt()), alpha = alpha)
                else drawRoundRect(tileColors.getValue(kind).copy(alpha = alpha), Offset(p.x - sizePx / 2, p.y - sizePx / 2), Size(sizePx, sizePx),
                    androidx.compose.ui.geometry.CornerRadius(sizePx * 0.22f))
            }
        }
        // results appear as each launcher is absorbed
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            launchers.forEachIndexed { i, kind ->
                val absorbed = found != null && pull.value >= i * per * 0.85f + per * 1.6f * 0.95f
                val count = found.orEmpty().count { it.launcher == kind }
                Column(Modifier.graphicsLayer { alpha = if (absorbed) 1f else 0.35f }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(kind.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (!absorbed) "…" else if (count > 0) trn(count, "1 instance", "$count instances", "1 Instanz", "$count Instanzen") else tr("none", "keine"),
                        style = MaterialTheme.typography.labelSmall, color = if (absorbed && count > 0) MaterialTheme.colorScheme.primary else extra.subtle)
                }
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
        AccountLinks(githubConnected = login != null, curseForgeConnected = curseForgeSource != null)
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

/**
 * Visual Pakku in the middle, GitHub left, CurseForge right. A faint dotted link while not connected;
 * once connected, green pixels stream along it and the service lights up with a small burst.
 */
@Composable
private fun AccountLinks(githubConnected: Boolean, curseForgeConnected: Boolean) {
    val t = rememberInfiniteTransition()
    val flow by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart))
    val bob by t.animateFloat(-1f, 1f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse))
    // burst when a connection appears while the step is open
    val ghBurst = remember { Animatable(1f) }
    val cfBurst = remember { Animatable(1f) }
    var ghWas by remember { mutableStateOf(githubConnected) }
    var cfWas by remember { mutableStateOf(curseForgeConnected) }
    LaunchedEffect(githubConnected) { if (githubConnected && !ghWas) { ghBurst.snapTo(0f); ghBurst.animateTo(1f, tween(900)) }; ghWas = githubConnected }
    LaunchedEffect(curseForgeConnected) { if (curseForgeConnected && !cfWas) { cfBurst.snapTo(0f); cfBurst.animateTo(1f, tween(900)) }; cfWas = curseForgeConnected }
    val green = MaterialTheme.colorScheme.primary
    val dim = AppTheme.extra.subtle
    val on = MaterialTheme.colorScheme.onSurface
    val bits = remember { val r = java.util.Random(3); List(18) { r.nextFloat() * 6.283f to (0.5f + r.nextFloat()) } }

    Canvas(Modifier.fillMaxWidth().height(130.dp)) {
        val cy = size.height / 2
        val logo = 64.dp.toPx(); val side = 48.dp.toPx()
        val center = Offset(size.width / 2, cy + bob * 4.dp.toPx())
        val left = Offset(size.width * 0.22f, cy - bob * 3.dp.toPx())
        val right = Offset(size.width * 0.78f, cy - bob * 3.dp.toPx())
        fun link(to: Offset, connected: Boolean, reverse: Boolean) {
            val from = center
            val steps = 22
            for (k in 0..steps) {
                val f = k / steps.toFloat()
                val x = from.x + (to.x - from.x) * f; val y = from.y + (to.y - from.y) * f
                if (from.x == x && from.y == y) continue
                val near = kotlin.math.abs(f - 0.5f) < 0.48f
                if (!near) continue
                if (connected) {
                    // a few bright packets travelling outwards
                    val phase = ((f - flow) % 0.25f + 0.25f) % 0.25f
                    val a = if (phase < 0.06f) 1f else 0.25f
                    drawRect(green.copy(alpha = a), Offset(x - 3f, y - 3f), Size(6f, 6f))
                } else if (k % 2 == 0) drawRect(dim.copy(alpha = 0.5f), Offset(x - 2f, y - 2f), Size(4f, 4f))
            }
        }
        link(left, githubConnected, true)
        link(right, curseForgeConnected, false)
        // service logos, glowing when connected
        fun service(art: PixelArt, at: Offset, connected: Boolean, burst: Float) {
            if (connected) drawCircle(Brush.radialGradient(listOf(green.copy(alpha = 0.28f), Color.Transparent), at, side * 1.1f), side * 1.1f, at)
            drawPixelArt(art, Offset(at.x - side / 2, at.y - side / 2), side, if (connected) on else dim)
            if (burst < 1f) for ((ang, sp) in bits) {
                val d = sp * burst * side * 1.4f
                drawRect(green.copy(alpha = 1f - burst), Offset(at.x + kotlin.math.cos(ang) * d - 3f, at.y + kotlin.math.sin(ang) * d - 3f), Size(6f, 6f))
            }
        }
        service(PixelIcons.GitHub, left, githubConnected, ghBurst.value)
        service(PixelIcons.CurseForge, right, curseForgeConnected, cfBurst.value)
        drawCircle(Brush.radialGradient(listOf(Color(0x447BC74D), Color.Transparent), center, logo), logo, center)
        drawAppLogo(Offset(center.x - logo / 2, center.y - logo / 2), logo)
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
