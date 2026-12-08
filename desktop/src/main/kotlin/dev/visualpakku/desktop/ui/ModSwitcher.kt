package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.BlockMetrics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.debug.CrashAnalyzer
import dev.visualpakku.core.debug.GameLogs
import dev.visualpakku.core.debug.ModBisect
import dev.visualpakku.core.debug.ModSwitches
import dev.visualpakku.core.git.HistoryEntry
import dev.visualpakku.core.debug.ModSwitches.InstalledMod
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A switch that pulls other mods along (dependencies), waiting for the user's choice. */
class PendingSwitch(val mod: InstalledMod, val on: Boolean, val extra: List<InstalledMod>)

/**
 * The linked instance's mods, switchable off and on from the mod list (for debugging: which mod
 * breaks the game). Off means `x.jar.disabled`, as launchers do; the game skips it on the next start.
 * Dependencies are followed both ways, after asking.
 */
class ModSwitcher(
    val instance: GameInstance,
    private val scope: CoroutineScope,
    private val notify: (String) -> Unit,
    /** Minecraft runs from this instance right now (reads the process list; called off the UI thread). */
    private val gameRunning: () -> Boolean = { false },
    /** Starts the game (true) or opens the launcher (false); null: can't. */
    val launch: (() -> Boolean)? = null,
) {
    /** By file name ("sodium.jar"). Null until the mods folder was read. */
    var mods by mutableStateOf<Map<String, InstalledMod>?>(null)
        private set
    /** True once names and dependencies were read from the jars (the file list comes first). */
    var complete by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var pending by mutableStateOf<PendingSwitch?>(null)

    val offHere: Int get() = mods?.values?.count { it.offHere } ?: 0

    // -- FINDING THE BROKEN MOD (halving) --

    /** The search in progress (saved in the instance, so it survives a restart); null: none. */
    var bisect by mutableStateOf<ModBisect?>(null)
        private set
    var bisectSetup by mutableStateOf(false)
    /** The pack's versions, newest first, to preselect "new since". */
    var versions by mutableStateOf<List<HistoryEntry>>(emptyList())
    /** The mod files of the pack at a version; null: no history. */
    var filesAt: (suspend (String) -> Set<String>?)? = null

    enum class Game { WAITING, RUNNING, ENDED }
    /** The game in this round: not started yet, running, or closed again. */
    var game by mutableStateOf(Game.WAITING)
        private set
    /** Crash reports written since this round's mods were switched. */
    var crashes by mutableStateOf<List<String>>(emptyList())
        private set
    private var roundSince = System.currentTimeMillis()

    // -- THE GAME --

    /** Minecraft runs from this instance right now, and since when (epoch millis). */
    var running by mutableStateOf(false)
        private set
    var runningSince by mutableStateOf<Long?>(null)
        private set
    /** The instance's crash reports, newest first. */
    var reports by mutableStateOf<List<GameLogs.CrashReport>>(emptyList())
        private set
    /** A crash happened that the Debug screen hasn't shown yet (the top bar points at it). */
    var crashNotice by mutableStateOf(false)
    /** The crash report the Problems page was told to stop showing (by name). */
    var crashDismissed by mutableStateOf<String?>(null)
    /** Opens the Debug screen (set by the app). */
    var openDebug: (() -> Unit)? = null
    private var seen: Set<String>? = null

    /** What [report] says about the cause, with the instance's mods to name them. */
    suspend fun analyze(report: GameLogs.CrashReport): CrashAnalyzer.Analysis = withContext(Dispatchers.IO) {
        val text = runCatching { java.nio.file.Files.readString(report.file) }.getOrElse { String(java.nio.file.Files.readAllBytes(report.file), Charsets.ISO_8859_1) }
        CrashAnalyzer.analyze(text, mods?.values?.toList().orEmpty())
    }

    /** Looks at the game every few seconds: started, closed, crashed (a new crash report). Runs while the app does. */
    suspend fun watchGame() {
        while (true) {
            val now = withContext(Dispatchers.IO) { runCatching(gameRunning).getOrDefault(false) }
            if (now && !running) runningSince = System.currentTimeMillis()
            if (!now) runningSince = null
            val wasRunning = running
            running = now
            val list = withContext(Dispatchers.IO) { runCatching { GameLogs.crashReports(instance.gameDir) }.getOrDefault(emptyList()) }
            if (list != reports) reports = list
            val names = list.map { it.name }.toSet()
            val fresh = seen?.let { old -> list.filter { it.name !in old } }.orEmpty()
            seen = names
            fresh.firstOrNull()?.let { r ->
                crashNotice = true
                val a = analyze(r)
                val cause = a.suspects.firstOrNull()?.name
                notify(if (cause != null) S.minecraftCrashedLikely(cause)
                    else S.minecraftCrashed)
            }
            // the search's round: started, closed, crashed since its mods were switched
            val b = bisect
            if (b != null && b.result == null) {
                val since = list.filter { it.modifiedMillis >= roundSince }.map { it.name }
                if (since != crashes) crashes = since
                game = when {
                    now -> Game.RUNNING
                    wasRunning || game == Game.RUNNING -> Game.ENDED
                    else -> game
                }
            }
            kotlinx.coroutines.delay(2_500)
        }
    }

    fun startBisect(suspects: Collection<String>) {
        val all = mods?.values?.toList()?.takeIf { complete } ?: return
        val b = ModBisect.start(all, suspects) ?: return
        bisectSetup = false
        step(b)
    }

    fun notifyLauncherOpened() = notify(S.openStart(instance.launcher.displayName, instance.name))

    fun answer(a: ModBisect.Answer) { bisect?.let { step(it.answer(a)) } }
    fun undo() { bisect?.let { step(it.undo()) } }

    /** Switches the jars for [b]'s round and saves it. */
    private fun step(b: ModBisect) {
        if (busy) return
        if (game == Game.RUNNING) { notify(S.closeGameFirst); return }
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                ModBisect.apply(instance.gameDir, b).also { ModBisect.save(instance.gameDir, b) }
            }
            bisect = b
            game = Game.WAITING
            crashes = emptyList()
            roundSince = System.currentTimeMillis()
            busy = false
            if (r.failed.isNotEmpty()) notify(failedMsg(r.failed))
            reloadNow()
        }
    }

    /** Ends the search: all its mods back on, except [keepOff]. */
    fun finishBisect(keepOff: Collection<String> = emptyList()) {
        val b = bisect ?: return
        if (busy) return
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { ModBisect.finish(instance.gameDir, b, keepOff) }
            bisect = null
            busy = false
            if (r.failed.isNotEmpty()) notify(failedMsg(r.failed))
            else notify(if (keepOff.isEmpty()) S.allModsEnabled
                else S.modsStay(keepOff.size, b.nameOf(keepOff.first())))
            reloadNow()
        }
    }

    /** What's new or updated in the instance since [versionId]: mods that are on and weren't in the pack then. */
    suspend fun newSince(versionId: String): Set<String>? {
        val then = filesAt?.invoke(versionId) ?: return null
        return mods?.values?.filter { it.on && it.file !in then }?.map { it.file }?.toSet()
    }

    private suspend fun reloadNow() {
        mods = withContext(Dispatchers.IO) { ModSwitches.list(instance.gameDir) }.associateBy { it.file }
        complete = true
    }

    fun reload() {
        scope.launch {
            if (bisect == null) bisect = withContext(Dispatchers.IO) { ModBisect.load(instance.gameDir) }
            val quick = withContext(Dispatchers.IO) { ModSwitches.list(instance.gameDir, metadata = false) }
            if (!complete) mods = quick.associateBy { it.file }
            val full = withContext(Dispatchers.IO) { ModSwitches.list(instance.gameDir) }
            mods = full.associateBy { it.file }
            complete = true
        }
    }

    /** On (true), off (false), or null when the instance has no such file. */
    fun isOn(file: String): Boolean? = mods?.get(file)?.on

    /** Switches [file] over; asks first when other mods have to come along. */
    fun toggle(file: String) {
        val all = mods?.values?.toList() ?: return
        val m = mods?.get(file) ?: return
        val pulled = if (!complete) emptyList() else if (m.on) ModSwitches.dependents(all, setOf(file)) else ModSwitches.requirements(all, setOf(file))
        if (pulled.isEmpty()) set(listOf(file), !m.on) { null } else pending = PendingSwitch(m, !m.on, pulled)
    }

    fun set(files: Collection<String>, on: Boolean, done: (ModSwitches.Result) -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { ModSwitches.set(instance.gameDir, files, on) }
            val now = r.switched.toSet()
            mods = mods?.mapValues { (f, m) -> if (f in now) m.copy(on = on, offHere = !on) else m }
            busy = false
            if (r.failed.isNotEmpty()) notify(failedMsg(r.failed))
            else done(r)?.let(notify)
        }
    }

    /** A debug session is going on: a search, or mods switched off here for testing. */
    val sessionActive: Boolean get() = bisect != null || offHere > 0

    /** Asking how to end the session (see [EndSessionDialog]). */
    var ending by mutableStateOf(false)

    /** Switches back on everything switched off here (not what was switched off in the launcher). */
    fun allBackOn() {
        val files = mods?.values?.filter { it.offHere }?.map { it.file }.orEmpty()
        if (files.isEmpty()) return
        set(files, true) { r -> switchedOn(r.switched.size) }
    }

    /** Mods that are on but miss something they need, and the switched-off mods that would fix it. */
    fun brokenAndFix(): Pair<List<Pair<InstalledMod, Set<String>>>, List<InstalledMod>> {
        val all = mods?.values?.toList()?.takeIf { complete } ?: return emptyList<Pair<InstalledMod, Set<String>>>() to emptyList()
        val broken = ModSwitches.broken(all)
        return broken to ModSwitches.requirements(all, broken.map { it.first.file }.toSet())
    }
}

