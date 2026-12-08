package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.model.VersionInfo
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.time.Duration
import java.time.Instant
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import dev.visualpakku.core.compat.CompatIssue
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.desktop.state.CompatState

/**
 * The update manager: every update with its changelog. The mod files are read to see whether the
 * selection fits the mods around it; conflicts show in a banner (with the update that fixes one a
 * click away) and as a red border on the row. Updating goes straight into the planned changes,
 * conflicts included as notices there.
 */
@Composable
fun UpdatesScreen(
    details: PackDetails,
    updates: UpdatesState,
    meta: Map<String, ProjectMeta>,
    busy: Set<String>,
    onCheck: () -> Unit,
    onApply: (Set<String>) -> Unit,
    onPin: (String, Boolean) -> Unit,
    onClose: () -> Unit,
    /** Preselected updates (a row's "Update", "Update all"); null: every stable one. */
    initial: Set<String>? = null,
    compat: CompatState = CompatState.Idle,
) {
    val extra = AppTheme.extra
    LaunchedEffect(Unit) { if (updates == UpdatesState.NotChecked) onCheck() }
    val available = (updates as? UpdatesState.Checked)?.available?.values?.sortedBy { it.name.lowercase() }.orEmpty()
    val byId = available.associateBy { it.projectId }
    var selected by remember(updates, initial) {
        mutableStateOf(initial?.filter { it in byId }?.toSet() ?: available.filter { it.isStable }.map { it.projectId }.toSet())
    }
    var expanded by remember { mutableStateOf<String?>(null) }
    var skipCheck by remember { mutableStateOf(false) }

    val report = (compat as? CompatState.Ready)?.report
    val issues = remember(report, selected) { report?.check(selected).orEmpty() }
    val safe = remember(report, selected) { report?.safeSubset(selected) ?: selected }
    val checking = compat is CompatState.Checking && !skipCheck
    val names = byId.mapValues { it.value.name }
    // Updates that only fit together with others (a mod and its addon) are a notice and get selected
    // together; updates no available update can make fit are conflicts: their own list, left out.
    val companions = report?.companions.orEmpty()
    val needs: Map<String, Set<String>> = companions.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    val conflicting = remember(report, available) { available.filter { it.projectId in companions && companions[it.projectId] == null } }
    val together = available.filter { it.projectId in needs }
    val fitting = available - conflicting.toSet() - together.toSet()
    LaunchedEffect(report, updates, initial) {
        if (report != null) {
            val kept = selected - conflicting.map { it.projectId }.toSet()
            selected = kept + kept.flatMap { needs[it].orEmpty() }
        }
    }

    // Version numbers + changelogs for the new Modrinth versions.
    val metadata = LocalMetadata.current
    val infos by produceState(emptyMap<String, VersionInfo>(), available, metadata) {
        val ids = available.mapNotNull { it.newFileIds[Platform.MODRINTH] }
        if (metadata != null && ids.isNotEmpty()) value = metadata.versions(ids)
    }
    val pinned = details.projects.filter { it.pinned }
    fun versions(u: AvailableUpdate): Pair<String, String> {
        val from = report?.current?.firstOrNull { it.projectId == u.projectId }?.version ?: meta[u.projectId]?.versionNumber
        val to = report?.updated?.get(u.projectId)?.version ?: infos[u.newFileIds[Platform.MODRINTH]]?.versionNumber
        return if (from != null && to != null && from != to) from to to else (u.currentFile ?: from.orEmpty()) to (u.newFile ?: to.orEmpty())
    }

    var confirm by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    WizardScreen(
        title = S.updateMods,
        steps = emptyList(), step = 0, showSteps = false,
        backLabel = details.summary.name, onBack = onClose, onCancel = null,
        actions = {
            BlockButton(variant = BlockVariant.Secondary, enabled = updates != UpdatesState.Checking, onClick = onCheck) {
                IconLabel(Icons.RefreshCw, if (updates == UpdatesState.Checking) S.checkingDots else S.checkAgain)
            }
        },
    ) {
        when {
            updates == UpdatesState.NotChecked || updates == UpdatesState.Checking ->
                CheckingState(S.asking)
            available.isEmpty() ->
                CenteredMessage(S.everythingUp, icon = Icons.Check)
            else -> Column(Modifier.weight(1f).fillMaxWidth()) {
                // everything the check found: the selection's conflicts plus those of the updates left out
                val found = remember(issues, conflicting, report) {
                    (issues + conflicting.flatMap { report?.perUpdate?.get(it.projectId).orEmpty().filter { i -> i.fixedByAlsoUpdating == null } })
                        .distinctBy { listOf(it.dependentProject, it.dependentVersion, it.modId, it.providerProject, it.foundVersion) }
                }
                CompatBanner(compat, skipCheck, found, issues.isEmpty(), selected.count { it in needs }, selected, safe, names,
                    onSkip = { skipCheck = true }, onAdd = { selected = selected + it }, onSafe = { selected = safe })
                Spacer(Modifier.height(12.dp))
                @Composable
                fun row(u: AvailableUpdate, modifier: Modifier) {
                    val entry = details.projectById(u.projectId)
                    val on = u.projectId in selected
                    val mine = issues.filter { u.projectId in it.causedBy }
                    val alone = report?.perUpdate?.get(u.projectId).orEmpty()
                    val fit = when {
                        checking -> FitState.CHECKING
                        report == null -> FitState.UNKNOWN
                        on && mine.isNotEmpty() -> FitState.BREAKS
                        u.projectId in needs -> FitState.TOGETHER
                        !on && alone.isNotEmpty() -> FitState.BREAKS_ALONE
                        else -> FitState.FITS
                    }
                    UpdateRow(
                        u, entry?.let { meta[it.id] }, infos[u.newFileIds[Platform.MODRINTH]], versions(u),
                        checked = on, expanded = expanded == u.projectId, busy = u.projectId in busy,
                        onCheck = { selected = if (it) selected + u.projectId + needs[u.projectId].orEmpty() else selected - u.projectId },
                        onExpand = { expanded = if (expanded == u.projectId) null else u.projectId },
                        onPin = { onPin(u.projectId, true) },
                        modifier = modifier,
                        origins = entry?.let(Origin::of).orEmpty(),
                        fit = fit,
                        problems = {
                            val with = needs[u.projectId]
                            when {
                                on && mine.isNotEmpty() -> mine.forEach { i -> IssueLine(i, selected, names) { fix -> selected = selected + fix } }
                                with != null -> NoticeLine(
                                    S.needsUpdated(with.joinToString { names[it] ?: it }),
                                    if (on) S.selectedTogether else S.ticking)
                                !on -> alone.forEach { i -> IssueLine(i, selected, names) { fix -> selected = selected + fix } }
                            }
                            // needs a newer loader: it's planned along with the update
                            report?.loaderTooOld(setOf(u.projectId))?.firstOrNull()?.let { need ->
                                val l = report.loader?.let { Loader(it.first, it.second) }
                                NoticeLine(S.needsPack(l?.displayName ?: need.loader, need.range, l?.version),
                                    S.fitting)
                            }
                        },
                    )
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (conflicting.isNotEmpty()) {
                        item(key = "h:conflicts") {
                            UpdateGroupLabel(S.conflicts, conflicting, selected, { selected = it }, MaterialTheme.colorScheme.error,
                                S.breakOther, Modifier.animateItem())
                        }
                        items(conflicting, key = { it.projectId }) { row(it, Modifier.animateItem()) }
                    }
                    if (together.isNotEmpty()) {
                        item(key = "h:together") {
                            UpdateGroupLabel(S.updateTogether, together, selected, { selected = it }, extra.warning,
                                S.needAnother,
                                Modifier.animateItem().padding(top = if (conflicting.isNotEmpty()) 14.dp else 0.dp))
                        }
                        items(together, key = { it.projectId }) { row(it, Modifier.animateItem()) }
                    }
                    item(key = "h:fits") {
                        UpdateGroupLabel(
                            if (report != null) S.fit else S.updates, fitting, selected, { selected = it }, extra.muted,
                            if (report != null) S.fitOther else null,
                            Modifier.animateItem().padding(top = if (conflicting.isNotEmpty() || together.isNotEmpty()) 14.dp else 0.dp),
                        ) {
                            BlockButton(variant = BlockVariant.Secondary, onClick = {
                                val ids = fitting.map { it.projectId }.toSet()
                                selected = selected - ids + fitting.filter { it.isStable }.map { it.projectId }
                            }) { Text(S.onlyStable) }
                        }
                    }
                    items(fitting, key = { it.projectId }) { row(it, Modifier.animateItem()) }
                }
                if (pinned.isNotEmpty()) PinnedStrip(pinned, onPin)
                WizardActions(start = {
                    if (issues.isNotEmpty()) Text(S.conflictsCome,
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }) {
                    val conflicts = issues.isNotEmpty()
                    BlockButton(enabled = selected.isNotEmpty(), variant = if (conflicts) BlockVariant.Warning else BlockVariant.Primary, onClick = { if (conflicts) confirm = true else onApply(selected) }) {
                        IconLabel(if (conflicts) Icons.TriangleAlert else Icons.ArrowUp,
                            S.updateModsMods(selected.size))
                    }
                }
            }
        }
    }
    if (confirm) Modal({ confirm = false }, width = 560.dp) {
        Text(S.updateDespite, style = MaterialTheme.typography.titleLarge)
        Text(S.selectionMods(issues.size), color = extra.muted)
        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            issues.forEach { WarningText(describeIssue(it, selected), color = MaterialTheme.colorScheme.error) }
        }
        Text(S.theyCome, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        DialogActions {
            BlockButton(variant = BlockVariant.Secondary, onClick = { confirm = false }) { Text(S.cancel) }
            if (safe.isNotEmpty() && safe != selected) BlockButton(variant = BlockVariant.Secondary, onClick = { confirm = false; onApply(safe) }) {
                Text(S.onlyFit(safe.size))
            }
            BlockButton(variant = BlockVariant.Warning, onClick = { confirm = false; onApply(selected) }) {
                IconLabel(Icons.TriangleAlert, S.updateAnyway)
            }
        }
    }
    }
}

