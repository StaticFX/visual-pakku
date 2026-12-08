package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.ui.graphics.lerp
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
import androidx.compose.ui.draw.drawWithContent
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
        ScreenHeader(details.summary.name, onClose, S.debug, context = {
            Text(S.sS2(s.instance.name, s.instance.launcher.displayName),
                style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.subtle)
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
                        when (t) { DetailTab.CRASH -> S.crash; DetailTab.LOG -> S.log }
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
                else SurfaceCard(title = S.log, trailing = { TextLink(S.showLogLog, { logOpen = true }, icon = Icons.ChevronDown) }) {
                    Text(S.everythingGame,
                        style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
                }
            }
        }
    }
    BisectSetupDialog(s)
    ModSwitchDialog(s)
}

private fun whenText(millis: Long): String {
    val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val time = t.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when (t.toLocalDate()) {
        LocalDate.now() -> S.today(time)
        LocalDate.now().minusDays(1) -> S.yesterday(time)
        else -> t.format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))
    }
}

/** "How it works": the three steps, until closed once. */
@Composable
private fun GuideCard(onClose: () -> Unit) {
    val extra = AppTheme.extra
    SurfaceCard(title = S.how, trailing = { BlockButton(onClick = onClose, variant = BlockVariant.Secondary) { Text(S.okay) } }) {
        listOf(
            S.startGameFrom,
            S.ifCrashesLikely,
            S.ifCause,
        ).forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Text(step, style = MaterialTheme.typography.bodyMedium, color = extra.muted)
            }
        }
        Text(S.nothingHereChanges,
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
    val startLabel = if (prism) S.startGame else S.openS(s.instance.launcher.displayName)
    val start: () -> Unit = { s.launch?.let { if (!it()) s.notifyLauncherOpened() } }
    val top = analysis?.suspects?.firstOrNull { it.confidence != CrashAnalyzer.Confidence.LOW }
    val topOn = top?.file?.let(s::isOn)

    // what to say and what to offer, by situation
    data class Status(val tone: Color, val title: String, val text: String, val primary: Pair<String, () -> Unit>?, val secondary: Pair<String, () -> Unit>? = null)
    val st = when {
        s.running -> Status(MaterialTheme.colorScheme.primary,
            s.runningSince?.let { since -> ((now - since) / 60_000).toInt().let { m -> if (m < 1) S.gameRunning else S.gameHas(m) } }
                ?: S.gameRunning,
            S.ifCrashesYoull, null)
        crash != null && analysis == null -> Status(extra.warning, S.gameCrashed, S.readingCrash, null)
        top != null && topOn == true -> Status(extra.warning, S.gameCrashedLikely(top.name),
            top.reason + " " + S.turnOff,
            S.disableTopName(top.name) to { top.file?.let(s::toggle); Unit },
            details.projects.firstOrNull { it.fileName == top.file && !it.isLocal }?.let { e -> S.changeVersionInstead to { onChangeVersion(e) } })
        top != null && topOn == false -> Status(MaterialTheme.colorScheme.primary, S.disabledTesting(top.name),
            S.startGameIf(top.name),
            if (s.launch != null) startLabel to start else null,
            S.enableTopName(top.name) to { top.file?.let(s::toggle); Unit })
        crash != null -> Status(extra.warning, S.gameCrashedBut,
            (analysis?.summary?.let { "$it " } ?: "") + S.binarySearchTests,
            S.startBinary to { s.bisectSetup = true },
            if (s.launch != null) startLabel to start else null)
        else -> Status(extra.subtle, S.startGameTest,
            if (prism) S.ifCrashes
            else S.cantStarted(s.instance.launcher.displayName, s.instance.name),
            if (s.launch != null) startLabel to start else null)
    }
    // the situation's colour as a strip down the left edge, drawn over the card
    SurfaceCard(Modifier.drawWithContent { drawContent(); drawRect(st.tone, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }.testTag("debug-status"),
        contentPadding = PaddingValues(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    } }
}

@Composable
private fun CrashCard(
    s: ModSwitcher, details: PackDetails, onChangeVersion: (ProjectEntry) -> Unit,
    onShowReport: (GameLogs.CrashReport) -> Unit, onOpenFile: (Path) -> Unit,
    /** On the big side: a warning header and larger type, so it stands out. */
    large: Boolean = false,
) {
    val extra = AppTheme.extra
    val reports = s.reports
    var picked by remember { mutableStateOf<String?>(null) }
    // a new crash comes to the front by itself
    LaunchedEffect(reports.firstOrNull()?.name) { picked = null }
    val report = reports.firstOrNull { it.name == picked } ?: reports.firstOrNull()
    // on the big side the header is tinted, so it stands out
    SurfaceCard(title = if (large && report != null) S.gameCrashedWhenText(whenText(report.modifiedMillis)) else S.crashes,
        tone = if (large) Tone.WARNING else Tone.NEUTRAL, trailing = {
        if (reports.size > 1) Select(report, reports, { whenText(it.modifiedMillis) }, { picked = it.name }, Modifier.widthIn(max = 220.dp))
    }) {
        if (report == null) {
            Text(S.noCrashes, style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            return@SurfaceCard
        }
        val analysis by produceState<CrashAnalyzer.Analysis?>(null, report, s.complete) { value = s.analyze(report) }
        if (!large) Text(S.crashedWhenText(whenText(report.modifiedMillis)), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        val a = analysis
        if (a == null) { Text(S.readingCrash, style = MaterialTheme.typography.bodyMedium, color = extra.subtle); return@SurfaceCard }
        Text(a.summary, style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
        if (a.suspects.isEmpty()) {
            if (a.loading || a.description != null || !report.name.startsWith("hs_err"))
                Text(S.visualPakkuCouldnt,
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        } else {
            SectionLabel(S.likelyCause, Modifier.padding(top = 4.dp))
            a.suspects.take(5).forEach { sus -> SuspectRow(s, details, sus, onChangeVersion, large) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextLink(S.showCrash, { onShowReport(report) })
            TextLink(S.openFile, { onOpenFile(report.file) })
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
                CrashAnalyzer.Confidence.HIGH -> S.gameItself
                CrashAnalyzer.Confidence.MEDIUM -> S.crashHappened
                CrashAnalyzer.Confidence.LOW -> S.modWas
            }) {
                Pill(when (sus.confidence) {
                    CrashAnalyzer.Confidence.HIGH -> S.very
                    CrashAnalyzer.Confidence.MEDIUM -> S.likely
                    CrashAnalyzer.Confidence.LOW -> S.possible
                }, if (sus.confidence == CrashAnalyzer.Confidence.HIGH) extra.warning else extra.subtle)
            }
            if (on == false) Text(S.turned, style = MaterialTheme.typography.labelSmall, color = extra.subtle)
        }
        Text(sus.reason, style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall, color = extra.muted)
        Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (on != null && s.bisect == null) BlockButton(variant = BlockVariant.Secondary, enabled = !s.busy, onClick = { sus.file?.let(s::toggle) }) {
                Text(if (on) S.disableTest else S.enableAgain)
            }
            if (entry != null && !entry.isLocal) BlockButton(variant = BlockVariant.Secondary, onClick = { onChangeVersion(entry) }) {
                IconLabel(Icons.ArrowRightLeft, S.changeVersion)
            }
            // the other mod in it: often the one to change ("update Veil and/or the mod that includes it")
            sus.other?.let { o ->
                val otherEntry = o.file?.let { f -> details.projects.firstOrNull { it.fileName == f } }
                if (otherEntry != null && !otherEntry.isLocal) TextLink(S.changeNameOf(o.name), { onChangeVersion(otherEntry) })
            }
        }
    }
}

@Composable
private fun SearchCard(s: ModSwitcher) {
    val extra = AppTheme.extra
    val on = s.mods?.values?.count { it.on } ?: 0
    SurfaceCard(title = S.binarySearch) {
        Text(S.useWhen +
            S.disables(on),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        BlockButton(variant = BlockVariant.Secondary, enabled = s.complete && !s.busy, onClick = { s.bisectSetup = true }, modifier = Modifier.testTag("bisect-start")) {
            IconLabel(Icons.Search, S.startBinary)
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
    SurfaceCard(modifier, title = S.log, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), trailing = {
        val crash = (source as? LogSource.Crash)?.report ?: s.reports.firstOrNull()
        Segmented(listOfNotNull(LogSource.Game, crash?.let { LogSource.Crash(it) }), source, { src ->
            when (src) { LogSource.Game -> S.game; is LogSource.Crash -> S.crashReport }
        }, onSource, color = { MaterialTheme.colorScheme.onSurface }, compact = true)
        WithTooltip(S.readableGroups) {
            Segmented(LogView.entries, view, { if (it == LogView.READABLE) S.readable else S.raw }, { view = it },
                color = { MaterialTheme.colorScheme.onSurface }, compact = true)
        }
        TextLink(S.showFolder, { onReveal(file) })
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val warns = entries.count { it.level == GameLogs.Level.WARN }
            val errors = entries.count { it.level == GameLogs.Level.ERROR }
            Segmented(LogFilter.entries, filter, { f ->
                when (f) { LogFilter.ALL -> S.all; LogFilter.WARN -> S.warningsWarns(warns + errors); LogFilter.ERROR -> S.errorsErrors(errors) }
            }, { filter = it }, color = { MaterialTheme.colorScheme.onSurface }, compact = true)
            SearchField(query, { query = it }, S.searchLog, Modifier.weight(1f), leadingIcon = Icons.Search)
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
                lines.isEmpty() -> S.logEmpty
                else -> S.noLines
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
                IconLabel(Icons.ChevronDown, S.jumpEnd)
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
        if (e.time != null || tint != null) Box(Modifier.width(60.dp).padding(top = 1.dp)) {
            when (e.level) {
                GameLogs.Level.ERROR -> Pill(S.eRROR, c.error)
                GameLogs.Level.WARN -> Pill(S.wARN, c.warn)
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
                    if (!open && i > prev + 1 && prev >= 0) Text(S.lines(i - prev - 1),
                        Modifier.padding(start = 16.dp), style = logStyle(), color = c.dim)
                    RestLine(e.rest[i], c, modNames)
                    prev = i
                }
                val hidden = e.rest.size - keep.size
                if (hidden > 0) TextLink(if (open) S.showLess else S.showAllLines(e.rest.size),
                    { onOpen(!open) }, modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 2.dp))
            }
        }
    }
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
        if (frame.mixinMods.isNotEmpty()) WithTooltip(S.changedBy + frame.mixinMods.joinToString { modNames[it] ?: it }) {
            Text(S.mods2(frame.mixinMods.size),
                style = logStyle().copy(fontSize = 11.sp), color = c.dim, maxLines = 1)
        }
    }
}


/**
 * The newest crash, while it's the last thing that happened in the game (no run since, the game's log
 * stopped around it) and it wasn't dismissed on the Problems page; null otherwise.
 */
@Composable
fun rememberFreshCrash(s: ModSwitcher): GameLogs.CrashReport? {
    val latest = s.reports.firstOrNull()
    val logStamp by produceState<Long?>(null, s.reports, s.running) {
        value = withContext(Dispatchers.IO) { runCatching { Files.getLastModifiedTime(GameLogs.latestLog(s.instance.gameDir)).toMillis() }.getOrDefault(0L) }
    }
    val stamp = logStamp ?: return null
    return latest?.takeIf { !s.running && stamp - it.modifiedMillis < 120_000 && it.name != s.crashDismissed }
}

/**
 * The last crash as a problem: when and while doing what, the crash analysis' summary and the mods it
 * points at (each one that's on can be turned off to test), and the debugger to look closer.
 */
@Composable
fun CrashProblemCard(s: ModSwitcher, report: GameLogs.CrashReport, onOpenDebug: () -> Unit, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    val analysis by produceState<CrashAnalyzer.Analysis?>(null, report, s.complete) { value = s.analyze(report) }
    val suspects = analysis?.suspects.orEmpty().filter { it.confidence != CrashAnalyzer.Confidence.LOW }.take(3)
    val a = analysis
    ProblemCard(
        if (a?.loading == true) S.gameCrashedWhile else S.gameCrashed,
        // the exception goes below as code; the line here only when it says more than "the game crashed"
        when {
            a == null -> S.readingCrash
            a.exception != null && !a.loading -> null
            else -> a.summary
        },
        ProblemTone.ERROR, modifier,
        meta = ago(report.modifiedMillis),
        onDismiss = { s.crashDismissed = report.name },
        dismissTooltip = S.dismissHideCrash,
        body = if (a == null || (a.exception == null && suspects.isEmpty())) null else ({
            // the exception as it is in the report, in a code block (selectable, to search for it)
            a.exception?.let { ex ->
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(ex, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp),
                        color = lerp(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.error, 0.25f), maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            // the mods the crash points at: suspects, not proven; each enabled one can be disabled right here to test without it
            suspects.forEach { sus ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(S.suspect, style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
                    Text(sus.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(sus.reason, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    when (sus.file?.let { s.isOn(it) }) {
                        true -> WithTooltip(S.onlyNot(s.instance.name)) {
                            TextLink(S.disableTest, {
                                s.set(listOf(sus.file!!), false) { S.disabledStart(sus.name) }
                            }, enabled = !s.busy && !s.running)
                        }
                        false -> Text(S.disabled, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        null -> {}
                    }
                }
            }
        }),
        actions = { BlockButton(variant = BlockVariant.Secondary, onClick = onOpenDebug) { IconLabel(Icons.Bug, S.openDebugger) } },
    )
}
