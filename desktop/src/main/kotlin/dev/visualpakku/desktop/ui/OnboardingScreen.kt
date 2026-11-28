package dev.visualpakku.desktop.ui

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

/** Our own pixel grass block (isometric) for the opening animation. */
private val GrassBlock = listOf(
    ".......TT.......",
    ".....TTTtTT.....",
    "...tTtTTTTTTT...",
    ".TtTTtTTtTttTTT.",
    "GTtTTTTtTtTtTTtg",
    "GGGtTTTtTtTtTggg",
    "GGGGGTtTTTtggggg",
    "DGGGGGGTTggggggg",
    "DDDDGGGGggggggdd",
    "DDDDEDGGggggeedd",
    "DDDDDEDGgdeddded",
    "DDDDDDDDdeeddede",
    ".DDDDDDDdddeddd.",
    "...DDDEDdddee...",
    ".....DDDdee.....",
    ".......Dd.......",
)

private val grassPalette = mapOf(
    'T' to Color(0xFF7BC74D), 't' to Color(0xFF96D66C), 'G' to Color(0xFF62AA3C), 'g' to Color(0xFF4A872D),
    'D' to Color(0xFF866043), 'E' to Color(0xFF6E4E36), 'd' to Color(0xFF684A34), 'e' to Color(0xFF563D2B),
)

