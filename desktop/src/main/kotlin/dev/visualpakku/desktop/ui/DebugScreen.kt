package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import dev.visualpakku.core.debug.LogEntries
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.debug.CrashAnalyzer
import dev.visualpakku.core.debug.GameLogs
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Where the log viewer reads from: the running game's log, or one crash report. */
private sealed interface LogSource {
    data object Game : LogSource
    data class Crash(val report: GameLogs.CrashReport) : LogSource
}

private enum class LogFilter { ALL, WARN, ERROR }

private enum class DetailTab { CRASH, LOG }

/**
 * Everything for finding out why the game doesn't work, in one place: is it running, the last crash and
 * its likely cause, the search for the broken mod, and the log.
 */
@Composable
fun DebugScreen(
    s: ModSwitcher,
    details: PackDetails,
    onClose: () -> Unit,
    onChangeVersion: (ProjectEntry) -> Unit,
    onReveal: (Path) -> Unit,
    onOpenFile: (Path) -> Unit,
    /** Show the "How it works" guide (until it's closed once). */
    guide: Boolean = false,
    onCloseGuide: () -> Unit = {},
) {
    var source by remember { mutableStateOf<LogSource>(LogSource.Game) }
    // the newest crash and what it says, shared by the status panel and the crash card
    val latest = s.reports.firstOrNull()
    val latestAnalysis by produceState<CrashAnalyzer.Analysis?>(null, latest, s.complete) { value = latest?.let { s.analyze(it) } }
    // a crash counts as what happened last when the game's log stopped around it (no later run since)
    val logStamp by produceState(0L, s.reports, s.running) {
        value = withContext(Dispatchers.IO) { runCatching { Files.getLastModifiedTime(GameLogs.latestLog(s.instance.gameDir)).toMillis() }.getOrDefault(0L) }
    }
    val freshCrash = latest?.takeIf { !s.running && logStamp - it.modifiedMillis < 120_000 }
    // looked at: the top bar stops calling attention to the crash
    LaunchedEffect(s.reports.firstOrNull()?.name) { s.crashNotice = false }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        ScreenHeader(details.summary.name, onClose, tr("Debug", "Debug"), context = {
            Text(tr("${s.instance.name} in ${s.instance.launcher.displayName}", "${s.instance.name} in ${s.instance.launcher.displayName}"),
                Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.subtle)
        })
        Spacer(Modifier.height(16.dp))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > 1050.dp
            val left = @Composable { m: Modifier, withCrash: Boolean ->
                Column(m, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (guide) GuideCard(onCloseGuide)
                    // a running search is the thing to do; otherwise one sentence on where things stand and the next step
                    s.bisect?.let { BisectBar(s, it) } ?: StatusPanel(s, details, freshCrash, latestAnalysis.takeIf { freshCrash != null }, onChangeVersion)
                    if (withCrash && s.reports.isNotEmpty()) CrashCard(s, details, onChangeVersion, onShowReport = { source = LogSource.Crash(it) }, onOpenFile = onOpenFile)
                    if (s.bisect == null) { SearchCard(s); ModSwitchBar(onShowOff = null) }
                }
            }
            if (wide) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                left(Modifier.weight(0.44f).fillMaxHeight().verticalScroll(rememberScrollState()), false)
                // the right side: the crash (when there is one) and the log, as tabs; a new crash opens its tab
                var tab by remember { mutableStateOf(if (freshCrash != null) DetailTab.CRASH else DetailTab.LOG) }
                LaunchedEffect(latest?.name) { if (latest != null && freshCrash != null) tab = DetailTab.CRASH }
                LaunchedEffect(source) { if (source is LogSource.Crash) tab = DetailTab.LOG }
                Column(Modifier.weight(0.56f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.reports.isNotEmpty()) Segmented(DetailTab.entries, tab, { t ->
                        when (t) { DetailTab.CRASH -> tr("Crash", "Absturz"); DetailTab.LOG -> tr("Log", "Log") }
                    }, { tab = it }, color = { t -> if (t == DetailTab.CRASH) AppTheme.extra.warning else MaterialTheme.colorScheme.onSurface })
                    if (tab == DetailTab.CRASH && s.reports.isNotEmpty())
                        Box(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                            CrashCard(s, details, onChangeVersion, onShowReport = { source = LogSource.Crash(it) }, onOpenFile = onOpenFile, large = true)
                        }
                    else LogCard(s, source, { source = it }, onReveal, Modifier.fillMaxWidth().weight(1f))
                }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                left(Modifier.fillMaxWidth(), true)
                // no scroll area inside the scrolling page until asked for: the log opens on demand
                var logOpen by remember { mutableStateOf(false) }
                LaunchedEffect(source) { if (source is LogSource.Crash) logOpen = true }
                if (logOpen) LogCard(s, source, { source = it }, onReveal, Modifier.fillMaxWidth().height(520.dp))
                else Section(tr("Log", "Log"), trailing = { TextLink(tr("Show log", "Log zeigen"), { logOpen = true }, icon = Icons.ChevronDown) }) {
                    Text(tr("Everything the game writes while it runs. Useful when the cause above isn't clear.",
                        "Alles, was das Spiel beim Laufen schreibt. Hilfreich, wenn die Ursache oben nicht klar ist."),
                        style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                }
            }
        }
    }
    BisectSetupDialog(s)
    ModSwitchDialog(s)
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, large: Boolean = false, trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.extra.slot).then(modifier)
        .padding(start = if (large) 20.dp else 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(if (large) 10.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.weight(1f), style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
            trailing()
        }
        content()
    }
}

