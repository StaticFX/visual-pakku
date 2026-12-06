package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
                notify(if (cause != null) tr("Minecraft crashed. Likely cause: $cause. Open Debug to see why.", "Minecraft ist abgestürzt. Wahrscheinliche Ursache: $cause. Öffne Debug für Details.")
                    else tr("Minecraft crashed. Open Debug to see why.", "Minecraft ist abgestürzt. Öffne Debug für Details."))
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

    fun notifyLauncherOpened() = notify(tr("${instance.launcher.displayName} is open. Start ${instance.name} there.", "${instance.launcher.displayName} ist offen. Starte ${instance.name} dort."))

    fun answer(a: ModBisect.Answer) { bisect?.let { step(it.answer(a)) } }
    fun undo() { bisect?.let { step(it.undo()) } }

    /** Switches the jars for [b]'s round and saves it. */
    private fun step(b: ModBisect) {
        if (busy) return
        if (game == Game.RUNNING) { notify(tr("Close the game first. Mods can't be turned on or off while it runs.", "Schließe zuerst das Spiel. Solange es läuft, lassen sich Mods nicht ein- oder ausschalten.")); return }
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
            else notify(if (keepOff.isEmpty()) tr("All mods are turned back on.", "Alle Mods sind wieder eingeschaltet.")
                else trn(keepOff.size, "${b.nameOf(keepOff.first())} stays turned off. All other mods are on again.",
                    "${keepOff.size} mods stay turned off. All other mods are on again.",
                    "${b.nameOf(keepOff.first())} bleibt aus. Alle anderen Mods sind wieder an.",
                    "${keepOff.size} Mods bleiben aus. Alle anderen Mods sind wieder an."))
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

private fun failedMsg(failed: List<String>) = trn(failed.size, "1 mod couldn't be switched (in use?): ${failed.first()}",
    "${failed.size} mods couldn't be switched (in use?).", "1 Mod konnte nicht geschaltet werden (in Benutzung?): ${failed.first()}",
    "${failed.size} Mods konnten nicht geschaltet werden (in Benutzung?).")

private fun switchedOn(n: Int) = trn(n, "Switched 1 mod back on.", "Switched $n mods back on.", "1 Mod wieder eingeschaltet.", "$n Mods wieder eingeschaltet.")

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
            if (p.on) tr("Switch on ${p.mod.name}", "${p.mod.name} einschalten") else tr("Switch off ${p.mod.name}", "${p.mod.name} ausschalten"),
            if (p.on) trn(p.extra.size, "It needs 1 mod that is off:", "It needs ${p.extra.size} mods that are off:", "Sie braucht 1 Mod, die aus ist:", "Sie braucht ${p.extra.size} Mods, die aus sind:")
            else trn(p.extra.size, "1 mod needs it and won't start without it:", "${p.extra.size} mods need it and won't start without it:",
                "1 Mod braucht sie und startet ohne nicht:", "${p.extra.size} Mods brauchen sie und starten ohne nicht:"),
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(MaterialTheme.shapes.medium).background(extra.slot)
            .verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            p.extra.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(m.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.file, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { s.pending = null }) { Text(tr("Cancel", "Abbrechen")) }
            BlockButton(variant = BlockVariant.Secondary, onClick = {
                s.pending = null
                s.set(listOf(p.mod.file), p.on) { null }
            }) { Text(tr("Only ${p.mod.name}", "Nur ${p.mod.name}"), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val n = p.extra.size + 1
            BlockButton(variant = BlockVariant.Secondary, onClick = {
                s.pending = null
                s.set(listOf(p.mod.file) + p.extra.map { it.file }, p.on) { r ->
                    if (p.on) trn(r.switched.size, "Switched 1 mod on.", "Switched ${r.switched.size} mods on.", "1 Mod eingeschaltet.", "${r.switched.size} Mods eingeschaltet.")
                    else trn(r.switched.size, "Switched 1 mod off.", "Switched ${r.switched.size} mods off.", "1 Mod ausgeschaltet.", "${r.switched.size} Mods ausgeschaltet.")
                }
            }) { Text(if (p.on) tr("Switch on $n", "$n einschalten") else tr("Switch off $n", "$n ausschalten")) }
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
            b.result != null && file in b.offFiles -> tr("This mod breaks the game. It is turned off now.", "Diese Mod macht das Spiel kaputt. Sie ist jetzt aus.") to tr("Broken", "Kaputt")
            b.result != null -> tr("This mod is fine.", "Diese Mod ist in Ordnung.") to null
            file in b.offFiles -> tr("Turned off for this test.", "Für diesen Test ausgeschaltet.") to tr("Off", "Aus")
            file in b.suspectFiles -> tr("Still being tested. It stays on for this test.", "Wird noch getestet. Bleibt für diesen Test an.") to tr("Testing", "Im Test")
            else -> tr("This mod is fine. It isn't tested anymore.", "Diese Mod ist in Ordnung. Sie wird nicht mehr getestet.") to tr("OK", "OK")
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
    WithTooltip(if (on) tr("On in ${s.instance.name}. Click to switch off there (the pack stays as it is).", "An in ${s.instance.name}. Klicken zum Ausschalten dort (das Pack bleibt, wie es ist).")
        else tr("Off in ${s.instance.name}. Click to switch on.", "Aus in ${s.instance.name}. Klicken zum Einschalten.")) {
        Switch(on, { s.toggle(file) }, Modifier.testTag("switch:$file"), enabled = !s.busy)
    }
    // during a search the rows carry a word after the switch: keep the others in line
    if (b != null) Spacer(Modifier.width(BisectTagWidth + 6.dp))
    Spacer(Modifier.width(10.dp))
}

private val BisectTagWidth = 64.dp

/** Above the list: what's off, all back on, and what can't start. Nothing while all is on and fine. */
@Composable
fun ModSwitchBar(onShowOff: (() -> Unit)?) {
    val s = LocalModSwitcher.current ?: return
    // the search itself lives in Debug: here a line saying it runs, and the way there
    s.bisect?.let { b ->
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(MaterialTheme.shapes.medium).background(AppTheme.extra.slot).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (b.result == null) tr("Binary search: step ${b.round}. Mods marked \"Off\" are turned off for it.", "Binäre Suche: Schritt ${b.round}. Mods mit \"Aus\" sind dafür ausgeschaltet.")
                else tr("The binary search is done.", "Die binäre Suche ist fertig."), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            s.openDebug?.let { open -> BlockButton(variant = BlockVariant.Secondary, onClick = open) { IconLabel(dev.visualpakku.desktop.theme.Icons.Bug, tr("Open Debug", "Debug öffnen")) } }
        }
        return
    }
    val extra = AppTheme.extra
    val off = s.mods?.values?.count { !it.on } ?: 0
    val (broken, fix) = s.brokenAndFix()
    if (off == 0 && broken.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(MaterialTheme.shapes.medium).background(extra.slot).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (off > 0) Text(trn(off, "1 mod off in ${s.instance.name}", "$off mods off in ${s.instance.name}", "1 Mod aus in ${s.instance.name}", "$off Mods aus in ${s.instance.name}"),
                style = MaterialTheme.typography.bodyMedium)
            if (off > 0) Text(tr("Only in this instance, for testing. Not part of the pack, nothing to save or upload.",
                "Nur in dieser Instanz, zum Testen. Nicht Teil des Packs, nichts zu sichern oder hochzuladen."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            if (broken.isNotEmpty()) Text(trn(broken.size,
                "${broken.first().first.name} is missing ${broken.first().second.joinToString()}. The game won't start.",
                "${broken.size} mods are missing a dependency. The game won't start.",
                "${broken.first().first.name} fehlt ${broken.first().second.joinToString()}. Das Spiel startet nicht.",
                "${broken.size} Mods fehlt eine Abhängigkeit. Das Spiel startet nicht."), style = MaterialTheme.typography.bodySmall, color = extra.warning)
        }
        if (fix.isNotEmpty()) TextLink(trn(fix.size, "Switch on ${fix.first().name}", "Switch on ${fix.size} mods", "${fix.first().name} einschalten", "${fix.size} Mods einschalten"), {
            s.set(fix.map { it.file }, true) { r -> trn(r.switched.size, "Switched 1 mod on.", "Switched ${r.switched.size} mods on.", "1 Mod eingeschaltet.", "${r.switched.size} Mods eingeschaltet.") }
        })
        if (off > 0 && onShowOff != null) TextLink(tr("Show", "Zeigen"), onShowOff)
        if (s.offHere > 0) BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { s.allBackOn() }) {
            IconLabel(dev.visualpakku.desktop.theme.Icons.RotateCcw, tr("All back on (${s.offHere})", "Alle wieder an (${s.offHere})"))
        }
    }
}


// -- FINDING THE BROKEN MOD --

/** Opens the search setup; in the list's toolbar. Nothing while a search runs. */
@Composable
fun BisectButton() {
    val s = LocalModSwitcher.current ?: return
    if (s.bisect != null) return
    WithTooltip(tr("Find out which mod breaks your game by turning mods off and on for you.",
        "Herausfinden, welche Mod dein Spiel kaputt macht. Mods werden dafür für dich aus- und eingeschaltet.")) {
        BlockButton(variant = BlockVariant.Secondary, enabled = s.complete && !s.busy, onClick = { s.bisectSetup = true }, modifier = Modifier.testTag("bisect-start")) {
            IconLabel(dev.visualpakku.desktop.theme.Icons.Search, tr("Binary search", "Binäre Suche"))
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
        DialogTitle(tr("Binary search", "Binäre Suche"),
            tr("Visual Pakku turns off half of the mods in ${s.instance.name}. Then you start the game and say whether the problem is still there. " +
                "This repeats until only one mod is left. Afterwards, your mods are turned back on.",
                "Visual Pakku schaltet die Hälfte der Mods in ${s.instance.name} aus. Dann startest du das Spiel und sagst, ob der Fehler noch da ist. " +
                "Das wiederholt sich, bis nur noch eine Mod übrig ist. Danach werden deine Mods wieder eingeschaltet."))
        Text(tr("Which mods should be tested?", "Welche Mods sollen getestet werden?"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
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
            choice(TestWhich.ALL, tr("All mods", "Alle Mods"), trn(on.size, "1 mod that is turned on.", "The ${on.size} mods that are turned on.", "1 Mod, die an ist.", "Die ${on.size} Mods, die an sind."))
            if (canSince) choice(TestWhich.SINCE, tr("Mods added or updated since a saved version", "Mods, die seit einer gespeicherten Version neu oder aktualisiert sind"),
                tr("Good when the game broke after you added or updated mods.", "Gut, wenn das Spiel kaputt ist, seit du Mods hinzugefügt oder aktualisiert hast."))
            choice(TestWhich.CHOOSE, tr("Let me choose", "Selbst auswählen"), tr("Pick the mods yourself.", "Wähle die Mods selbst aus."))
        }
        when (which) {
            TestWhich.ALL -> {}
            TestWhich.SINCE -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Saved version:", "Gespeicherte Version:"), style = MaterialTheme.typography.bodyMedium)
                    Select(since, s.versions, { "${it.subject} (${it.shortId})" }, { v ->
                        since = v
                        news = null
                        scope.launch { news = s.newSince(v.id).orEmpty() }
                    }, Modifier.weight(1f), placeholder = tr("Choose a version", "Version wählen"))
                }
                val n = news
                when {
                    since == null -> {}
                    n == null -> Text(tr("Looking for changes …", "Suche Änderungen …"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    n.isEmpty() -> Text(tr("No mods were added or updated since this version.", "Seit dieser Version wurden keine Mods hinzugefügt oder aktualisiert."),
                        style = MaterialTheme.typography.bodySmall, color = extra.warning)
                    else -> ModNameList(on.filter { it.file in n }, header = trn(n.size, "1 mod was added or updated:", "${n.size} mods were added or updated:",
                        "1 Mod ist neu oder aktualisiert:", "${n.size} Mods sind neu oder aktualisiert:"))
                }
            }
            TestWhich.CHOOSE -> {
                SearchField(query, { query = it }, tr("Search mods", "Mods durchsuchen"), Modifier.fillMaxWidth(), leadingIcon = dev.visualpakku.desktop.theme.Icons.Search)
                val shown = on.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) || it.file.contains(query, ignoreCase = true) }
                val shownPicked = shown.count { it.file in chosen }
                Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.slot)) {
                    // the usual header: one checkbox for everything shown, and how many are selected
                    Row(Modifier.fillMaxWidth().clickable {
                        chosen = if (shownPicked == shown.size) chosen - shown.map { it.file }.toSet() else chosen + shown.map { it.file }
                    }.padding(horizontal = 6.dp).testTag("choose-all"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(shown.isNotEmpty() && shownPicked == shown.size, null, partial = shownPicked in 1 until shown.size)
                        Text(if (query.isBlank()) tr("Select all", "Alle auswählen") else tr("Select all results", "Alle Treffer auswählen"),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(tr("${chosen.size} of ${on.size} selected", "${chosen.size} von ${on.size} ausgewählt"),
                            Modifier.padding(end = 6.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                    androidx.compose.material3.HorizontalDivider(color = extra.subtle.copy(alpha = 0.2f))
                    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(vertical = 2.dp)) {
                        if (shown.isEmpty()) Text(tr("No mods match.", "Keine Mods gefunden."), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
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
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(when {
                tested.isEmpty() -> tr("No mods selected.", "Keine Mods ausgewählt.")
                tested.size == 1 -> tr("1 mod will be tested. This takes 1 game start.", "1 Mod wird getestet. Dafür ist 1 Spielstart nötig.")
                else -> tr("${tested.size} mods will be tested. This takes about ${startsFor(tested.size)} game starts.",
                    "${tested.size} Mods werden getestet. Dafür sind etwa ${startsFor(tested.size)} Spielstarts nötig.")
            }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            BlockButton(variant = BlockVariant.Secondary, onClick = { s.bisectSetup = false }) { Text(tr("Cancel", "Abbrechen")) }
            BlockButton(enabled = tested.isNotEmpty() && !s.busy, onClick = { s.startBisect(tested) }) { Text(tr("Start", "Starten")) }
        }
    }
}

/** A short, scrolling list of mod names under a header. */
@Composable
private fun ModNameList(mods: List<InstalledMod>, header: String) {
    val extra = AppTheme.extra
    Text(header, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(MaterialTheme.shapes.medium).background(extra.slot)
        .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        mods.forEach { Text(it.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** The search above the mod list: this test, the game, the answers; or the result. */
@Composable
internal fun BisectBar(s: ModSwitcher, b: ModBisect) {
    val extra = AppTheme.extra
    val v = b.result
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.slot).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(when (v) {
                null -> if (b.confirming) tr("Binary search: last step", "Binäre Suche: letzter Schritt")
                    else tr("Binary search: step ${b.round}", "Binäre Suche: Schritt ${b.round}")
                is ModBisect.Verdict.Found -> trn(b.blocks[v.block].size, "This mod breaks your game: ${b.blocks[v.block].joinToString { b.nameOf(it) }}",
                    "These mods break your game: ${b.blocks[v.block].joinToString { b.nameOf(it) }}",
                    "Diese Mod macht dein Spiel kaputt: ${b.blocks[v.block].joinToString { b.nameOf(it) }}",
                    "Diese Mods machen dein Spiel kaputt: ${b.blocks[v.block].joinToString { b.nameOf(it) }}")
                ModBisect.Verdict.NotInSuspects -> tr("None of the tested mods cause the problem", "Keine der getesteten Mods verursacht den Fehler")
                is ModBisect.Verdict.Unclear -> tr("Couldn't find one single mod", "Keine einzelne Mod gefunden")
            }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (b.previous.isNotEmpty()) TextLink(tr("Revert to last step", "Zum letzten Schritt zurück"), { s.undo() }, icon = dev.visualpakku.desktop.theme.Icons.Undo2, enabled = !s.busy)
            if (v == null) TextLink(tr("Stop", "Abbrechen"), { s.finishBisect() }, enabled = !s.busy)
        }
        when (v) {
            null -> {
                // where the search stands: what's off, and the steps so far as a small graph
                Text(if (b.confirming) tr("Only ${b.offFiles.joinToString { b.nameOf(it) }} is turned off. If the problem is gone, this mod causes it.",
                        "Nur ${b.offFiles.joinToString { b.nameOf(it) }} ist aus. Ist der Fehler weg, liegt es an dieser Mod.")
                    else tr("${b.offFiles.size} of ${b.candidates.sumOf { b.blocks[it].size }} mods are turned off. About ${b.startsLeft} game starts left.",
                        "${b.offFiles.size} von ${b.candidates.sumOf { b.blocks[it].size }} Mods sind aus. Noch etwa ${b.startsLeft} Spielstarts."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                StepBar(b)
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp), color = extra.subtle.copy(alpha = 0.18f))
                // two steps, one after the other, each with its own action on the right
                val tested = s.game == ModSwitcher.Game.ENDED
                val canAnswer = !s.busy && s.game != ModSwitcher.Game.RUNNING
                val prism = s.instance.launcher == dev.visualpakku.core.instances.LauncherKind.PRISM
                BisectStep(1, tr("Test it", "Testen"), done = tested, active = !tested,
                    note = when (s.game) {
                        ModSwitcher.Game.WAITING -> if (prism) tr("Start the game and check if the problem is still there.", "Starte das Spiel und schau, ob der Fehler noch da ist.")
                            else tr("Open ${s.instance.launcher.displayName}, start ${s.instance.name} and check if the problem is still there.",
                                "Öffne ${s.instance.launcher.displayName}, starte ${s.instance.name} und schau, ob der Fehler noch da ist.")
                        ModSwitcher.Game.RUNNING -> tr("The game is running. Close it when you know.", "Das Spiel läuft. Schließe es, wenn du es weißt.")
                        ModSwitcher.Game.ENDED -> tr("The game was closed.", "Das Spiel wurde geschlossen.")
                    }) {
                    if (s.launch != null && s.game != ModSwitcher.Game.RUNNING) BlockButton(variant = if (tested) BlockVariant.Secondary else BlockVariant.Primary, enabled = !s.busy,
                        onClick = { if (!s.launch.invoke()) s.notifyLauncherOpened() }) {
                        IconLabel(dev.visualpakku.desktop.theme.Icons.Play, when {
                            !prism -> tr("Open ${s.instance.launcher.displayName}", "${s.instance.launcher.displayName} öffnen")
                            tested -> tr("Start again", "Erneut starten")
                            else -> tr("Start the game", "Spiel starten")
                        })
                    }
                }
                if (s.crashes.isNotEmpty()) CrashCallout(s.crashes.first())
                BisectStep(2, tr("Is the problem still there?", "Ist der Fehler noch da?"), done = false, active = tested,
                    note = if (s.game == ModSwitcher.Game.RUNNING) tr("Close the game to answer.", "Schließe das Spiel, um zu antworten.") else null,
                    below = {
                        WithTooltip(tr("If you can't tell, for example because the game broke for a different reason. Visual Pakku then tests other mods.",
                            "Wenn du es nicht sagen kannst, zum Beispiel weil das Spiel aus einem anderen Grund kaputt war. Visual Pakku testet dann andere Mods.")) {
                            TextLink(tr("Can't tell? Skip this step", "Unklar? Schritt überspringen"), { s.answer(ModBisect.Answer.SKIP) }, enabled = canAnswer)
                        }
                    }) {
                    WithTooltip(tr("The problem still happens with these mods off: it's in the mods that are on.", "Der Fehler passiert auch mit diesen Mods aus: Er steckt in den Mods, die an sind.")) {
                        BlockButton(variant = if (tested && s.crashes.isNotEmpty()) BlockVariant.Primary else BlockVariant.Secondary, enabled = canAnswer,
                            onClick = { s.answer(ModBisect.Answer.BROKEN) }) { Text(tr("Yes", "Ja")) }
                    }
                    WithTooltip(tr("The problem is gone with these mods off: it's in one of them.", "Der Fehler ist mit diesen Mods aus weg: Er steckt in einer davon.")) {
                        BlockButton(variant = BlockVariant.Secondary, enabled = canAnswer, onClick = { s.answer(ModBisect.Answer.WORKS) }) { Text(tr("No", "Nein")) }
                    }
                }
            }
            is ModBisect.Verdict.Found -> {
                val block = b.blocks[v.block]
                Text(buildString {
                    append(trn(b.previous.size, "Found after 1 game start.", "Found after ${b.previous.size} game starts.", "Nach 1 Spielstart gefunden.", "Nach ${b.previous.size} Spielstarts gefunden."))
                    if (block.size > 1) append(tr(" These mods need each other, so they were tested together.", " Diese Mods brauchen einander, darum wurden sie zusammen getestet."))
                    append(trn(block.size, " It is turned off now, all other mods are on again.", " They are turned off now, all other mods are on again.",
                        " Sie ist jetzt aus, alle anderen Mods sind wieder an.", " Sie sind jetzt aus, alle anderen Mods sind wieder an."))
                }, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BlockButton(enabled = !s.busy, onClick = { s.finishBisect(keepOff = block) }) {
                        Text(trn(block.size, "Keep it turned off", "Keep them turned off", "Ausgeschaltet lassen", "Ausgeschaltet lassen"))
                    }
                    BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { s.finishBisect() }) { Text(tr("Turn all mods back on", "Alle Mods wieder einschalten")) }
                }
            }
            ModBisect.Verdict.NotInSuspects -> {
                Text(tr("The problem was still there with all of them turned off. It is caused by another mod, a config file, or the world.",
                    "Der Fehler war auch mit allen ausgeschaltet noch da. Er kommt von einer anderen Mod, einer Config-Datei oder der Welt."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                BlockButton(enabled = !s.busy, onClick = { s.finishBisect() }) { Text(tr("Turn all mods back on", "Alle Mods wieder einschalten")) }
            }
            is ModBisect.Verdict.Unclear -> {
                val files = v.blocks.flatMap { b.blocks[it] }
                Text(tr("Too many steps were skipped. It is one of these mods: ${files.joinToString { b.nameOf(it) }}",
                    "Zu viele Schritte wurden übersprungen. Es ist eine dieser Mods: ${files.joinToString { b.nameOf(it) }}"),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BlockButton(enabled = !s.busy, onClick = { s.finishBisect(keepOff = files) }) { Text(tr("Keep these turned off", "Diese ausgeschaltet lassen")) }
                    BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { s.finishBisect() }) { Text(tr("Turn all mods back on", "Alle Mods wieder einschalten")) }
                }
            }
        }
        if (b.result != null) StepBar(b)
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
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(tr("The game crashed.", "Das Spiel ist abgestürzt.")) }
                append(tr(" The problem is probably still there.", " Der Fehler ist wahrscheinlich noch da."))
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
                bar(n, when (o) { ModBisect.Answer.BROKEN -> extra.warning; ModBisect.Answer.WORKS -> androidx.compose.ui.graphics.Color(0xFF7BC96F); ModBisect.Answer.SKIP -> extra.muted }.copy(alpha = 0.75f), null,
                    trn(n, "Step ${i + 1}: 1 mod in question, ", "Step ${i + 1}: $n mods in question, ", "Schritt ${i + 1}: 1 Mod in Frage, ", "Schritt ${i + 1}: $n Mods in Frage, ") + when (o) {
                        ModBisect.Answer.BROKEN -> tr("problem still there", "Fehler noch da")
                        ModBisect.Answer.WORKS -> tr("problem gone", "Fehler weg")
                        ModBisect.Answer.SKIP -> tr("skipped", "übersprungen")
                    })
            }
            bar(now, primary, null, if (active) trn(now, "This step: 1 mod in question", "This step: $now mods in question",
                    "Dieser Schritt: 1 Mod in Frage", "Dieser Schritt: $now Mods in Frage")
                else trn(now, "Result: 1 mod", "Result: $now mods", "Ergebnis: 1 Mod", "Ergebnis: $now Mods"))
            ahead.forEach { n ->
                bar(n, null, extra.subtle.copy(alpha = 0.6f), trn(n, "Still to come: about 1 mod left", "Still to come: about $n mods left",
                    "Kommt noch: etwa 1 Mod übrig", "Kommt noch: etwa $n Mods übrig"))
            }
        }
        Text(if (active) tr("Step ${b.round} of about ${b.round + ahead.size}", "Schritt ${b.round} von etwa ${b.round + ahead.size}")
            else trn(taken.size, "Done in 1 step", "Done in ${taken.size} steps", "Fertig in 1 Schritt", "Fertig in ${taken.size} Schritten"),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}