private fun failedMsg(failed: List<String>) = S.modsCouldnt(failed.size, failed.first())

private fun switchedOn(n: Int) = S.enabledModsAgain(n)

/** The mod list's switches, for the pack whose instance is linked; null: none linked. */
val LocalModSwitcher = compositionLocalOf<ModSwitcher?> { null }

/** A switcher for [instance], read again whenever [reloadKey] changes (e.g. after comparing the instance). */
@Composable
fun rememberModSwitcher(
    instance: GameInstance?, reloadKey: Any?,
    gameRunning: (GameInstance) -> Boolean = { false }, launch: ((GameInstance) -> Boolean)? = null,
    notify: (String) -> Unit,
): ModSwitcher? {
    val scope = rememberCoroutineScope()
    val s = remember(instance?.gameDir) { instance?.let { i -> ModSwitcher(i, scope, notify, { gameRunning(i) }, launch?.let { l -> { l(i) } }) } }
    LaunchedEffect(s, reloadKey) { s?.reload() }
    LaunchedEffect(s) { s?.watchGame() }
    return s
}

/** "N mods need it" before switching a library off, "it needs N" before switching a mod on. */
@Composable
fun ModSwitchDialog(s: ModSwitcher) {
    val p = s.pending ?: return
    val extra = AppTheme.extra
    Modal({ s.pending = null }, width = 560.dp) {
        DialogTitle(
            if (p.on) S.enable(p.mod.name) else S.disable(p.mod.name),
            if (p.on) S.needsMods(p.extra.size)
            else S.modsNeedWont(p.extra.size),
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).slot()
            .verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            p.extra.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(m.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.file, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        DialogActions {
            BlockButton(variant = BlockVariant.Secondary, onClick = { s.pending = null }) { Text(S.cancel) }
            BlockButton(variant = BlockVariant.Secondary, onClick = {
                s.pending = null
                s.set(listOf(p.mod.file), p.on) { null }
            }) { Text(S.onlyP(p.mod.name), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val n = p.extra.size + 1
            BlockButton(variant = BlockVariant.Secondary, onClick = {
                s.pending = null
                s.set(listOf(p.mod.file) + p.extra.map { it.file }, p.on) { r ->
                    if (p.on) S.enabledMods(r.switched.size)
                    else S.disabledMods(r.switched.size)
                }
            }) { Text(if (p.on) S.enable(n) else S.disable(n)) }
        }
    }
}

/** The switch at the start of a mod row; nothing when the instance doesn't have [file]. */
@Composable
fun ModRowSwitch(file: String?) {
    val s = LocalModSwitcher.current ?: return
    val on = file?.let(s::isOn) ?: return
    val b = s.bisect
    if (b != null && file in b.files) {
        // the search decides: no hand switching, a word on where this mod stands instead
        val (tip, tag) = when {
            b.result != null && file in b.offFiles -> S.modBreaks to S.broken
            b.result != null -> S.modFine to null
            file in b.offFiles -> S.disabledTest to S.disabled
            file in b.suspectFiles -> S.stillBeing to S.testing
            else -> S.modFineIsnt to S.oK
        }
        WithTooltip(tip) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(on, {}, Modifier.testTag("switch:$file"), enabled = false)
                Text(tag.orEmpty(), Modifier.padding(start = 6.dp).width(BisectTagWidth).testTag("bisect:$file"), style = MaterialTheme.typography.labelSmall,
                    color = if (file in b.suspectFiles) AppTheme.extra.warning else AppTheme.extra.subtle, maxLines = 1)
            }
        }
        Spacer(Modifier.width(10.dp))
        return
    }
    WithTooltip(if (on) S.enabledClick(s.instance.name)
        else S.disabledClick(s.instance.name)) {
        Switch(on, { s.toggle(file) }, Modifier.testTag("switch:$file"), enabled = !s.busy)
    }
    // during a search the rows carry a word after the switch: keep the others in line
    if (b != null) Spacer(Modifier.width(BisectTagWidth + 6.dp))
    Spacer(Modifier.width(10.dp))
}

private val BisectTagWidth = 76.dp

/** Above the list: what's off, all back on, and what can't start. Nothing while all is on and fine. */
@Composable
fun ModSwitchBar(onShowOff: (() -> Unit)?) {
    val s = LocalModSwitcher.current ?: return
    // the search itself lives in Debug: here a line saying it runs, and the way there
    s.bisect?.let { b ->
        SurfaceCard(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (b.result == null) S.binarySearchStepMods(b.round)
                    else S.binarySearchDone, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                // Open Debug with the same × half as the top bar's Debug button: ends the session from here
                DebugSessionButton(s, onOpen = s.openDebug ?: {}) { IconLabel(dev.visualpakku.desktop.theme.Icons.Bug, S.openDebugger) }
            }
        }
        return
    }
    val extra = AppTheme.extra
    val off = s.mods?.values?.count { !it.on } ?: 0
    val (broken, fix) = s.brokenAndFix()
    if (off == 0 && broken.isEmpty()) return
    SurfaceCard(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (off > 0) Text(S.modsDisabledS(off, s.instance.name),
                    style = MaterialTheme.typography.bodyMedium)
                if (off > 0) Text(S.onlyInstanceTesting,
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                if (broken.isNotEmpty()) Text(S.modsMissing(broken.size, broken.first().first.name, broken.first().second.joinToString()), style = MaterialTheme.typography.bodySmall, color = extra.warning)
            }
            if (fix.isNotEmpty()) TextLink(S.enableMods(fix.size, fix.first().name), {
                s.set(fix.map { it.file }, true) { r -> S.enabledMods(r.switched.size) }
            })
            if (off > 0 && onShowOff != null) TextLink(S.showZeigen, onShowOff)
            if (s.offHere > 0) BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { s.allBackOn() }) {
                IconLabel(dev.visualpakku.desktop.theme.Icons.RotateCcw, S.enableAllAgain(s.offHere))
            }
        }
    }
}