private fun whenText(millis: Long): String {
    val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val time = t.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when (t.toLocalDate()) {
        LocalDate.now() -> tr("today at $time", "heute um $time")
        LocalDate.now().minusDays(1) -> tr("yesterday at $time", "gestern um $time")
        else -> t.format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))
    }
}

/** "How it works": the three steps, until closed once. */
@Composable
private fun GuideCard(onClose: () -> Unit) {
    val extra = AppTheme.extra
    Section(tr("How debugging works", "So funktioniert Debuggen"), trailing = { BlockButton(onClick = onClose, variant = BlockVariant.Secondary) { Text(tr("Okay", "Okay")) } }) {
        listOf(
            tr("Start the game from here. Visual Pakku watches it.", "Starte das Spiel von hier. Visual Pakku beobachtet es."),
            tr("If it crashes, the likely cause shows up here, with a way to fix or test it.", "Stürzt es ab, steht hier die wahrscheinliche Ursache, mit einem Weg, sie zu beheben oder zu testen."),
            tr("If the cause isn't clear, a binary search narrows it down for you.", "Ist die Ursache nicht klar, grenzt eine binäre Suche sie für dich ein."),
        ).forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Text(step, style = MaterialTheme.typography.bodyMedium, color = extra.muted)
            }
        }
        Text(tr("Nothing here changes your pack. Mods you turn off are only off in this instance, and you can turn them back on anytime.",
            "Nichts hier ändert dein Pack. Ausgeschaltete Mods sind nur in dieser Instanz aus, und du kannst sie jederzeit wieder einschalten."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}

/**
 * Where things stand, in one sentence, with the one next step: start the game; after a crash, deal with
 * its likely cause; after turning a mod off, start again to see if that was it.
 */
@Composable
private fun StatusPanel(s: ModSwitcher, details: PackDetails, crash: GameLogs.CrashReport?, analysis: CrashAnalyzer.Analysis?, onChangeVersion: (ProjectEntry) -> Unit) {
    val extra = AppTheme.extra
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s.running) { while (s.running) { now = System.currentTimeMillis(); delay(15_000) } }
    val prism = s.instance.launcher == dev.visualpakku.core.instances.LauncherKind.PRISM
    val startLabel = if (prism) tr("Start the game", "Spiel starten") else tr("Open ${s.instance.launcher.displayName}", "${s.instance.launcher.displayName} öffnen")
    val start: () -> Unit = { s.launch?.let { if (!it()) s.notifyLauncherOpened() } }
    val top = analysis?.suspects?.firstOrNull { it.confidence != CrashAnalyzer.Confidence.LOW }
    val topOn = top?.file?.let(s::isOn)

    // what to say and what to offer, by situation
    data class Status(val tone: Color, val title: String, val text: String, val primary: Pair<String, () -> Unit>?, val secondary: Pair<String, () -> Unit>? = null)
    val st = when {
        s.running -> Status(Color(0xFF7BC96F),
            s.runningSince?.let { since -> ((now - since) / 60_000).toInt().let { m -> if (m < 1) tr("The game is running", "Das Spiel läuft") else trn(m, "The game has been running for 1 minute", "The game has been running for $m minutes", "Das Spiel läuft seit 1 Minute", "Das Spiel läuft seit $m Minuten") } }
                ?: tr("The game is running", "Das Spiel läuft"),
            tr("If it crashes, you'll see the likely cause here right away.", "Stürzt es ab, siehst du hier sofort die wahrscheinliche Ursache."), null)
        crash != null && analysis == null -> Status(extra.warning, tr("The game crashed", "Das Spiel ist abgestürzt"), tr("Reading the crash report …", "Lese den Absturzbericht …"), null)
        top != null && topOn == true -> Status(extra.warning, tr("The game crashed. Likely cause: ${top.name}", "Das Spiel ist abgestürzt. Wahrscheinliche Ursache: ${top.name}"),
            top.reason + " " + tr("Turn it off and start again to check.", "Schalte sie aus und starte neu, um es zu prüfen."),
            tr("Turn off ${top.name} and test", "${top.name} ausschalten und testen") to { top.file?.let(s::toggle); Unit },
            details.projects.firstOrNull { it.fileName == top.file && !it.isLocal }?.let { e -> tr("Change version instead", "Stattdessen Version ändern") to { onChangeVersion(e) } })
        top != null && topOn == false -> Status(MaterialTheme.colorScheme.primary, tr("${top.name} is turned off for testing", "${top.name} ist zum Testen ausgeschaltet"),
            tr("Start the game. If it works now, ${top.name} caused the crash. It's only off in this instance, and you can turn it back on anytime.",
                "Starte das Spiel. Läuft es jetzt, war ${top.name} schuld. Sie ist nur in dieser Instanz aus, und du kannst sie jederzeit wieder einschalten."),
            if (s.launch != null) startLabel to start else null,
            tr("Turn ${top.name} back on", "${top.name} wieder einschalten") to { top.file?.let(s::toggle); Unit })
        crash != null -> Status(extra.warning, tr("The game crashed, but the cause isn't clear", "Das Spiel ist abgestürzt, aber die Ursache ist nicht klar"),
            (analysis?.summary?.let { "$it " } ?: "") + tr("A binary search tests your mods in halves until it finds the one.", "Eine binäre Suche testet deine Mods in Hälften, bis sie die eine findet."),
            tr("Start binary search", "Binäre Suche starten") to { s.bisectSetup = true },
            if (s.launch != null) startLabel to start else null)
        else -> Status(extra.subtle, tr("Start the game to test your pack", "Starte das Spiel, um dein Pack zu testen"),
            if (prism) tr("If it crashes, the likely cause shows up here.", "Stürzt es ab, steht hier die wahrscheinliche Ursache.")
            else tr("${s.instance.launcher.displayName} can't be started from here: open it and start ${s.instance.name} there. If it crashes, the likely cause shows up here.",
                "${s.instance.launcher.displayName} lässt sich nicht von hier starten: Öffne ihn und starte ${s.instance.name} dort. Stürzt es ab, steht hier die wahrscheinliche Ursache."),
            if (s.launch != null) startLabel to start else null)
    }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.slot)
        .drawBehind { drawRect(st.tone, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }
        .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp).testTag("debug-status"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(st.tone))
            Text(st.title, Modifier.testTag("debug-game"), style = MaterialTheme.typography.titleMedium)
        }
        Text(st.text, style = MaterialTheme.typography.bodyMedium, color = extra.muted)
        if (st.primary != null || st.secondary != null) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            st.primary?.let { (label, go) ->
                BlockButton(enabled = !s.busy, onClick = go) {
                    if (label == startLabel) IconLabel(Icons.Play, label) else Text(label)
                }
            }
            st.secondary?.let { (label, go) -> BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = go) {
                if (label == startLabel) IconLabel(Icons.Play, label) else Text(label)
            } }
        }
    }
}