private enum class FitState { CHECKING, UNKNOWN, FITS, TOGETHER, BREAKS, BREAKS_ALONE }

/** A heads-up, not a problem: e.g. that an update brings another one along. */
@Composable
private fun NoticeLine(text: String, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(Icons.Info, AppTheme.extra.warning, 13.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        Text(detail, style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
    }
}

/** Above the list: the jar check's progress, or what it found for the current selection. */
@Composable
private fun CompatBanner(
    compat: CompatState, skipCheck: Boolean, issues: List<CompatIssue>,
    /** None of the conflicts is in the selection. */
    selectionFits: Boolean,
    /** Selected updates that come with another one. */
    together: Int,
    selected: Set<String>, safe: Set<String>, names: Map<String, String>,
    onSkip: () -> Unit, onAdd: (String) -> Unit, onSafe: () -> Unit,
) {
    val extra = AppTheme.extra
    val error = MaterialTheme.colorScheme.error
    var open by remember { mutableStateOf(false) }
    val box = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
    when {
        compat is CompatState.Checking && !skipCheck -> SurfaceCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(S.checkingWhether, style = MaterialTheme.typography.bodyMedium)
                if (compat.total > 0) LinearProgressIndicator({ compat.done / compat.total.toFloat() }, Modifier.weight(1f)) else LinearProgressIndicator(Modifier.weight(1f))
                TextLink(S.dont, onSkip, color = extra.muted)
            }
        }
        compat is CompatState.Failed -> Row(box.background(extra.warning.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            WarningText(S.couldntCheck(compat.message))
        }
        compat !is CompatState.Ready -> Unit
        issues.isEmpty() -> Row(box.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 16.dp)
            Text(S.noConflicts, color = MaterialTheme.colorScheme.primary)
            if (together > 0) Text(S.them(together),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        else -> Column(box.background(error.copy(alpha = 0.12f)).border(1.dp, error.copy(alpha = 0.6f), MaterialTheme.shapes.small)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Icons.TriangleAlert, error, 16.dp)
                Text(S.conflictsFound(issues.size),
                    color = error, fontWeight = FontWeight.SemiBold)
                Text(if (selectionFits) S.those(issues.size)
                    else S.selectedUpdates,
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.weight(1f))
                if (!selectionFits && safe != selected && safe.isNotEmpty())
                    TextLink(S.keepOnly(safe.size), onSafe)
                // the whole row opens and closes the list; the chevron only shows which way
                val turn by animateFloatAsState(if (open) 180f else 0f, tween(Motion.MEDIUM))
                Box(Modifier.graphicsLayer { rotationZ = turn }) { AppIcon(Icons.ChevronDown, error, 16.dp) }
            }
            AnimatedVisibility(open) {
                Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(start = 40.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    issues.forEach { i ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(i.causedBy.mapNotNull { names[it] }.joinToString(" + "), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            IssueLine(i, selected, names, onAdd)
                            if (i.fixedByAlsoUpdating == null) Text(S.noUpdate, style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                        }
                    }
                }
            }
        }
    }
}

