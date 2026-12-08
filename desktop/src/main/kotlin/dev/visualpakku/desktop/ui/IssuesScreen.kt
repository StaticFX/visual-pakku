package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.issues.IssueFix
import dev.visualpakku.core.issues.IssueSeverity
import dev.visualpakku.core.issues.PackIssue
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.core.issues.IgnoredIssue
import dev.visualpakku.core.curseforge.BlockedFile
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role

@Composable
fun severityColor(s: IssueSeverity): Color = when (s) {
    IssueSeverity.ERROR -> MaterialTheme.colorScheme.error
    IssueSeverity.WARNING -> AppTheme.extra.warning
    IssueSeverity.INFO -> AppTheme.extra.muted
}

/** Conflict manager: everything that can break the pack, each with one-click fixes where possible. */
@Composable
fun IssuesScreen(
    details: PackDetails,
    issues: List<PackIssue>?,
    meta: Map<String, ProjectMeta>,
    onFix: (IssueFix) -> Unit,
    onInspect: (String) -> Unit,
    onClose: () -> Unit,
    ignored: List<IgnoredIssue> = emptyList(),
    onIgnore: (PackIssue) -> Unit = {},
    onRestore: (String) -> Unit = {},
    /** Per "download by hand" issue (by key): the file it needs. */
    manualFiles: Map<String, BlockedFile> = emptyMap(),
    /** Looks for these files in the Downloads folder, keeps the ones whose checksum matches; returns those. */
    collect: suspend (List<BlockedFile>) -> Set<BlockedFile> = { emptySet() },
    /** Files were taken: the issues get worked out again (their warnings go). */
    onCollected: () -> Unit = {},
    /** Shown inside the pack's Problems slot: no header or page padding of its own. */
    embedded: Boolean = false,
    /** Keys of the pack's planned changes: a problem whose fix is among them shows as planned. */
    planned: Set<String> = emptySet(),
    /** Opens the planned changes. */
    onReviewPlanned: () -> Unit = {},
    /** The last crash as a problem card, shown first (null: no fresh crash). */
    crash: (@Composable () -> Unit)? = null,
    /** Problems the planned changes would bring in (not in the pack yet). */
    plannedProblems: List<PackIssue> = emptyList(),
    /** More cards from the pack's state (a better source, the loader), shown after the crash; null: none. */
    extraCards: (@Composable () -> Unit)? = null,
    /** Opens the debugger (game, crashes, logs, finding a broken mod); null: no instance linked. */
    onOpenDebug: (() -> Unit)? = null,
) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    var showIgnored by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    // like Prism Launcher: while this is open, the Downloads folder is watched for the files to download by hand
    // (files already there count too); a match shows a check for a moment, then its warning goes
    var taken by remember { mutableStateOf(emptySet<String>()) }
    // found ones leave manualFiles once their warning is gone, so the total is both together
    val total = (manualFiles.keys + taken).size
    LaunchedEffect(manualFiles.keys) {
        while (true) {
            val waiting = manualFiles.filterKeys { it !in taken }
            if (waiting.isEmpty()) break
            val found = collect(waiting.values.toList())
            val keys = waiting.filterValues { it in found }.keys
            if (keys.isNotEmpty()) {
                taken = taken + keys
                delay(1400)
                onCollected()
            }
            delay(1000)
        }
    }
    val notes = issues.orEmpty().filter { it.severity == IssueSeverity.INFO }
    Column(if (embedded) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        if (!embedded) ScreenHeader(details.summary.name, onClose, S.problems, actions = {
            issues?.let { list ->
                IssueSeverity.entries.forEach { sev ->
                    val n = list.count { it.severity == sev }
                    if (n > 0) Box {
                        Pill(when (sev) {
                            IssueSeverity.ERROR -> S.errors(n)
                            IssueSeverity.WARNING -> S.warnings(n)
                            IssueSeverity.INFO -> S.notes(n)
                        }, severityColor(sev), filled = true)
                    }
                }
            }
        })
        if (!embedded) Spacer(Modifier.height(16.dp))
        if (total > 0) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).card()
            .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val done = taken.size
            if (done < total) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
            Text(if (done < total) S.watchingDownloadsFound(done, total)
                else S.allFound(total), Modifier.weight(1f), color = extra.muted)
            val left = manualFiles.filterKeys { it !in taken }.values.toList()
            val scope = rememberCoroutineScope()
            if (left.size > 1) BlockButton(variant = BlockVariant.Secondary, onClick = {
                // one after another, so the browser doesn't block them as pop-ups
                scope.launch { left.forEach { f -> openUrl(f.pageUrl); delay(700) } }
            }) { IconLabel(Icons.Download, S.downloadAll) }
        }
        // the debugger, and the notes and ignored problems (not conflicts): quiet links at the top, each opening its place
        if (onOpenDebug != null || notes.isNotEmpty() || ignored.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End)) {
            onOpenDebug?.let { TextLink(S.openDebugger, it, icon = Icons.Bug, color = extra.muted) }
            if (notes.isNotEmpty()) TextLink(S.notes(notes.size), { showNotes = true }, icon = Icons.CircleHelp, color = extra.muted)
            if (ignored.isNotEmpty()) TextLink(S.ignoredCount(ignored.size), { showIgnored = true }, icon = Icons.EyeOff, color = extra.muted)
        }
        val stops = issues.orEmpty().filter { it.severity == IssueSeverity.ERROR }
        val rest = issues.orEmpty().filter { it.severity == IssueSeverity.WARNING }
        when {
            issues == null -> CheckingState(S.checkingDependencies)
            stops.isEmpty() && rest.isEmpty() && crash == null && plannedProblems.isEmpty() && extraCards == null ->
                CenteredMessage(S.noProblemsFound, icon = Icons.Check)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                crash?.let { c -> item(key = "crash") { Box(Modifier.animateItem()) { c() } } }
                extraCards?.let { c -> item(key = "extra") { Box(Modifier.animateItem()) { c() } } }
                if (plannedProblems.isNotEmpty()) item(key = "planned-problems") {
                    // the planned changes aren't in the pack yet; what they'd break shows here before it happens
                    ProblemCard(
                        S.plannedChangesWould(plannedProblems.size),
                        S.nothingHas,
                        ProblemTone.PENDING, Modifier.animateItem(),
                        body = {
                            plannedProblems.take(4).forEach { p ->
                                Text("· " + p.title, style = MaterialTheme.typography.bodyMedium, color = if (p.severity == IssueSeverity.ERROR) MaterialTheme.colorScheme.error else extra.muted,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (plannedProblems.size > 4) Text(S.moreLower(plannedProblems.size - 4),
                                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        },
                        actions = { BlockButton(variant = BlockVariant.Secondary, onClick = onReviewPlanned) { Text(S.reviewPlanned) } },
                    )
                }
                if (stops.isNotEmpty()) item(key = "stops-header") {
                    val open = stops.filter { !isPlanned(it, planned) }
                    // only fixes that go straight into the planned changes; the others ask something first
                    val batch = open.mapNotNull { i -> i.recommended()?.takeIf { it is IssueFix.AddDependency || it is IssueFix.SetSide } }
                    Row(Modifier.fillMaxWidth().animateItem().padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(if (open.isEmpty()) S.fixesPlanned
                                else S.problemsStop(open.size),
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(S.pickFix,
                                style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                        }
                        when {
                            batch.isNotEmpty() -> BlockButton(onClick = { batch.forEach(onFix) }) {
                                Text(S.planRecommended(batch.size))
                            }
                            planned.isNotEmpty() && stops.any { isPlanned(it, planned) } -> BlockButton(variant = BlockVariant.Secondary, onClick = onReviewPlanned) {
                                Text(S.reviewPlannedFixes)
                            }
                        }
                    }
                }
                items(stops, key = { it.key }) { issue ->
                    if (issue.key in taken) FoundCard(issue.entryIds.firstOrNull()?.let(details::projectById)?.name ?: issue.title, Modifier.animateItem())
                    else ChoiceCard(issue, details, meta, onFix, onInspect, Modifier.animateItem(), onIgnore = { onIgnore(issue) }, planned = isPlanned(issue, planned))
                }
                if (rest.isNotEmpty()) item(key = "rest-header") {
                    SectionLabel(if (stops.isEmpty()) S.worth else S.worthLook,
                        Modifier.animateItem().padding(top = if (stops.isEmpty()) 0.dp else 12.dp), count = rest.size)
                }
                items(rest, key = { it.key }) { issue ->
                    IssueCard(issue, details, meta, onFix, onInspect, Modifier.animateItem(), onIgnore = { onIgnore(issue) }, found = issue.key in taken)
                }
            }
        }
    }
    if (showNotes && notes.isNotEmpty()) Modal({ showNotes = false }, width = 720.dp) {
        DialogTitle(S.notes(notes.size),
            S.nothingHereBreaks)
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notes.forEach { issue -> IssueCard(issue, details, meta, onFix, onInspect, Modifier, onIgnore = { onIgnore(issue) }) }
        }
    }
    if (showIgnored && ignored.isNotEmpty()) Modal({ showIgnored = false }, width = 720.dp) {
        DialogTitle(S.ignored,
            S.hiddenEveryone)
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ignored.forEach { ig ->
                ProblemCard(ig.title, null, ProblemTone.NOTE,
                    actions = { BlockButton(variant = BlockVariant.Secondary, onClick = { onRestore(ig.key) }) { IconLabel(Icons.Undo2, S.stopIgnoring) } })
            }
        }
    }
}