@Composable
private fun CrashCard(
    s: ModSwitcher, details: PackDetails, onChangeVersion: (ProjectEntry) -> Unit,
    onShowReport: (GameLogs.CrashReport) -> Unit, onOpenFile: (Path) -> Unit,
    /** On the big side: a warning edge and larger type, so it stands out. */
    large: Boolean = false,
) {
    val extra = AppTheme.extra
    val reports = s.reports
    var picked by remember { mutableStateOf<String?>(null) }
    // a new crash comes to the front by itself
    LaunchedEffect(reports.firstOrNull()?.name) { picked = null }
    val report = reports.firstOrNull { it.name == picked } ?: reports.firstOrNull()
    Section(if (large && report != null) tr("The game crashed ${whenText(report.modifiedMillis)}", "Das Spiel ist ${whenText(report.modifiedMillis)} abgestürzt") else tr("Crashes", "Abstürze"),
        modifier = if (large) Modifier.drawBehind { drawRect(extra.warning, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) } else Modifier,
        large = large, trailing = {
        if (reports.size > 1) Select(report, reports, { whenText(it.modifiedMillis) }, { picked = it.name }, Modifier.widthIn(max = 220.dp))
    }) {
        if (report == null) {
            Text(tr("No crashes so far.", "Bisher keine Abstürze."), style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            return@Section
        }
        val analysis by produceState<CrashAnalyzer.Analysis?>(null, report, s.complete) { value = s.analyze(report) }
        if (!large) Text(tr("Crashed ${whenText(report.modifiedMillis)}", "Abgestürzt ${whenText(report.modifiedMillis)}"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        val a = analysis
        if (a == null) { Text(tr("Reading the crash report …", "Lese den Absturzbericht …"), style = MaterialTheme.typography.bodyMedium, color = extra.subtle); return@Section }
        Text(a.summary, style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
        if (a.suspects.isEmpty()) {
            if (a.loading || a.description != null || !report.name.startsWith("hs_err"))
                Text(tr("Visual Pakku couldn't tell which mod caused it. A binary search can find it by testing.",
                    "Visual Pakku konnte nicht erkennen, welche Mod es war. Eine binäre Suche findet sie durch Testen."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        } else {
            Text(tr("Likely cause", "Wahrscheinliche Ursache"), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, color = extra.muted)
            a.suspects.take(5).forEach { sus -> SuspectRow(s, details, sus, onChangeVersion, large) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextLink(tr("Show crash report", "Absturzbericht zeigen"), { onShowReport(report) })
            TextLink(tr("Open file", "Datei öffnen"), { onOpenFile(report.file) })
        }
    }
}

@Composable
private fun SuspectRow(s: ModSwitcher, details: PackDetails, sus: CrashAnalyzer.Suspect, onChangeVersion: (ProjectEntry) -> Unit, large: Boolean = false) {
    val extra = AppTheme.extra
    val entry = sus.file?.let { f -> details.projects.firstOrNull { it.fileName == f } }
    val on = sus.file?.let(s::isOn)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.background.copy(alpha = 0.35f))
        .padding(horizontal = 12.dp, vertical = 10.dp).testTag("suspect:${sus.modId}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(sus.name, Modifier.weight(1f, fill = false), style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            WithTooltip(when (sus.confidence) {
                CrashAnalyzer.Confidence.HIGH -> tr("The game itself names this mod in the crash.", "Das Spiel nennt diese Mod selbst im Absturz.")
                CrashAnalyzer.Confidence.MEDIUM -> tr("The crash happened in this mod's code.", "Der Absturz passierte im Code dieser Mod.")
                CrashAnalyzer.Confidence.LOW -> tr("This mod was involved, but it may only be nearby.", "Diese Mod war beteiligt, steht aber vielleicht nur daneben.")
            }) {
                Pill(when (sus.confidence) {
                    CrashAnalyzer.Confidence.HIGH -> tr("Very likely", "Sehr wahrscheinlich")
                    CrashAnalyzer.Confidence.MEDIUM -> tr("Likely", "Wahrscheinlich")
                    CrashAnalyzer.Confidence.LOW -> tr("Possible", "Möglich")
                }, if (sus.confidence == CrashAnalyzer.Confidence.HIGH) extra.warning else extra.subtle)
            }
            if (on == false) Text(tr("Turned off", "Ausgeschaltet"), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
        }
        Text(sus.reason, style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall, color = extra.muted)
        Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (on != null && s.bisect == null) BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { sus.file?.let(s::toggle) }) {
                Text(if (on) tr("Turn off to test", "Zum Testen ausschalten") else tr("Turn back on", "Wieder einschalten"))
            }
            if (entry != null && !entry.isLocal) BlockButton(variant = BlockVariant.Secondary, onClick = { onChangeVersion(entry) }) {
                IconLabel(Icons.ArrowRightLeft, tr("Change version", "Version ändern"))
            }
            // the other mod in it: often the one to change ("update Veil and/or the mod that includes it")
            sus.other?.let { o ->
                val otherEntry = o.file?.let { f -> details.projects.firstOrNull { it.fileName == f } }
                if (otherEntry != null && !otherEntry.isLocal) TextLink(tr("Change ${o.name} version", "Version von ${o.name} ändern"), { onChangeVersion(otherEntry) })
            }
        }
    }
}

@Composable
private fun SearchCard(s: ModSwitcher) {
    val extra = AppTheme.extra
    val on = s.mods?.values?.count { it.on } ?: 0
    Section(tr("Binary search", "Binäre Suche")) {
        Text(tr("Use this when something is wrong but no cause is shown, or the game doesn't crash but misbehaves. ",
                "Nutze das, wenn etwas nicht stimmt, aber keine Ursache angezeigt wird, oder das Spiel nicht abstürzt, sich aber falsch verhält. ") +
            trn(on, "It turns off half of your mods, you start the game and say if the problem is still there, until one mod is left.",
                "It turns off half of your $on mods, you start the game and say if the problem is still there, until one mod is left.",
                "Es schaltet die Hälfte deiner Mods aus, du startest das Spiel und sagst, ob der Fehler noch da ist, bis eine Mod übrig ist.",
                "Es schaltet die Hälfte deiner $on Mods aus, du startest das Spiel und sagst, ob der Fehler noch da ist, bis eine Mod übrig ist."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        BlockButton(variant = BlockVariant.Secondary, enabled = s.complete && !s.busy, onClick = { s.bisectSetup = true }, modifier = Modifier.testTag("bisect-start")) {
            IconLabel(Icons.Search, tr("Start binary search", "Binäre Suche starten"))
        }
    }
}

private enum class LogView { READABLE, RAW }

@Composable
private fun LogCard(s: ModSwitcher, source: LogSource, onSource: (LogSource) -> Unit, onReveal: (Path) -> Unit, modifier: Modifier) {
    val extra = AppTheme.extra
    var lines by remember { mutableStateOf<List<GameLogs.Line>>(emptyList()) }
    var filter by remember { mutableStateOf(LogFilter.ALL) }
    var view by remember { mutableStateOf(LogView.READABLE) }
    var query by remember { mutableStateOf("") }
    val file = when (source) { LogSource.Game -> GameLogs.latestLog(s.instance.gameDir); is LogSource.Crash -> source.report.file }
    // the game's log is read again while it changes; a crash report once
    LaunchedEffect(file) {
        var stamp = -1L
        while (true) {
            val m = withContext(Dispatchers.IO) { runCatching { Files.getLastModifiedTime(file).toMillis() + Files.size(file) }.getOrDefault(0L) }
            if (m != stamp) { stamp = m; lines = withContext(Dispatchers.IO) { runCatching { GameLogs.tail(file) }.getOrDefault(emptyList()) } }
            if (source !is LogSource.Game) break
            delay(1_500)
        }
    }
    val entries = remember(lines) { LogEntries.group(lines.map { it.text.replace("\t", "    ") }) }
    val q = query.trim()
    val shown = remember(entries, filter, q) {
        entries.filter { e ->
            (filter == LogFilter.ALL || (filter == LogFilter.WARN && e.level != GameLogs.Level.INFO) || (filter == LogFilter.ERROR && e.level == GameLogs.Level.ERROR)) &&
                (q.isEmpty() || e.allText.contains(q, ignoreCase = true))
        }
    }
    // mod ids to the names people know ("cmverticaladditions" → "Create More: Vertical Belts")
    val modNames = remember(s.mods) { buildMap { s.mods?.values?.forEach { m -> m.ids.forEach { putIfAbsent(it, m.name) } } } }
    val expanded = remember(file) { mutableStateMapOf<Int, Boolean>() }
    Column(modifier.clip(MaterialTheme.shapes.medium).background(extra.slot).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Log", "Log"), style = MaterialTheme.typography.titleSmall)
            val crash = (source as? LogSource.Crash)?.report ?: s.reports.firstOrNull()
            Segmented(listOfNotNull(LogSource.Game, crash?.let { LogSource.Crash(it) }), source, { src ->
                when (src) { LogSource.Game -> tr("Game log", "Spiel-Log"); is LogSource.Crash -> tr("Crash report", "Absturzbericht") }
            }, onSource, color = { MaterialTheme.colorScheme.onSurface }, compact = true)
            Spacer(Modifier.weight(1f))
            WithTooltip(tr("Readable groups each message with its stack trace and shows what matters. Raw shows the file as it is.",
                "Lesbar fasst jede Meldung mit ihrem Stack-Trace zusammen und zeigt das Wichtige. Roh zeigt die Datei, wie sie ist.")) {
                Segmented(LogView.entries, view, { if (it == LogView.READABLE) tr("Readable", "Lesbar") else tr("Raw", "Roh") }, { view = it },
                    color = { MaterialTheme.colorScheme.onSurface }, compact = true)
            }
            TextLink(tr("Show in folder", "Im Ordner zeigen"), { onReveal(file) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val warns = entries.count { it.level == GameLogs.Level.WARN }
            val errors = entries.count { it.level == GameLogs.Level.ERROR }
            Segmented(LogFilter.entries, filter, { f ->
                when (f) { LogFilter.ALL -> tr("All", "Alle"); LogFilter.WARN -> tr("Warnings ${warns + errors}", "Warnungen ${warns + errors}"); LogFilter.ERROR -> tr("Errors $errors", "Fehler $errors") }
            }, { filter = it }, color = { MaterialTheme.colorScheme.onSurface }, compact = true)
            SearchField(query, { query = it }, tr("Search the log", "Log durchsuchen"), Modifier.weight(1f), leadingIcon = Icons.Search)
        }
        val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val colors = LogColors.of(dark, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.error, extra.warning, MaterialTheme.colorScheme.primary)
        val list = rememberLazyListState()
        // follows the end while the log grows; scrolling up stops that, reaching the end again resumes it
        var follow by remember(file) { mutableStateOf(source is LogSource.Game) }
        LaunchedEffect(list, source) {
            // moving back up (wheel, scrollbar, keys) is the user: stop following; the end reached again: follow
            var last = -1L
            snapshotFlow { Triple(list.firstVisibleItemIndex.toLong() * 1_000_000 + list.firstVisibleItemScrollOffset, list.canScrollForward, list.isScrollInProgress) }
                .collect { (pos, more, scrolling) ->
                    if (source is LogSource.Game) {
                        if (scrolling && last >= 0 && pos < last) follow = false
                        if (!more) follow = true
                    }
                    last = pos
                }
        }
        val count = if (view == LogView.RAW) shown.sumOf { 1 + it.rest.size } else shown.size
        LaunchedEffect(count, follow, file, view) {
            if (count == 0) return@LaunchedEffect
            if (source is LogSource.Crash && !follow) list.scrollToItem(0)
            else if (follow) list.scrollToItem(count - 1, Int.MAX_VALUE)
        }
        Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 240.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.background)) {
            if (shown.isEmpty()) Text(when {
                lines.isEmpty() -> tr("The log is empty. Start the game to fill it.", "Das Log ist leer. Starte das Spiel, um es zu füllen.")
                else -> tr("No lines match.", "Keine passenden Zeilen.")
            }, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            SelectionContainer {
                LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state = list) {
                    if (view == LogView.RAW) {
                        val raw = shown.flatMap { e -> listOf(e.raw) + e.rest }
                        items(raw.size) { i ->
                            val text = remember(raw[i], colors) { LogHighlight.line(raw[i], colors) }
                            Text(text, Modifier.fillMaxWidth().padding(horizontal = 10.dp), style = logStyle(hanging = true))
                        }
                    } else items(shown, key = { it.index }) { e ->
                        LogEntryRow(e, colors, modNames, expanded[e.index] == true) { expanded[e.index] = it }
                    }
                }
            }
            androidx.compose.foundation.VerticalScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp))
            if (!follow && list.canScrollForward && source is LogSource.Game) BlockButton(variant = BlockVariant.Secondary, onClick = { follow = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 10.dp).height(30.dp).testTag("log-follow"), horizontalPadding = 10.dp) {
                IconLabel(Icons.ChevronDown, tr("Jump to end", "Zum Ende"))
            }
        }
    }
}

@Composable
private fun logStyle(hanging: Boolean = false) = MaterialTheme.typography.bodySmall.copy(
    fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
    textIndent = if (hanging) androidx.compose.ui.text.style.TextIndent(restLine = 24.sp) else null,
)

/** One message: time, level, logger and text; under it, its stack trace with only what matters until opened. */
@Composable
private fun LogEntryRow(e: LogEntries.Entry, c: LogColors, modNames: Map<String, String>, open: Boolean, onOpen: (Boolean) -> Unit) {
    val extra = AppTheme.extra
    val tint = when (e.level) {
        GameLogs.Level.ERROR -> MaterialTheme.colorScheme.error
        GameLogs.Level.WARN -> extra.warning
        else -> null
    }
    Row(Modifier.fillMaxWidth().background(tint?.copy(alpha = 0.07f) ?: Color.Transparent)
        .drawBehind { tint?.let { drawRect(it, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) } }
        .padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (e.time != null) Text(e.time!!, Modifier.width(64.dp), style = logStyle(), color = c.dim, maxLines = 1)
        if (e.time != null || tint != null) Box(Modifier.width(46.dp).padding(top = 1.dp)) {
            when (e.level) {
                GameLogs.Level.ERROR -> LevelBadge(tr("ERROR", "FEHLER"), c.error)
                GameLogs.Level.WARN -> LevelBadge(tr("WARN", "WARN"), c.warn)
                else -> Text("info", style = logStyle(), color = c.dim)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(buildAnnotatedString {
                e.logger?.let { withStyle(SpanStyle(c.muted)) { append(it) }; append("  ") }
                appendMessage(e.message, c)
            }, style = logStyle(hanging = true))
            if (e.rest.isNotEmpty()) {
                val keep = remember(e.rest) { LogEntries.highlights(e.rest) }
                val showing = if (open) e.rest.indices.toList() else keep
                var prev = -1
                for (i in showing) {
                    // a gap where lines are left out: say how many
                    if (!open && i > prev + 1 && prev >= 0) Text(trn(i - prev - 1, "… 1 line", "… ${i - prev - 1} lines", "… 1 Zeile", "… ${i - prev - 1} Zeilen"),
                        Modifier.padding(start = 16.dp), style = logStyle(), color = c.dim)
                    RestLine(e.rest[i], c, modNames)
                    prev = i
                }
                val hidden = e.rest.size - keep.size
                if (hidden > 0) TextLink(if (open) tr("Show less", "Weniger zeigen") else trn(e.rest.size, "Show all 1 line", "Show all ${e.rest.size} lines", "Alle 1 Zeile zeigen", "Alle ${e.rest.size} Zeilen zeigen"),
                    { onOpen(!open) }, modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 2.dp))
            }
        }
    }
}

@Composable
private fun LevelBadge(label: String, color: Color) {
    Text(label, Modifier.clip(MaterialTheme.shapes.extraSmall).background(color.copy(alpha = 0.16f)).padding(horizontal = 5.dp),
        style = logStyle().copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold), color = color, maxLines = 1)
}