/** A list section: a checkbox for all of it, the name and count, a hint, and actions on the right. */
@Composable
private fun UpdateGroupLabel(
    title: String, updates: List<AvailableUpdate>, selected: Set<String>, onSelect: (Set<String>) -> Unit,
    color: Color, hint: String?, modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val ids = updates.map { it.projectId }.toSet()
    val on = ids.count { it in selected }
    SectionLabel(title, modifier.padding(start = 10.dp, end = 4.dp, bottom = 2.dp), count = ids.size, color = color, hint = hint,
        leading = { Checkbox(on == ids.size && ids.isNotEmpty(), { all -> onSelect(if (all) selected + ids else selected - ids) }, partial = on in 1 until ids.size) },
        trailing = actions)
}

@Composable
private fun PinnedStrip(pinned: List<ProjectEntry>, onPin: (String, Boolean) -> Unit) {
    val extra = AppTheme.extra
    Spacer(Modifier.height(10.dp))
    SectionLabel(S.pinned, count = pinned.size)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        pinned.take(6).forEach { p ->
            Row(Modifier.card().padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Icons.Pin, extra.muted, 13.dp)
                Spacer(Modifier.width(6.dp))
                Text(p.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                IconAction(Icons.PinOff, S.unpinUpdate) { onPin(p.id, false) }
            }
        }
        if (pinned.size > 6) Text("+${pinned.size - 6}", color = extra.subtle, modifier = Modifier.align(Alignment.CenterVertically))
    }
}