/** Ignoring a problem (the × on its card): what it does. */
private val ignoreTooltip get() = S.ignore

/** The mods a problem involves, as small chips that open their details. */
@Composable
private fun ModChips(issue: PackIssue, details: PackDetails, meta: Map<String, ProjectMeta>, onInspect: (String) -> Unit) {
    if (issue.entryIds.size !in 1..6) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        issue.entryIds.mapNotNull(details::projectById).forEach { p ->
            Row(Modifier.hoverScale(1.03f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.background).padding(start = 4.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ProjectIcon(meta[p.id]?.iconUrl, p.name, 16.dp, 2.dp)
                Text(p.name + (if (p.isLocal) S.local else ""), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                IconAction(Icons.ChevronRight, S.details) { onInspect(p.id) }
            }
        }
    }
}

@Composable
private fun IssueCard(
    issue: PackIssue, details: PackDetails, meta: Map<String, ProjectMeta>,
    onFix: (IssueFix) -> Unit, onInspect: (String) -> Unit, modifier: Modifier,
    onIgnore: () -> Unit = {},
    /** Its file to download by hand was just found in the Downloads folder. */
    found: Boolean = false,
) {
    val extra = AppTheme.extra
    if (found) { FoundCard(issue.entryIds.firstOrNull()?.let(details::projectById)?.name ?: issue.title, modifier); return }
    val fixes = issue.fixes.filter { it !is IssueFix.Inspect }
    ProblemCard(issue.title, issue.detail, if (issue.severity == IssueSeverity.INFO) ProblemTone.NOTE else ProblemTone.WARNING, modifier,
        onDismiss = onIgnore, dismissTooltip = ignoreTooltip,
        body = if (issue.entryIds.size in 1..6) ({ ModChips(issue, details, meta, onInspect) }) else null,
        actions = if (fixes.isEmpty()) null else ({
            // the first fix is the button; the others are quiet links, so the card has one clear action
            fixes.forEachIndexed { i, fix ->
                val (icon, label) = fixVisual(fix)
                WithTooltip(fix.why?.let { "${fix.label}. $it" } ?: fix.label) {
                    if (i == 0) BlockButton(variant = BlockVariant.Secondary, onClick = { onFix(fix) }) { IconLabel(icon, label) }
                    else TextLink(label, { onFix(fix) }, color = extra.muted)
                }
            }
            fixes.first().why?.let { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted) }
        }),
    )
}

