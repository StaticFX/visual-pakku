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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
// The film (plays once). Then the workbench: instances, accounts, arrival.
internal const val TOUR = 1
internal const val INSTANCES = 2
internal const val ACCOUNTS = 3
internal const val DONE = 4

/** Waits [ms] on the frame clock (not wall time), so animations are deterministic and testable. */
internal suspend fun frameDelay(ms: Long) {
    val start = withFrameNanos { it }
    while (withFrameNanos { it } - start < ms * 1_000_000) Unit
}

/**
 * First-run guide in two parts that look different on purpose. The film shows what Visual Pakku
 * does: full window, no wizard chrome, plays once and ends on the way into setup. The workbench is
 * where you set it up for yourself: a rail with the steps on the left, real app surfaces on the
 * right, motion only as feedback. Full-window on the first start; can be skipped any time and
 * reopened from Settings. Enter continues, Esc goes back; in the film Space pauses and the arrows
 * jump between chapters.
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
    // the film's clock lives here, so going back from setup lands on the film's end, not its start
    val film = remember { TourClock(FILM_MS, if (animate) 0f else 1f) }
    LaunchedEffect(step) {
        if (step == ACCOUNTS && githubLogin == null && loginState == LoginState.Idle) onDetectGitHub()
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(step) { runCatching { focus.requestFocus() } }
    // the launchers are only searched once the user says so
    var searchAllowed by remember { mutableStateOf(vm.searchAllowed) }
    val selected by vm.selected.collectAsState()
    val progressNow by vm.progress.collectAsState()
    /** On the instances step with something picked, going on means importing it first. */
    // while the black hole runs, there's nothing to press yet
    val searching = step == INSTANCES && searchAllowed && animate && !vm.scanShown
    val importPending = step == INSTANCES && searchAllowed && selected.isNotEmpty() && !searching
    fun next() {
        if (step == INSTANCES && (running || searching)) return
        if (importPending) { vm.importSelected(); return }
        if (step < last) step++ else onFinish()
    }
    fun back() { if (step == 0) onFinish() else step-- }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val inFilm = step == TOUR
                when (e.key) {
                    androidx.compose.ui.input.key.Key.Enter -> { next(); true }
                    androidx.compose.ui.input.key.Key.Escape -> { back(); true }
                    // film controls only in the film: the setup steps have text fields
                    androidx.compose.ui.input.key.Key.Spacebar -> if (inFilm && !film.finished) { film.paused = !film.paused; true } else false
                    androidx.compose.ui.input.key.Key.DirectionRight -> if (inFilm) { film.stepChapter(1); true } else false
                    androidx.compose.ui.input.key.Key.DirectionLeft -> if (inFilm) { film.stepChapter(-1); true } else false
                    else -> false
                }
            },
    ) {
        // film and workbench swap as whole screens; inside the workbench only the right side changes
        val mode = when (step) { 0 -> 0; TOUR -> 1; else -> 2 }
        AnimatedContent(mode, transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { m ->
            when (m) {
                0 -> Welcome(animate, onStart = { step = TOUR }, onSetup = { step = INSTANCES }, onSkip = onFinish, onLanguage = onLanguage)
                1 -> TourFilm(film, animate, onSetup = { step = INSTANCES }, onBack = { step = 0 })
                else -> Workbench(
                    step, vm, githubLogin, curseForgeSource,
                    onStep = { step = it }, onLater = onFinish,
                ) { s ->
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            when (s) {
                                INSTANCES -> Instances(vm, window, onOpenPack, animate, searchAllowed) { vm.searchAllowed = true; searchAllowed = true; vm.discover() }
                                ACCOUNTS -> AccountsStep(githubLogin, githubSource, loginState, onDetectGitHub, onUseExisting, onBrowserLogin, curseForgeSource, onSaveCurseForgeKey, onOpenUrl)
                                else -> Arrival(vm, githubLogin, curseForgeSource, animate, onOpenPack, onFinish)
                            }
                        }
                        // one button that says what happens: skip, import what's picked, or go on
                        val footerIn by androidx.compose.animation.core.animateFloatAsState(if (s == INSTANCES && searching) 0f else 1f, tween(700, delayMillis = 100))
                        if (s < last && !(s == INSTANCES && searching)) TourFooter(
                            modifier = Modifier.centered(TourWidth).alpha(footerIn),
                            onBack = { step = s - 1 },
                            next = when {
                                s == INSTANCES && running -> tr("Importing…", "Importiere…")
                                s == INSTANCES && !searchAllowed -> tr("Skip", "Überspringen")
                                s == INSTANCES && selected.isNotEmpty() -> trn(selected.size, "Import 1 pack", "Import ${selected.size} packs", "1 Pack importieren", "${selected.size} Packs importieren")
                                s == INSTANCES && progressNow.isEmpty() -> tr("Skip", "Überspringen")
                                s == ACCOUNTS -> tr("Finish", "Abschließen")
                                else -> tr("Continue", "Weiter")
                            },
                            icon = if (s == INSTANCES && selected.isNotEmpty() && searchAllowed) Icons.FolderInput else Icons.ChevronRight,
                            variant = if (s == INSTANCES && (!searchAllowed || (selected.isEmpty() && progressNow.isEmpty()))) BlockVariant.Secondary else BlockVariant.Primary,
                            nextEnabled = !(s == INSTANCES && running),
                            onNext = { if (s == INSTANCES && importPending) vm.importSelected() else step = s + 1 },
                        )
                    }
                }
            }
        }
    }
}