/** One conflict in a sentence, with the update that fixes it one click away. */
@Composable
internal fun IssueLine(i: CompatIssue, selected: Set<String>, names: Map<String, String>, onAdd: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(Icons.TriangleAlert, MaterialTheme.colorScheme.error, 13.dp)
        Text(describeIssue(i, selected), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, modifier = Modifier.weight(1f))
        val fix = i.fixedByAlsoUpdating?.takeIf { it !in selected && it in names }
        if (fix != null) BlockButton(variant = BlockVariant.Secondary, onClick = { onAdd(fix) }) {
            IconLabel(Icons.Plus, S.also(names[fix]))
        }
    }
}

@Composable
private fun UpdateRow(
    u: AvailableUpdate,
    meta: ProjectMeta?,
    info: VersionInfo?,
    versions: Pair<String, String>,
    checked: Boolean,
    expanded: Boolean,
    busy: Boolean,
    onCheck: (Boolean) -> Unit,
    onExpand: () -> Unit,
    onPin: () -> Unit,
    modifier: Modifier,
    origins: List<Origin> = emptyList(),
    fit: FitState = FitState.UNKNOWN,
    problems: @Composable () -> Unit = {},
) {
    val extra = AppTheme.extra
    Column(modifier.fillMaxWidth().slot(border = if (fit == FitState.BREAKS) MaterialTheme.colorScheme.error else null).clickable(onClick = onExpand)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, onCheck, enabled = !busy)
            ProjectIcon(meta?.iconUrl, u.name, 36.dp, 9.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(u.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    OriginBadges(origins)
                    when (u.releaseType) {
                        "beta" -> Pill("beta", extra.warning, filled = true)
                        "alpha" -> Pill("alpha", MaterialTheme.colorScheme.error, filled = true)
                        else -> Unit
                    }
                    age(u.published ?: info?.published)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = extra.subtle) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(versions.first, style = MaterialTheme.typography.bodySmall, color = extra.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp)); AppIcon(Icons.ChevronRight, extra.subtle, 12.dp); Spacer(Modifier.width(6.dp))
                    Text(versions.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            when (fit) {
                FitState.CHECKING -> CheckingIndicator(14.dp)
                FitState.BREAKS -> Pill(S.doesnt, MaterialTheme.colorScheme.error)
                FitState.BREAKS_ALONE -> Pill(S.doesntFit, extra.subtle)
                FitState.FITS -> if (checked) Pill(S.fits, MaterialTheme.colorScheme.primary)
                FitState.TOGETHER -> Pill(S.comes, extra.warning)
                FitState.UNKNOWN -> Unit
            }
            Spacer(Modifier.width(4.dp))
            IconAction(Icons.Pin, S.pinVersionNo, enabled = !busy, onClick = onPin)
            AppIcon(if (expanded) Icons.ChevronDown else Icons.ChevronRight, extra.muted, 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.padding(start = 60.dp, end = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { problems() }
        AnimatedVisibility(expanded) {
            Box(Modifier.fillMaxWidth().padding(start = 60.dp, end = 16.dp, bottom = 14.dp)) {
                val text = info?.changelog?.let(::plainChangelog)
                SelectionContainer {
                    Text(
                        text ?: if (u.newFileIds.containsKey(Platform.MODRINTH)) S.noChangelog else S.changelog,
                        style = MaterialTheme.typography.bodySmall, color = if (text != null) MaterialTheme.colorScheme.onSurface else extra.subtle,
                        maxLines = 30, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Markdown changelogs as readable plain text. */
internal fun plainChangelog(md: String): String = md
    .replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1")
    .replace(Regex("""(?m)^#{1,6}\s*"""), "")
    .replace(Regex("""(?m)^\s*[-*+]\s+"""), "• ")
    .replace(Regex("""[*_`]{1,3}"""), "")
    .replace(Regex("""<[^>]+>"""), "")
    .replace(Regex("""\n{3,}"""), "\n\n")
    .trim()

private fun age(iso: String?): String? {
    val t = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val d = Duration.between(t, Instant.now())
    return when {
        d.toDays() >= 365 -> S.yAgo(d.toDays() / 365)
        d.toDays() >= 30 -> S.mo(d.toDays() / 30)
        d.toDays() >= 1 -> S.dAgo(d.toDays())
        d.toHours() >= 1 -> S.hAgo(d.toHours())
        else -> S.just
    }
}