/** The check a "download by hand" warning shows once its file was found: it pops in, then the warning goes. */
@Composable
private fun FoundCard(name: String, modifier: Modifier) {
    val green = MaterialTheme.colorScheme.primary
    val pop = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
    Row(modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(22.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, contentAlignment = Alignment.Center) {
            AppIcon(Icons.CircleCheck, green, 20.dp)
        }
        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(S.found, color = green, style = MaterialTheme.typography.bodySmall)
    }
}

/** The fix offered first: the one recommended. Details links aren't fixes. */
private fun PackIssue.recommended(): IssueFix? = fixes.firstOrNull { it !is IssueFix.Inspect }

/** The planned change a fix makes, if it makes one (the others open a page or a file picker). */
private fun IssueFix.changeKey(): String? = when (this) {
    is IssueFix.Remove -> "remove:$entryId"
    is IssueFix.AddDependency -> "add:${edge.platformId}"
    is IssueFix.SetSide -> "side:$entryId"
    is IssueFix.Update -> "update:$entryId"
    is IssueFix.ChooseVersion -> "version:$entryId"
    else -> null
}

private fun isPlanned(issue: PackIssue, planned: Set<String>) = issue.fixes.any { f -> f.changeKey()?.let { it in planned } == true }

/**
 * A problem that stops the game: what's wrong, the mods involved, then its fixes as choices
 * (the recommended one first and picked). Planning one folds the choices away and shows a check.
 */