/**
 * First-run guide: opening animation, what the app does, import of found launcher instances,
 * GitHub. Shown full-window on the first start; can be skipped at any point.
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
) {
    var step by remember { mutableStateOf(initialStep) }
    LaunchedEffect(step) {
        if (step == 2) vm.discover()
        if (step == 3 && githubLogin == null && loginState == LoginState.Idle) onDetectGitHub()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(step, transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { s ->
            when (s) {
                0 -> Welcome(animate, onStart = { step = 1 }, onSkip = onFinish)
                else -> Column(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 28.dp)) {
                    TourHeader(s, onSkip = onFinish, onStep = { if (it < s) step = it })
                    Spacer(Modifier.height(24.dp))
                    Box(Modifier.weight(1f)) {
                        when (s) {
                            1 -> Features(animate)
                            2 -> Instances(vm)
                            else -> GitHubStep(githubLogin, githubSource, loginState, onDetectGitHub, onUseExisting, onBrowserLogin)
                        }
                    }
                    TourFooter(
                        onBack = { step = s - 1 },
                        next = if (s < 3) tr("Continue", "Weiter") else tr("Finish", "Fertig"),
                        nextEnabled = !(s == 2 && vm.running.collectAsState().value),
                        onNext = { if (s < 3) step = s + 1 else onFinish() },
                    )
                }
            }
        }
    }
}

// -- 0. WELCOME --

@Composable
private fun Welcome(animate: Boolean, onStart: () -> Unit, onSkip: () -> Unit) {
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
        GrassBlock.indices.flatMap { y -> GrassBlock[y].indices.filter { GrassBlock[y][it] != '.' }.map { x -> Triple(x, y, rnd.nextFloat()) } }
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
            val color = grassPalette[GrassBlock[y][x]] ?: continue
            drawRect(color.copy(alpha = min(1f, t * 2.5f)), Offset(x * px, y * px + yOff), Size(px, px))
        }
    }
}

// -- shared chrome --

@Composable
private fun TourHeader(step: Int, onSkip: () -> Unit, onStep: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Visual Pakku", fontFamily = Pixel, fontSize = 20.sp)
        Spacer(Modifier.weight(1f))
        Stepper(listOf(tr("What it does", "Was es kann"), tr("Your instances", "Deine Instanzen"), "GitHub"), step - 1, onStep = { onStep(it + 1) })
        Spacer(Modifier.width(16.dp))
        TextButton(onClick = onSkip) { Text(tr("Skip tour", "Tour überspringen")) }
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
                "Instanzen aus Prism, CurseForge, Modrinth App und GDLauncher, .mrpack- und CurseForge-Dateien oder Modpacks suchen.")),
        Feature(Icons.Pickaxe, tr("Change manager", "Änderungs-Manager"),
            tr("Collect changes first, see the exact diff, then apply them in one go with live progress.",
                "Erst Änderungen sammeln, den genauen Diff sehen, dann alles auf einmal anwenden mit Live-Fortschritt."),
            demo = { MiniDiff(animate) }),
        Feature(Icons.TriangleAlert, tr("Problems caught early", "Probleme früh erkannt"),
            tr("Missing dependencies, side conflicts and duplicates are shown before you apply anything.",
                "Fehlende Abhängigkeiten, Seiten-Konflikte und Duplikate siehst du, bevor du etwas anwendest.")),
        Feature(Icons.RefreshCw, tr("Sync & export", "Sync & Export"),
            tr("Sync a pack into your launcher, export .mrpack, CurseForge zip or a server pack.",
                "Pack in deinen Launcher synchronisieren, als .mrpack, CurseForge-Zip oder Server-Pack exportieren.")),
        Feature(Icons.GitBranch, tr("Git built in", "Git eingebaut"),
            tr("Every pack has a history. Branches, pull and push to GitHub, right from the app.",
                "Jedes Pack hat eine Historie. Branches, Pull und Push zu GitHub direkt aus der App.")),
    )
    var shown by remember { mutableStateOf(if (animate) 0 else features.size) }
    LaunchedEffect(Unit) { while (shown < features.size) { frameDelay(110); shown++ } }

    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StepTitle(tr("What Visual Pakku does for you", "Was Visual Pakku für dich tut"),
            tr("A visual home for your Pakku modpacks. Everything stays plain files you can put in git.",
                "Ein visuelles Zuhause für deine Pakku-Modpacks. Alles bleibt in normalen Dateien, die du in git ablegen kannst."))
        // rows of two with equal heights, so the grid ends on one line
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            features.chunked(2).forEachIndexed { r, pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEachIndexed { c, f -> Box(Modifier.weight(1f).fillMaxHeight()) { FeatureCard(f, visible = r * 2 + c < shown) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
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

// -- 2. INSTANCES --

@Composable
private fun Instances(vm: OnboardingViewModel) {
    val extra = AppTheme.extra
    val instances by vm.instances.collectAsState()
    val selected by vm.selected.collectAsState()
    val progress by vm.progress.collectAsState()
    val running by vm.running.collectAsState()
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StepTitle(tr("Your launcher instances", "Deine Launcher-Instanzen"),
            tr("Pick the ones you want as Visual Pakku packs. Mods are matched on Modrinth, everything else is kept as a local file, configs come along.",
                "Wähle die aus, die Visual-Pakku-Packs werden sollen. Mods werden auf Modrinth erkannt, der Rest bleibt als lokale Datei, Configs kommen mit."))
        val list = instances
        when {
            list == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(tr("Looking for Prism, CurseForge, Modrinth App and GDLauncher instances …", "Suche Instanzen von Prism, CurseForge, Modrinth App und GDLauncher …"), color = extra.muted)
            }
            list.isEmpty() -> Text(tr("No launcher instances found. You can import or create packs any time from the home page.",
                "Keine Launcher-Instanzen gefunden. Packs kannst du jederzeit auf der Startseite importieren oder erstellen."), color = extra.muted)
            else -> {
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val selectable = list.filter { it.root !in progress }
                    Checkbox(selectable.isNotEmpty() && selectable.all { it.root in selected }, { vm.selectAll(it) }, enabled = !running && selectable.isNotEmpty())
                    Text(trn(list.size, "1 instance found", "${list.size} instances found", "1 Instanz gefunden", "${list.size} Instanzen gefunden"),
                        color = extra.muted, modifier = Modifier.weight(1f))
                    val done = progress.values.count { it is InstanceImport.Done }
                    if (done > 0 && !running) Text(trn(done, "1 pack imported", "$done packs imported", "1 Pack importiert", "$done Packs importiert"),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(12.dp))
                    BlockButton(onClick = vm::importSelected, enabled = selected.isNotEmpty() && !running) {
                        IconLabel(Icons.FolderInput, if (selected.isEmpty()) tr("Import selected", "Auswahl importieren")
                            else trn(selected.size, "Import 1 pack", "Import ${selected.size} packs", "1 Pack importieren", "${selected.size} Packs importieren"))
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(list, key = { it.root.toString() }) { inst ->
                        val state = progress[inst.root]
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card)
                                .clickable(enabled = state == null && !running) { vm.toggle(inst) }.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(inst.root in selected || state is InstanceImport.Done, { vm.toggle(inst) }, enabled = state == null && !running)
                            LocalImageIcon(inst.iconPath, inst.name, 36.dp, 8.dp)
                            Column(Modifier.weight(1f)) {
                                Text(inst.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(inst.mcVersion?.let { "Minecraft $it" }, inst.loader?.let(::loaderName)).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                            }
                            Box(Modifier.width(130.dp)) { Pill(inst.launcher.displayName, launcherColor(inst.launcher)) }
                            // one status column for all rows once any import ran, so the chips stay in line
                            if (progress.isNotEmpty()) Box(Modifier.width(170.dp), contentAlignment = Alignment.CenterEnd) { ImportStatus(state) }
                        }
                    }
                }
                Text(tr("New packs go to ${vm.packDir}", "Neue Packs landen in ${vm.packDir}"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}

@Composable
private fun ImportStatus(state: InstanceImport?) {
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
            Text(tr("${state.recognized} mods, ${state.local} local", "${state.recognized} Mods, ${state.local} lokal"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        is InstanceImport.Failed -> WithTooltip(state.message) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.CircleX, MaterialTheme.colorScheme.error, 14.dp)
                Text(tr("Failed", "Fehlgeschlagen"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

// -- 3. GITHUB --

@Composable
private fun GitHubStep(
    login: String?, source: String?, loginState: LoginState,
    onDetect: () -> Unit, onUse: (FoundAccount) -> Unit, onBrowser: () -> Unit,
) {
    Column(Modifier.centered(TourWidth), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelSlot(76.dp) { PixelIcon(PixelIcons.GitHub, 52.dp, color = MaterialTheme.colorScheme.onSurface) }
            StepTitle(tr("Connect GitHub", "GitHub verbinden"),
                tr("Optional. Keep your packs in a repository: a backup with full history, easy to share and to work on together.",
                    "Optional. Leg deine Packs in einem Repository ab: Backup mit kompletter Historie, leicht zu teilen und gemeinsam zu bearbeiten."))
        }
        if (login != null) Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 18.dp)
            Text(tr("Connected as @$login", "Verbunden als @$login") + (source?.let { tr(" via $it", " über $it") } ?: ""), color = MaterialTheme.colorScheme.primary)
        } else when (loginState) {
            is LoginState.Choosing -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { ChooseLogin(loginState, onUse, onBrowser, onDetect) }
            LoginState.Idle -> BlockButton(onClick = onDetect) { IconLabel(Icons.Search, tr("Look for a login", "Nach Anmeldung suchen")) }
            else -> Text(tr("Finish signing in in the dialog …", "Anmeldung im Dialog abschließen …"), color = AppTheme.extra.muted)
        }
        Text(tr("A CurseForge API key is optional too; you can add one any time in Settings.",
            "Ein CurseForge-API-Key ist ebenfalls optional; du kannst ihn jederzeit in den Einstellungen hinterlegen."),
            style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

private fun loaderName(id: String) = when (id.lowercase()) {
    "neoforge" -> "NeoForge"
    "fabric" -> "Fabric"
    "forge" -> "Forge"
    "quilt" -> "Quilt"
    else -> id.replaceFirstChar { it.uppercase() }
}