/** A message: an exception in it gets its short name in red; the rest stays plain. */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendMessage(text: String, c: LogColors) {
    val ex = LogEntries.exceptionParts(text)
    if (ex == null) { withStyle(SpanStyle(c.text)) { append(text) }; return }
    if (text.trimStart().startsWith("Caused by")) withStyle(SpanStyle(c.muted)) { append("Caused by ") }
    withStyle(SpanStyle(c.error, fontWeight = FontWeight.SemiBold)) { append(ex.first) }
    ex.third?.let { msg -> withStyle(SpanStyle(c.text)) { append(": $msg") } }
}

/** A line under a message: an exception, a stack frame taken apart, or plain text. */
@Composable
private fun RestLine(line: String, c: LogColors, modNames: Map<String, String>) {
    val frame = remember(line) { LogEntries.frame(line) }
    if (frame == null) {
        val ex = LogEntries.isException(line)
        Text(buildAnnotatedString { if (ex) appendMessage(line.trim(), c) else withStyle(SpanStyle(c.muted)) { append(line.trimEnd()) } },
            Modifier.padding(start = if (ex) 0.dp else 16.dp), style = logStyle(hanging = true))
        return
    }
    val mod = frame.module?.takeIf { it !in LogEntries.gameModules }
    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("at", style = logStyle(), color = c.dim)
        if (mod != null) Text(modNames[mod] ?: mod, Modifier.clip(MaterialTheme.shapes.extraSmall).background(c.mod.copy(alpha = 0.15f)).padding(horizontal = 5.dp),
            style = logStyle().copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = c.mod, maxLines = 1)
        else frame.module?.let { Text(it, style = logStyle(), color = c.dim, maxLines = 1) }
        Box(Modifier.weight(1f, fill = false)) {
            WithTooltip("${frame.packageName}${frame.className}.${frame.method}${frame.location?.let { " ($it)" } ?: ""}") {
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(c.text)) { append("${frame.className}.${frame.method}") }
                    frame.location?.let { withStyle(SpanStyle(c.dim)) { append("  $it") } }
                }, style = logStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (frame.mixinMods.isNotEmpty()) WithTooltip(tr("Changed by mixins from: ", "Durch Mixins verändert von: ") + frame.mixinMods.joinToString { modNames[it] ?: it }) {
            Text(trn(frame.mixinMods.size, "+1 mod", "+${frame.mixinMods.size} mods", "+1 Mod", "+${frame.mixinMods.size} Mods"),
                style = logStyle().copy(fontSize = 11.sp), color = c.dim, maxLines = 1)
        }
    }
}