@Composable
private fun ChoiceCard(
    issue: PackIssue, details: PackDetails, meta: Map<String, ProjectMeta>,
    onFix: (IssueFix) -> Unit, onInspect: (String) -> Unit, modifier: Modifier,
    onIgnore: () -> Unit, planned: Boolean,
) {
    val extra = AppTheme.extra
    val green = MaterialTheme.colorScheme.primary
    val fixes = issue.fixes.filter { it !is IssueFix.Inspect }
    var pick by remember(issue.key) { mutableStateOf(0) }
    val chosen = fixes.getOrNull(pick)
    // the check pops in when the fix gets planned (not when the page opens with it planned already)
    val pop = remember { Animatable(1f) }
    var wasPlanned by remember { mutableStateOf(planned) }
    LaunchedEffect(planned) {
        if (planned && !wasPlanned) { pop.snapTo(0.3f); pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
        wasPlanned = planned
    }
    val fade by androidx.compose.animation.core.animateFloatAsState(if (planned) 0.75f else 1f, androidx.compose.animation.core.tween(Motion.MEDIUM))
    ProblemCard(issue.title, issue.detail, if (planned) ProblemTone.DONE else ProblemTone.ERROR, modifier,
        iconScale = pop.value, alpha = fade,
        // "Planned" pops in together with the check
        trailing = if (planned) ({ Text(S.planned, Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }, color = green, fontWeight = FontWeight.SemiBold) }) else null,
        onDismiss = if (planned) null else onIgnore, dismissTooltip = ignoreTooltip,
        body = {
            ModChips(issue, details, meta, onInspect)
            androidx.compose.animation.AnimatedVisibility(!planned,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.MEDIUM)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(Motion.LONG, easing = Motion.Emphasized)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Motion.EXIT)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(Motion.LONG, easing = Motion.Emphasized)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (fixes.size > 1) Column(Modifier.offset(x = (-12).dp).selectableGroup()) {
                        fixes.forEachIndexed { i, fix ->
                            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                .selectable(selected = pick == i, role = Role.RadioButton, onClick = { pick = i })
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                RadioButton(pick == i, null, Modifier.size(32.dp))
                                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(fix.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        if (i == 0) Text(S.recommended, color = green, style = MaterialTheme.typography.bodySmall)
                                    }
                                    // why this one, and what else it takes along
                                    fix.why?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        chosen?.let { fix ->
                            BlockButton(variant = BlockVariant.Secondary, onClick = { onFix(fix) }) {
                                // a fix that plans a change says so; one that opens a page or picker names what it does
                                if (fix.changeKey() != null && fixes.size > 1) Text(S.planFix)
                                else { val (icon, label) = fixVisual(fix); IconLabel(icon, label) }
                            }
                        }
                        // a single fix: its reason next to it
                        if (fixes.size == 1) chosen?.why?.let { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                    }
                }
            }
        },
    )
}

/** Icon and short label for a fix's button: the card's title already names the mod. */
@Composable
private fun fixVisual(fix: IssueFix) = when (fix) {
    is IssueFix.Remove -> Icons.Trash2 to fix.label
    is IssueFix.AddDependency -> Icons.Plus to fix.label
    is IssueFix.AddLocalFile -> Icons.FilePlus to S.addFile
    is IssueFix.Download -> Icons.Download to S.download
    is IssueFix.ViewProject -> Icons.Eye to S.view
    is IssueFix.Inspect -> Icons.ChevronRight to fix.label
    is IssueFix.SetSide -> Icons.Monitor to fix.label
    is IssueFix.Search -> Icons.Search to S.find
    is IssueFix.Update -> Icons.RefreshCw to fix.label
    is IssueFix.ChooseVersion -> Icons.ArrowRightLeft to fix.label
}