// -- FINDING THE BROKEN MOD --

/** Opens the search setup; in the list's toolbar. Nothing while a search runs. */
@Composable
fun BisectButton() {
    val s = LocalModSwitcher.current ?: return
    if (s.bisect != null) return
    WithTooltip(S.findOut) {
        BlockButton(variant = BlockVariant.Secondary, enabled = s.complete && !s.busy, onClick = { s.bisectSetup = true }, modifier = Modifier.testTag("bisect-start")) {
            IconLabel(dev.visualpakku.desktop.theme.Icons.Search, S.binarySearch)
        }
    }
}

private fun startsFor(n: Int): Int { var k = 0; while ((1 shl k) < n) k++; return k + 1 }

private enum class TestWhich { ALL, SINCE, CHOOSE }

/** Asks which mods to test: all, the ones new since a saved version, or a hand-picked list. */
@Composable
fun BisectSetupDialog(s: ModSwitcher) {
    if (!s.bisectSetup) return
    val extra = AppTheme.extra
    val on = remember(s.mods) { s.mods?.values?.filter { it.on }.orEmpty() }
    var which by remember { mutableStateOf(TestWhich.ALL) }
    var since by remember { mutableStateOf<HistoryEntry?>(null) }
    var news by remember { mutableStateOf<Set<String>?>(null) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val canSince = s.versions.isNotEmpty() && s.filesAt != null
    val tested: Set<String> = when (which) {
        TestWhich.ALL -> on.map { it.file }.toSet()
        TestWhich.SINCE -> news.orEmpty()
        TestWhich.CHOOSE -> chosen
    }
    Modal({ s.bisectSetup = false }, width = 640.dp) {
        DialogTitle(S.binarySearch,
            S.visualPakkuDisables(s.instance.name))
        Text(S.which, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
        @Composable fun choice(w: TestWhich, label: String, hint: String) {
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { which = w; if (w == TestWhich.CHOOSE && chosen.isEmpty()) chosen = tested }
                .testTag("which:${w.name}"), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(which == w, null)
                Column(Modifier.padding(start = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            choice(TestWhich.ALL, S.allMods, S.modsEnabled(on.size))
            if (canSince) choice(TestWhich.SINCE, S.modsAdded,
                S.good)
            choice(TestWhich.CHOOSE, S.let, S.pickMods)
        }
        when (which) {
            TestWhich.ALL -> {}
            TestWhich.SINCE -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(S.savedVersion, style = MaterialTheme.typography.bodyMedium)
                    Select(since, s.versions, { "${it.subject} (${it.shortId})" }, { v ->
                        since = v
                        news = null
                        scope.launch { news = s.newSince(v.id).orEmpty() }
                    }, Modifier.weight(1f), placeholder = S.chooseVersion)
                }
                val n = news
                when {
                    since == null -> {}
                    n == null -> Text(S.lookingChanges, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    n.isEmpty() -> Text(S.noModsWere,
                        style = MaterialTheme.typography.bodySmall, color = extra.warning)
                    else -> ModNameList(on.filter { it.file in n }, header = S.modsWere(n.size))
                }
            }
            TestWhich.CHOOSE -> {
                SearchField(query, { query = it }, S.searchMods, Modifier.fillMaxWidth(), leadingIcon = dev.visualpakku.desktop.theme.Icons.Search)
                val shown = on.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) || it.file.contains(query, ignoreCase = true) }
                val shownPicked = shown.count { it.file in chosen }
                Column(Modifier.fillMaxWidth().slot()) {
                    // the usual header: one checkbox for everything shown, and how many are selected
                    Row(Modifier.fillMaxWidth().clickable {
                        chosen = if (shownPicked == shown.size) chosen - shown.map { it.file }.toSet() else chosen + shown.map { it.file }
                    }.padding(horizontal = 6.dp).testTag("choose-all"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(shown.isNotEmpty() && shownPicked == shown.size, null, partial = shownPicked in 1 until shown.size)
                        Text(if (query.isBlank()) S.selectAll else S.selectAllResults,
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(S.alsoRemoveCount(chosen.size, on.size),
                            Modifier.padding(end = 6.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                    androidx.compose.material3.HorizontalDivider(color = extra.subtle.copy(alpha = 0.2f))
                    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(vertical = 2.dp)) {
                        if (shown.isEmpty()) Text(S.noMods, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        shown.forEach { m ->
                            Row(Modifier.fillMaxWidth().clickable { chosen = if (m.file in chosen) chosen - m.file else chosen + m.file }
                                .padding(horizontal = 6.dp).testTag("choose:${m.file}"), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(m.file in chosen, null)
                                Text(m.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Text(when {
            tested.isEmpty() -> S.noModsSelected
            tested.size == 1 -> S.n1Mod
            else -> S.modsWill(tested.size, startsFor(tested.size))
        }, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        DialogActions {
            BlockButton(variant = BlockVariant.Secondary, onClick = { s.bisectSetup = false }) { Text(S.cancel) }
            BlockButton(enabled = tested.isNotEmpty() && !s.busy, onClick = { s.startBisect(tested) }) { Text(S.start) }
        }
    }
}

/** A short, scrolling list of mod names under a header. */
@Composable
private fun ModNameList(mods: List<InstalledMod>, header: String) {
    val extra = AppTheme.extra
    Text(header, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).slot()
        .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        mods.forEach { Text(it.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** The search above the mod list: this test, the game, the answers; or the result. */
@Composable
internal fun BisectBar(s: ModSwitcher, b: ModBisect) {
    val extra = AppTheme.extra
    val v = b.result
    SurfaceCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when (v) {
                    null -> if (b.confirming) S.binarySearchLast
                        else S.binarySearchStep(b.round)
                    is ModBisect.Verdict.Found -> S.these(b.blocks[v.block].size, b.blocks[v.block].joinToString { b.nameOf(it) })
                    ModBisect.Verdict.NotInSuspects -> S.noneTested
                    is ModBisect.Verdict.Unclear -> S.couldntFind
                }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (b.previous.isNotEmpty()) TextLink(S.revert, { s.undo() }, icon = dev.visualpakku.desktop.theme.Icons.Undo2, enabled = !s.busy)
                if (v == null) TextLink(S.stop, { s.finishBisect() }, enabled = !s.busy)
            }
            when (v) {
                null -> {
                    // where the search stands: what's off, and the steps so far as a small graph
                    Text(if (b.confirming) S.onlyDisabled(b.offFiles.joinToString { b.nameOf(it) })
                        else S.modsDisabledAbout(b.offFiles.size, b.candidates.sumOf { b.blocks[it].size }, b.startsLeft),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    StepBar(b)
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp), color = extra.subtle.copy(alpha = 0.18f))
                    // two steps, one after the other, each with its own action on the right
                    val tested = s.game == ModSwitcher.Game.ENDED
                    val canAnswer = !s.busy && s.game != ModSwitcher.Game.RUNNING
                    val prism = s.instance.launcher == dev.visualpakku.core.instances.LauncherKind.PRISM
                    BisectStep(1, S.testTesten, done = tested, active = !tested,
                        note = when (s.game) {
                            ModSwitcher.Game.WAITING -> if (prism) S.startGameCheck
                                else S.openStartCheck(s.instance.launcher.displayName, s.instance.name)
                            ModSwitcher.Game.RUNNING -> S.gameRunningClose
                            ModSwitcher.Game.ENDED -> S.gameWas
                        }) {
                        if (s.launch != null && s.game != ModSwitcher.Game.RUNNING) BlockButton(variant = if (tested) BlockVariant.Secondary else BlockVariant.Primary, enabled = !s.busy,
                            onClick = { if (!s.launch.invoke()) s.notifyLauncherOpened() }) {
                            IconLabel(dev.visualpakku.desktop.theme.Icons.Play, when {
                                !prism -> S.openS(s.instance.launcher.displayName)
                                tested -> S.startAgain
                                else -> S.startGame
                            })
                        }
                    }
                    if (s.crashes.isNotEmpty()) CrashCallout(s.crashes.first())
                    BisectStep(2, S.problemStillThere, done = false, active = tested,
                        note = if (s.game == ModSwitcher.Game.RUNNING) S.closeGame else null,
                        below = {
                            WithTooltip(S.ifCant) {
                                TextLink(S.cantTell, { s.answer(ModBisect.Answer.SKIP) }, enabled = canAnswer)
                            }
                        }) {
                        WithTooltip(S.problemStillHappens) {
                            BlockButton(variant = if (tested && s.crashes.isNotEmpty()) BlockVariant.Primary else BlockVariant.Secondary, enabled = canAnswer,
                                onClick = { s.answer(ModBisect.Answer.BROKEN) }) { Text(S.yes) }
                        }
                        WithTooltip(S.problemGone) {
                            BlockButton(variant = BlockVariant.Secondary, enabled = canAnswer, onClick = { s.answer(ModBisect.Answer.WORKS) }) { Text(S.no) }
                        }
                    }
                }
                is ModBisect.Verdict.Found -> {
                    val block = b.blocks[v.block]
                    Text(buildString {
                        append(S.foundAfter(b.previous.size))
                        if (block.size > 1) append(S.theseMods)
                        append(S.they(block.size))
                    }, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BlockButton(enabled = !s.busy, onClick = { s.finishBisect(keepOff = block) }) {
                            Text(S.keepThem(block.size))
                        }
                        BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { s.finishBisect() }) { Text(S.enableAllMods) }
                    }
                }
                ModBisect.Verdict.NotInSuspects -> {
                    Text(S.problemWas,
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    BlockButton(enabled = !s.busy, onClick = { s.finishBisect() }) { Text(S.enableAllMods) }
                }
                is ModBisect.Verdict.Unclear -> {
                    val files = v.blocks.flatMap { b.blocks[it] }
                    Text(S.too(files.joinToString { b.nameOf(it) }),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BlockButton(enabled = !s.busy, onClick = { s.finishBisect(keepOff = files) }) { Text(S.keepThese) }
                        BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { s.finishBisect() }) { Text(S.enableAllMods) }
                    }
                }
            }
            if (b.result != null) StepBar(b)
        }
    }
}

/** One numbered step of a search round: its number (a check once done), what to do, a note, and its actions on the right. */
@Composable
private fun BisectStep(n: Int, title: String, done: Boolean, active: Boolean, note: String?, below: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit) {
    val extra = AppTheme.extra
    val primary = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().testTag("bisect-step-$n"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(when { done -> primary.copy(alpha = 0.2f); active -> primary; else -> extra.subtle.copy(alpha = 0.2f) }),
            contentAlignment = Alignment.Center) {
            if (done) AppIcon(dev.visualpakku.desktop.theme.Icons.Check, primary, 14.dp)
            else Text("$n", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = if (active) MaterialTheme.colorScheme.onPrimary else extra.subtle)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (active || done) MaterialTheme.colorScheme.onSurface else extra.muted)
            note?.let { Text(it, Modifier.testTag("bisect-game"), style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
            below?.invoke()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** A crash during this step: set apart, so it is seen (the report's file name on its own line, in full on hover). */
@Composable
private fun CrashCallout(report: String) {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.warning.copy(alpha = 0.12f))
        .border(1.dp, extra.warning.copy(alpha = 0.45f), MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 10.dp)
        .testTag("bisect-crash"),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        androidx.compose.material3.Icon(dev.visualpakku.desktop.theme.Icons.TriangleAlert, null, Modifier.size(18.dp), tint = extra.warning)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(S.gameCrashedDas) }
                append(S.problemProbably)
            }, style = MaterialTheme.typography.bodyMedium, color = extra.warning)
            WithTooltip(report) {
                Text(report, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The search as a small graph: a bar a step, as tall as the mods still suspected at it. Steps taken are grey, this one is
 * green, the ones still to come (about how many, halving) are outlines. Each says its numbers on hover.
 */
@Composable
private fun StepBar(b: ModBisect) {
    val extra = AppTheme.extra
    val active = b.result == null
    val taken = b.previous.map { st -> st.candidates.sumOf { b.blocks[it].size } }
    val now = b.candidates.sumOf { b.blocks[it].size }
    val ahead = if (active) {
        var n = now
        List((b.startsLeft - 1).coerceAtLeast(0)) { n = ((n + 1) / 2).coerceAtLeast(1); n }
    } else emptyList()
    val most = (taken + now).maxOrNull()?.coerceAtLeast(1) ?: 1
    val primary = MaterialTheme.colorScheme.primary

    @Composable
    fun bar(count: Int, fill: androidx.compose.ui.graphics.Color?, outline: androidx.compose.ui.graphics.Color?, hint: String) {
        WithTooltip(hint) {
            Box(Modifier.width(14.dp).height((6 + 22 * count / most).dp).clip(MaterialTheme.shapes.small)
                .then(if (fill != null) Modifier.background(fill) else Modifier)
                .then(if (outline != null) Modifier.border(1.dp, outline, MaterialTheme.shapes.small) else Modifier))
        }
    }

    Row(Modifier.fillMaxWidth().padding(top = 4.dp).testTag("bisect-steps"), verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.height(28.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // what each answer was: the next step kept the mods that were off (gone), the ones that were on (still there), or the same (skipped)
            val outcomes = b.previous.mapIndexed { i, st ->
                val next = b.previous.getOrNull(i + 1)?.candidates ?: b.candidates
                when {
                    next == st.candidates -> ModBisect.Answer.SKIP
                    next.toSet() == st.off.toSet() -> ModBisect.Answer.WORKS
                    else -> ModBisect.Answer.BROKEN
                }
            }
            taken.forEachIndexed { i, n ->
                val o = outcomes[i]
                bar(n, when (o) { ModBisect.Answer.BROKEN -> extra.warning; ModBisect.Answer.WORKS -> primary; ModBisect.Answer.SKIP -> extra.muted }.copy(alpha = 0.75f), null,
                    S.stepModsQuestion(n, i + 1) + when (o) {
                        ModBisect.Answer.BROKEN -> S.problemStill
                        ModBisect.Answer.WORKS -> S.problem
                        ModBisect.Answer.SKIP -> S.skipped
                    })
            }
            bar(now, primary, null, if (active) S.stepMods(now)
                else S.resultMods(now))
            ahead.forEach { n ->
                bar(n, null, extra.subtle.copy(alpha = 0.6f), S.stillCome(n))
            }
        }
        Text(if (active) S.step(b.round, b.round + ahead.size)
            else S.doneSteps(taken.size),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}


/**
 * The debugger as a split button: [content] opens it, the attached × ends the session (asking what
 * happens to the disabled mods, [EndSessionDialog], hosted by the top bar's Debug button).
 */
@Composable
fun DebugSessionButton(s: ModSwitcher, onOpen: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    SplitButton(onClick = onOpen, onSecondary = { s.ending = true }, modifier = modifier.testTag("debug-chip"), secondaryEnabled = !s.busy,
        secondaryTooltip = S.endDots, showSecondary = s.sessionActive,
        secondary = { Box(Modifier.testTag("debug-end")) { AppIcon(dev.visualpakku.desktop.theme.Icons.X, size = 16.dp) } }, content = content)
}

/**
 * Ending a debug session from anywhere: what happens to the mods that are off right now.
 * All back on, or keep them off (a finished search keeps the broken mod off).
 */
@Composable
fun EndSessionDialog(s: ModSwitcher) {
    if (!s.ending) return
    val extra = AppTheme.extra
    val b = s.bisect
    val off = b?.offFiles?.toList() ?: s.mods?.values?.filter { it.offHere }?.map { it.file }.orEmpty()
    val name: (String) -> String = { f -> b?.nameOf(f) ?: s.mods?.get(f)?.name ?: f }
    val found = b?.result is ModBisect.Verdict.Found
    val close = { s.ending = false }
    Modal(close, width = 520.dp) {
        DialogTitle(S.endDebugging,
            when {
                off.isEmpty() -> S.allModsAlle
                found -> S.searchFound(off.size)
                else -> S.modsDisabledRight(off.size, s.instance.name)
            })
        if (off.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).slot()
            .verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            off.forEach { f -> Text(name(f), Modifier.padding(horizontal = 12.dp, vertical = 3.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (s.game == ModSwitcher.Game.RUNNING) Text(S.closeGameFirst, style = MaterialTheme.typography.bodySmall, color = extra.warning)
        Text(S.onlyChanges(s.instance.name),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        val can = !s.busy && s.game != ModSwitcher.Game.RUNNING
        DialogActions {
            BlockButton(variant = BlockVariant.Secondary, onClick = close) { Text(S.cancel) }
            if (off.isNotEmpty()) BlockButton(variant = if (found) BlockVariant.Primary else BlockVariant.Secondary, enabled = can, onClick = {
                close()
                // without a search there's nothing to stop: the switches simply stay as they are
                if (b != null) s.finishBisect(keepOff = off)
            }) { Text(S.keepThem(off.size)) }
            BlockButton(variant = if (found) BlockVariant.Secondary else BlockVariant.Primary, enabled = can || off.isEmpty(), onClick = {
                close()
                if (b != null) s.finishBisect() else s.allBackOn()
            }) { Text(if (off.isEmpty()) S.end else S.enableAll) }
        }
    }
}