// -- 0. WELCOME --

@Composable
private fun Welcome(animate: Boolean, onStart: () -> Unit, onSetup: () -> Unit, onSkip: () -> Unit, onLanguage: (dev.visualpakku.desktop.i18n.Language) -> Unit = {}) {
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
        // the way out, top left, quiet
        TextLink(tr("Skip tour", "Tour überspringen"), onSkip, enabled = showRest,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 24.dp).alpha(if (showRest) 1f else 0f))
        // language right away, before reading anything
        Box(Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 28.dp)) {
            Segmented(dev.visualpakku.desktop.i18n.Language.entries, dev.visualpakku.desktop.i18n.I18n.language, { it.label }, { lang ->
                dev.visualpakku.desktop.i18n.I18n.language = lang; onLanguage(lang)
            }, color = { MaterialTheme.colorScheme.onSurface })
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                // soft light behind the block once it stands
                Canvas(Modifier.size(360.dp).alpha(min(1f, build.value * 1.4f - 0.4f).coerceAtLeast(0f) * pulse)) {
                    drawCircle(Brush.radialGradient(listOf(Color(0x553DD68C), Color.Transparent)), radius = size.minDimension / 2)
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
                    // two equal ways in: watch first, or straight to your own setup
                    // same size, same face: neither way in is the lesser one
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BlockButton(onClick = onStart, enabled = showRest, modifier = Modifier.width(260.dp).height(42.dp)) {
                            IconLabel(Icons.Play, tr("Show me how it works", "Zeig mir, wie's geht"))
                        }
                        BlockButton(onClick = onSetup, enabled = showRest, variant = BlockVariant.Secondary, modifier = Modifier.width(260.dp).height(42.dp)) {
                            androidx.compose.material3.ProvideTextStyle(dev.visualpakku.desktop.theme.PixelLabel) {
                                IconLabel(Icons.ChevronRight, tr("Set up right away", "Direkt einrichten"))
                            }
                        }
                    }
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

// -- the workbench: setting up, in the app's own clothes --

/**
 * Setup's frame: a plain app header (no film controls, no progress bar), a rail on the left with
 * the steps and what's been done in each, and the step itself on the right.
 */
@Composable
private fun Workbench(
    step: Int, vm: OnboardingViewModel, githubLogin: String?, curseForgeSource: String?,
    onStep: (Int) -> Unit, onLater: () -> Unit,
    content: @Composable (Int) -> Unit,
) {
    val extra = AppTheme.extra
    val progress by vm.progress.collectAsState()
    val imported = progress.values.count { it is InstanceImport.Done }
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogoIcon(26.dp)
            Spacer(Modifier.width(10.dp))
            Text("Visual Pakku", fontFamily = dev.visualpakku.desktop.theme.Inter, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 18.sp)
            Text("  /  ", color = extra.subtle)
            Text(tr("Set up", "Einrichten"), fontFamily = dev.visualpakku.desktop.theme.Inter, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 18.sp, color = extra.muted)
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.weight(1f)) {
            // the rail: three steps, each with a chip for where it stands
            Column(Modifier.width(232.dp).fillMaxHeight().clip(MaterialTheme.shapes.large).background(extra.card).padding(start = 12.dp, top = 12.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RailStep(1, tr("Your instances", "Deine Instanzen"), step == INSTANCES,
                    chip = if (imported > 0) trn(imported, "1 pack", "$imported packs", "1 Pack", "$imported Packs") else if (step > INSTANCES) tr("skipped", "übersprungen") else tr("optional", "optional"),
                    done = imported > 0) { onStep(INSTANCES) }
                RailStep(2, tr("Accounts", "Konten"), step == ACCOUNTS,
                    chip = listOfNotNull(githubLogin?.let { "GitHub" }, curseForgeSource?.let { "CurseForge" }).joinToString(" · ").ifEmpty { if (step > ACCOUNTS) tr("skipped", "übersprungen") else tr("optional", "optional") },
                    done = githubLogin != null || curseForgeSource != null) { onStep(ACCOUNTS) }
                RailStep(3, tr("Ready", "Fertig"), step == DONE, chip = null, done = step == DONE) { onStep(DONE) }
                Spacer(Modifier.weight(1f))
                if (step < DONE) Column(Modifier.padding(start = 13.dp, end = 13.dp, top = 6.dp)) {
                    Text(tr("Everything here can also be done later in Settings.", "Alles hier geht auch später in den Einstellungen."),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    TextLink(tr("Set up later", "Später einrichten"), onLater)
                }
            }
            Spacer(Modifier.width(28.dp))
            AnimatedContent(step, Modifier.weight(1f).fillMaxHeight(),
                transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { s -> content(s) }
        }
    }
}

@Composable
private fun RailStep(n: Int, label: String, current: Boolean, chip: String?, done: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(if (current) MaterialTheme.colorScheme.background.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(onClick = onClick).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the current step's marker
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (current) green else Color.Transparent))
        Row(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(22.dp).border(1.dp, if (done || current) green else extra.subtle, androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm))
                .background(if (done) green.copy(alpha = 0.2f) else Color.Transparent), contentAlignment = Alignment.Center) {
                if (done) AppIcon(Icons.Check, green, 12.dp)
                else Text("$n", color = if (current) green else extra.subtle, style = MaterialTheme.typography.labelSmall.copy(
                    lineHeight = MaterialTheme.typography.labelSmall.fontSize,
                    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both)))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (current) MaterialTheme.colorScheme.onSurface else extra.muted,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                chip?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = if (done) green else extra.subtle) }
            }
        }
    }
}

// -- shared chrome --

@Composable
private fun TourFooter(onBack: () -> Unit, next: String, nextEnabled: Boolean, onNext: () -> Unit,
                       icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.ChevronRight, variant: BlockVariant = BlockVariant.Primary,
                       modifier: Modifier = Modifier) {
    WizardFooter(onBack, modifier) {
        BlockButton(onClick = onNext, enabled = nextEnabled, variant = variant) { IconLabel(icon, next) }
    }
}

@Composable
internal fun StepTitle(title: String, body: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        body?.let { Text(it, color = AppTheme.extra.muted) }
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


// -- setup 1: INSTANCES --

@Composable
private fun Instances(
    vm: OnboardingViewModel, window: java.awt.Frame?, onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit, animate: Boolean = true,
    searchAllowed: Boolean, onAllowSearch: () -> Unit,
) {
    val extra = AppTheme.extra
    val instances by vm.instances.collectAsState()
    val selected by vm.selected.collectAsState()
    val progress by vm.progress.collectAsState()
    val running by vm.running.collectAsState()
    val stats by vm.stats.collectAsState()
    val packDir by vm.packDir.collectAsState()
    val list = instances
    var scanning by remember { mutableStateOf(animate && !vm.scanShown) }
    // while searching, the black hole stands alone: no title, no text
    if (searchAllowed && (scanning || list == null)) {
        Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) { LauncherScan(list, animate) { vm.scanShown = true; scanning = false } }
        return
    }
    // afterwards the step comes in softly out of where the hole was
    val appear = remember { Animatable(if (searchAllowed && animate && !vm.listShown) 0f else 1f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(700, easing = FastOutSlowInEasing)); vm.listShown = true }
    Column(Modifier.centered(TourWidth).graphicsLayer { alpha = appear.value; scaleX = 0.96f + 0.04f * appear.value; scaleY = scaleX },
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        StepTitle(tr("Bring in your instances", "Hol deine Instanzen rein"),
            tr("Each one becomes a Visual Pakku pack. Mods are matched on Modrinth, everything else stays a local file, configs come along. Your launchers aren't changed.",
                "Jede wird ein Visual-Pakku-Pack. Mods werden auf Modrinth erkannt, der Rest bleibt eine lokale Datei, Configs kommen mit. Deine Launcher bleiben unverändert."))
        if (!searchAllowed) { SearchConsent(onAllowSearch); return@Column }
        // where new packs go
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.FolderOpen, extra.muted, 16.dp)
            Text(tr("New packs go to", "Neue Packs landen in"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Text(packDir.toString().replaceFirst(System.getProperty("user.home"), "~"), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TextLink(tr("Change…", "Ändern…"), { FolderPicker.pick(tr("Folder for your packs", "Ordner für deine Packs"), window, packDir)?.let(vm::setPackDir) }, enabled = !running)
        }
        var query by remember { mutableStateOf("") }
        // rows slide in one after another once the scan is done
        val reveal = remember { Animatable(if (scanning) 0f else 1f) }
        LaunchedEffect(scanning, list) { if (!scanning && list != null) { frameDelay(250); reveal.animateTo(1f, tween(140 * (list.size + 2), easing = LinearEasing)) } }
        when {
            list == null -> Unit
            list.isEmpty() -> Text(tr("No launcher instances found. You can import or create packs any time from the home page.",
                "Keine Launcher-Instanzen gefunden. Packs kannst du jederzeit auf der Startseite importieren oder erstellen."), color = extra.muted)
            else -> {
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val selectable = list.filter { it.root !in progress }
                    val all = selectable.isNotEmpty() && selectable.all { it.root in selected }
                    val canPick = !running && selectable.isNotEmpty()
                    // the label toggles too
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = canPick) { vm.selectAll(!all) }.padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Checkbox(all, { vm.selectAll(it) }, enabled = canPick, partial = !all && selectable.any { it.root in selected })
                            Text(trn(list.size, "1 instance found", "${list.size} instances found", "1 Instanz gefunden", "${list.size} Instanzen gefunden"),
                                style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                        }
                    }
                    // importing is the footer's button; up here only finding
                    if (list.size > 3) TextInput(query, { query = it }, Modifier.width(280.dp), placeholder = tr("Search instances…", "Instanzen suchen…"))
                }
                // overall progress while importing
                if (progress.isNotEmpty()) {
                    val finished = progress.values.count { it is InstanceImport.Done || it is InstanceImport.Failed }
                    val frac by androidx.compose.animation.core.animateFloatAsState(finished / progress.size.toFloat(), tween(400))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).height(6.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(dev.visualpakku.desktop.theme.Radii.sm)).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                        }
                        Text(if (running) tr("$finished of ${progress.size}", "$finished von ${progress.size}")
                            else trn(progress.values.count { it is InstanceImport.Done }, "1 pack imported", "${progress.values.count { it is InstanceImport.Done }} packs imported",
                                "1 Pack importiert", "${progress.values.count { it is InstanceImport.Done }} Packs importiert"),
                            style = MaterialTheme.typography.bodySmall, color = if (running) extra.muted else MaterialTheme.colorScheme.primary)
                    }
                }
                // grouped by launcher: a header per launcher, its instances below
                // newest first inside each launcher; the search matches name, Minecraft version and loader
                val shownList = list.filter { i -> query.isBlank() || listOfNotNull(i.name, i.mcVersion, i.loader).any { it.contains(query.trim(), ignoreCase = true) } }
                    .sortedByDescending { stats[it.root]?.modified ?: 0L }
                val groups = shownList.groupBy { it.launcher }.toSortedMap(compareBy { it.ordinal })
                if (groups.isEmpty()) Text(tr("No instance matches “$query”.", "Keine Instanz passt zu „$query“."), color = extra.muted, modifier = Modifier.padding(start = 10.dp))
                val order = groups.values.flatten()
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { (kind, members) ->
                        item(key = "launcher-$kind") {
                            val first = order.indexOf(members.first())
                            val shown = ((reveal.value * (list.size + 2)) - first + 0.5f).coerceIn(0f, 1f)
                            LauncherGroupHeader(kind, members, selected, progress.keys, running, Modifier.graphicsLayer { alpha = shown }) { on ->
                                members.filter { it.root !in progress && (it.root in selected) != on }.forEach(vm::toggle)
                            }
                        }
                        items(members, key = { it.root.toString() }) { inst ->
                            val state = progress[inst.root]
                            val st = stats[inst.root]
                            val index = order.indexOf(inst)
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
                                        st?.takeIf { it.modified > 0 }?.let { tr("changed ", "geändert ") + ago(it.modified) },
                                    ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                                }
                                if (progress.isNotEmpty()) Box(Modifier.width(190.dp), contentAlignment = Alignment.CenterEnd) { ImportStatus(state, onOpenPack) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A launcher's heading over its instances: icon, name, whether it's running, how many, select them all. */
@Composable
private fun LauncherGroupHeader(
    kind: dev.visualpakku.core.instances.LauncherKind, members: List<dev.visualpakku.core.instances.GameInstance>,
    selected: Set<java.nio.file.Path>, importing: Set<java.nio.file.Path>, running: Boolean, modifier: Modifier, onSelect: (Boolean) -> Unit,
) {
    val extra = AppTheme.extra
    val open = members.filter { it.root !in importing }
    val launcherRunning = rememberLauncherState(kind) == dev.visualpakku.core.launchers.LauncherState.RUNNING
    val all = open.isNotEmpty() && open.all { it.root in selected }
    val canPick = !running && open.isNotEmpty()
    // the whole heading toggles its launcher's instances
    Row(modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 2.dp).clip(MaterialTheme.shapes.small)
        .clickable(enabled = canPick) { onSelect(!all) }.padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Checkbox(all, onSelect, enabled = canPick, partial = !all && open.any { it.root in selected })
        PixelIcons.of(kind)?.let { PixelIcon(it, 18.dp, color = launcherColor(kind)) }
        Text(kind.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(trn(members.size, "1 instance", "${members.size} instances", "1 Instanz", "${members.size} Instanzen"),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        if (launcherRunning) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary))
            Text(tr("running", "läuft"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * Before anything is read: what will be searched, that it's read only, and the choice. The
 * launchers' icons stand in a row; only "Search my launchers" starts the search.
 */
@Composable
private fun SearchConsent(onAllow: () -> Unit) {
    val extra = AppTheme.extra
    val kinds = listOf(dev.visualpakku.core.instances.LauncherKind.PRISM, dev.visualpakku.core.instances.LauncherKind.CURSEFORGE,
        dev.visualpakku.core.instances.LauncherKind.MODRINTH_APP, dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            kinds.forEach { k ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PixelSlot(56.dp) { PixelIcons.of(k)?.let { PixelIcon(it, 32.dp, color = launcherColor(k)) } }
                    Text(k.displayName, style = MaterialTheme.typography.labelSmall, color = extra.muted)
                }
            }
        }
        Text(tr("Search your launchers?", "Deine Launcher durchsuchen?"), fontFamily = dev.visualpakku.desktop.theme.Inter, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 22.sp)
        Text(tr("Visual Pakku looks into the usual folders of these launchers and lists the instances it finds. It only reads: nothing is changed, nothing leaves your computer.",
            "Visual Pakku schaut in die üblichen Ordner dieser Launcher und listet die gefundenen Instanzen. Es wird nur gelesen: nichts wird geändert, nichts verlässt deinen Rechner."),
            color = extra.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 560.dp))
        BlockButton(onClick = onAllow, modifier = Modifier.height(42.dp)) {
            androidx.compose.material3.ProvideTextStyle(dev.visualpakku.desktop.theme.PixelLabel) { IconLabel(Icons.Search, tr("Search my launchers", "Launcher durchsuchen")) }
        }
        Text(tr("You can also skip this and import single instances later from the home page.",
            "Du kannst das auch überspringen und einzelne Instanzen später auf der Startseite importieren."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}

@Composable
private fun ImportStatus(state: InstanceImport?, onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit) {
    val extra = AppTheme.extra
    when (state) {
        null -> Unit
        InstanceImport.Waiting -> Text(tr("Waiting…", "Wartet…"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        is InstanceImport.Working -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Text(state.label, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        is InstanceImport.Done -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
            Text(tr("${state.recognized} mods", "${state.recognized} Mods"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            TextLink(tr("Open", "Öffnen"), { onOpenPack(state.pack) }, modifier = Modifier.padding(start = 6.dp))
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
    val intro = remember { Animatable(if (animate) 0f else 1f) }
    val pull = remember { Animatable(if (animate) 0f else 1f) }
    val collapse = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(1200, easing = FastOutSlowInEasing)) }
    LaunchedEffect(found) {
        if (found == null) return@LaunchedEffect
        frameDelay(1600)
        // one launcher after another spirals in, unhurried
        pull.animateTo(1f, tween(1300 * launchers.size + 700, easing = LinearEasing))
        frameDelay(300)
        // the hole closes on itself, then lets go: one ring of light
        collapse.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
        burst.animateTo(1f, tween(900, easing = LinearEasing))
        onDone()
    }
    val spin = rememberInfiniteTransition()
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart))
    val disk = listOf(Color(0xFF3DD68C), Color(0xFF5FD8DA), Color(0xFFF2C53D), Color(0xFF4A872D))
    val per = 1f / launchers.size

    Canvas(Modifier.fillMaxWidth().height(520.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val grow = 1f - (1f - intro.value) * (1f - intro.value)
        val shut = collapse.value
        val core = 46.dp.toPx() * grow * (1f - shut)
        val ring = 124.dp.toPx() * grow
        // soft outer glow, fading as it closes
        drawCircle(Brush.radialGradient(listOf(Color(0x335FD8DA), Color.Transparent), c, ring * 2.2f), ring * 2.2f, c, alpha = 1f - shut)
        // accretion disk: pixel blocks on rotating rings, denser and brighter towards the core, pulled in as it closes
        for (r in 0 until 6) {
            val radius = (46.dp.toPx() + 12.dp.toPx() + r * 13.dp.toPx()) * grow * (1f - shut * 0.9f)
            val count = 24 + r * 6
            val speed = 1.8f - r * 0.22f
            for (k in 0 until count) {
                val a = Math.toRadians((angle * speed * (1f + shut * 3f) + k * 360f / count + r * 7).toDouble())
                val wobble = kotlin.math.sin((k * 1.7f + r).toDouble()).toFloat() * 3.dp.toPx()
                val p = Offset(c.x + kotlin.math.cos(a).toFloat() * (radius + wobble), c.y + kotlin.math.sin(a).toFloat() * (radius + wobble) * 0.42f)
                val px = (6 - r) * 0.9f + 3f
                drawRect(disk[(k + r) % disk.size].copy(alpha = (0.8f - r * 0.12f) * grow * (1f - shut)), Offset(p.x - px / 2, p.y - px / 2), Size(px, px))
            }
        }
        // the hole itself, with a bright rim
        if (core > 0.5f) {
            drawCircle(Color(0xFF05050A), core, c)
            drawCircle(Color(0xFF3DD68C).copy(alpha = 0.55f + 0.45f * shut), core, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        // the launchers: orbiting, then spiralling in one after another
        // stretched so the last one is fully in when the pull ends
        val span = per * (0.85f * (launchers.size - 1) + 1.6f)
        launchers.forEachIndexed { i, kind ->
            val local = ((pull.value * span - i * per * 0.85f) / (per * 1.6f)).coerceIn(0f, 1f)
            if (local >= 1f || shut > 0f) return@forEachIndexed
            val e = local * local
            val start = Math.toRadians((angle * 0.6f + i * 360f / launchers.size).toDouble())
            val a = start + local * Math.PI * 2.4
            val r = ring * 1.6f * (1f - e) + core * 0.4f * e
            val sizePx = 52.dp.toPx() * (1f - 0.85f * e) * grow
            val p = Offset(c.x + kotlin.math.cos(a).toFloat() * r, c.y + kotlin.math.sin(a).toFloat() * r * 0.55f)
            val alpha = (1f - kotlin.math.max(0f, (local - 0.75f) / 0.25f)) * grow
            val img = icons[kind]
            if (img != null) drawImage(img, srcSize = androidx.compose.ui.unit.IntSize(img.width, img.height),
                dstOffset = androidx.compose.ui.unit.IntOffset((p.x - sizePx / 2).toInt(), (p.y - sizePx / 2).toInt()),
                dstSize = androidx.compose.ui.unit.IntSize(sizePx.toInt(), sizePx.toInt()), alpha = alpha)
            else drawRoundRect(tileColors.getValue(kind).copy(alpha = alpha), Offset(p.x - sizePx / 2, p.y - sizePx / 2), Size(sizePx, sizePx),
                androidx.compose.ui.geometry.CornerRadius(sizePx * 0.22f))
        }
        // the release: a flash at the centre and one ring of light running out to the edges
        val b = burst.value
        if (b > 0f && b < 1f) {
            val eased = 1f - (1f - b) * (1f - b)
            drawCircle(Color.White.copy(alpha = (1f - b * 3f).coerceAtLeast(0f) * 0.9f), 10.dp.toPx() + 30.dp.toPx() * b, c)
            val far = size.minDimension * 0.62f * eased   // fades out before it reaches any edge
            drawCircle(Color(0xFF3DD68C).copy(alpha = 0.7f * (1f - b)), far, c, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx() * (1f - b) + 1f))
            drawCircle(Brush.radialGradient(listOf(Color(0x443DD68C), Color.Transparent), c, far.coerceAtLeast(1f)), far, c, alpha = 1f - b)
        }
    }
}

// -- setup 2: ACCOUNTS --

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
                    else -> Text(tr("Complete the sign-in in the dialog…", "Anmeldung im Dialog abschließen…"), color = AppTheme.extra.muted)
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
        TextLink(tr("Where do I get a key?", "Wo bekomme ich einen Key?"), { onOpenUrl(dev.visualpakku.core.config.CurseForgeKey.CONSOLE_URL) }, Icons.ExternalLink)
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
    val bob = 0f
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
        drawCircle(Brush.radialGradient(listOf(Color(0x443DD68C), Color.Transparent), center, logo), logo, center)
        drawAppLogo(Offset(center.x - logo / 2, center.y - logo / 2), logo)
    }
}

// -- setup 3: ARRIVAL --

/**
 * The end of setup: what you now have, not a list of what you didn't do. Imported packs as cards
 * (the chest from the film, now with your pack's name), connected accounts as one line, anything
 * skipped as a quiet hint, and one way into the app.
 */
@Composable
private fun Arrival(
    vm: OnboardingViewModel, githubLogin: String?, curseForgeSource: String?, animate: Boolean,
    onOpenPack: (dev.visualpakku.core.model.PackId) -> Unit, onFinish: () -> Unit,
) {
    val extra = AppTheme.extra
    val progress by vm.progress.collectAsState()
    val imported = progress.values.filterIsInstance<InstanceImport.Done>()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Celebration(animate, Modifier.matchParentSize())
        Column(Modifier.widthIn(max = 620.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppLogoIcon(88.dp)
            Text(if (imported.isNotEmpty()) tr("Ready to play", "Bereit zum Spielen") else tr("You're all set", "Alles bereit"), fontFamily = dev.visualpakku.desktop.theme.Inter, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 32.sp)
            val accounts = listOfNotNull(githubLogin?.let { "GitHub @$it" }, curseForgeSource?.let { "CurseForge" })
            Text(listOfNotNull(
                imported.takeIf { it.isNotEmpty() }?.let { trn(it.size, "1 pack ready", "${it.size} packs ready", "1 Pack bereit", "${it.size} Packs bereit") },
                accounts.takeIf { it.isNotEmpty() }?.joinToString(" · "),
            ).joinToString("  ·  ").ifEmpty { tr("Start with your first pack: create one or import it from the home page.", "Fang mit deinem ersten Pack an: neu erstellen oder auf der Startseite importieren.") },
                color = extra.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            // your packs, as the chest from the film
            if (imported.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                imported.take(3).forEach { p ->
                    Row(Modifier.width(196.dp).panel().clickable { onFinish(); onOpenPack(p.pack) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Chest(32.dp)
                        Column {
                            Text(p.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tr("${p.recognized} mods", "${p.recognized} Mods"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
                        }
                    }
                }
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
            // what was skipped: a hint, not a failure
            val later = listOfNotNull(
                tr("GitHub", "GitHub").takeIf { githubLogin == null },
                tr("a CurseForge key", "ein CurseForge-Key").takeIf { curseForgeSource == null },
            )
            if (later.isNotEmpty()) Text(tr("${later.joinToString(" and ")} can be added any time in Settings.",
                "${later.joinToString(" und ")} lässt sich jederzeit in den Einstellungen ergänzen."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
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
