package dev.visualpakku.desktop.ui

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
    compat: dev.visualpakku.desktop.state.CompatState = dev.visualpakku.desktop.state.CompatState.Idle,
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

    val report = (compat as? dev.visualpakku.desktop.state.CompatState.Ready)?.report
    val issues = remember(report, selected) { report?.check(selected).orEmpty() }
    val safe = remember(report, selected) { report?.safeSubset(selected) ?: selected }
    val checking = compat is dev.visualpakku.desktop.state.CompatState.Checking && !skipCheck
    val names = byId.mapValues { it.value.name }
    // Updates that only fit together with others (Create + Aeronautics) are a notice and get selected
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
        title = tr("Update mods", "Mods aktualisieren"),
        steps = emptyList(), step = 0, showSteps = false,
        backLabel = details.summary.name, onBack = onClose, onCancel = onClose,
        actions = {
            BlockButton(variant = BlockVariant.Secondary, enabled = updates != UpdatesState.Checking, onClick = onCheck) {
                IconLabel(Icons.RefreshCw, if (updates == UpdatesState.Checking) tr("Checking …", "Prüfe …") else tr("Check again", "Erneut prüfen"))
            }
        },
    ) {
        when {
            updates == UpdatesState.NotChecked || updates == UpdatesState.Checking ->
                LoadingState(tr("Asking Modrinth and CurseForge for new versions …", "Frage Modrinth und CurseForge nach neuen Versionen …"))
            available.isEmpty() ->
                CenteredMessage(tr("Everything is up to date", "Alles aktuell"), tr("No mod has a newer matching version.", "Für keinen Mod gibt es eine neuere passende Version."), icon = Icons.Check)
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
                        origins = entry?.let(dev.visualpakku.core.model.Origin::of).orEmpty(),
                        fit = fit,
                        problems = {
                            val with = needs[u.projectId]
                            when {
                                on && mine.isNotEmpty() -> mine.forEach { i -> IssueLine(i, selected, names) { fix -> selected = selected + fix } }
                                with != null -> NoticeLine(
                                    tr("Needs ${with.joinToString { names[it] ?: it }} updated too", "Braucht auch das Update von ${with.joinToString { names[it] ?: it }}"),
                                    if (on) tr("selected together", "zusammen ausgewählt") else tr("ticking it selects both", "Anhaken wählt beide aus"))
                                !on -> alone.forEach { i -> IssueLine(i, selected, names) { fix -> selected = selected + fix } }
                            }
                            // needs a newer loader: it's planned along with the update
                            report?.loaderTooOld(setOf(u.projectId))?.firstOrNull()?.let { need ->
                                val l = report.loader?.let { dev.visualpakku.core.model.Loader(it.first, it.second) }
                                NoticeLine(tr("Needs ${l?.displayName ?: need.loader} ${need.range}, the pack has ${l?.version}", "Braucht ${l?.displayName ?: need.loader} ${need.range}, das Pack hat ${l?.version}"),
                                    tr("a fitting version is planned along with it", "eine passende Version wird mit eingeplant"))
                            }
                        },
                    )
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (conflicting.isNotEmpty()) {
                        item(key = "h:conflicts") {
                            SectionHeader(tr("Conflicts", "Konflikte"), conflicting, selected, { selected = it }, MaterialTheme.colorScheme.error,
                                tr("Break other mods on their own: not selected", "Brechen allein schon andere Mods: nicht ausgewählt"), Modifier.animateItem())
                        }
                        items(conflicting, key = { it.projectId }) { row(it, Modifier.animateItem()) }
                    }
                    if (together.isNotEmpty()) {
                        item(key = "h:together") {
                            SectionHeader(tr("Update together", "Zusammen aktualisieren"), together, selected, { selected = it }, extra.warning,
                                tr("Need another update to fit: selected together", "Passen nur mit einem anderen Update: zusammen ausgewählt"),
                                Modifier.animateItem().padding(top = if (conflicting.isNotEmpty()) 14.dp else 0.dp))
                        }
                        items(together, key = { it.projectId }) { row(it, Modifier.animateItem()) }
                    }
                    item(key = "h:fits") {
                        SectionHeader(
                            if (report != null) tr("Fit", "Passen") else tr("Updates", "Updates"), fitting, selected, { selected = it }, extra.muted,
                            if (report != null) tr("Fit the other mods", "Passen zu den anderen Mods") else null,
                            Modifier.animateItem().padding(top = if (conflicting.isNotEmpty() || together.isNotEmpty()) 14.dp else 0.dp),
                        ) {
                            BlockButton(variant = BlockVariant.Secondary, onClick = {
                                val ids = fitting.map { it.projectId }.toSet()
                                selected = selected - ids + fitting.filter { it.isStable }.map { it.projectId }
                            }) { Text(tr("Only stable", "Nur stabile")) }
                        }
                    }
                    items(fitting, key = { it.projectId }) { row(it, Modifier.animateItem()) }
                }
                if (pinned.isNotEmpty()) PinnedStrip(pinned, onPin)
                WizardFooter(onBack = null, start = {
                    if (issues.isNotEmpty()) Text(tr("The conflicts come along as notices in the planned changes.", "Die Konflikte kommen als Hinweise mit in die geplanten Änderungen."),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }) {
                    val conflicts = issues.isNotEmpty()
                    BlockButton(enabled = selected.isNotEmpty(), variant = if (conflicts) BlockVariant.Warning else BlockVariant.Primary, onClick = { if (conflicts) confirm = true else onApply(selected) }) {
                        IconLabel(if (conflicts) Icons.TriangleAlert else Icons.ArrowUp,
                            trn(selected.size, "Update 1 mod", "Update ${selected.size} mods", "1 Mod aktualisieren", "${selected.size} Mods aktualisieren"))
                    }
                }
            }
        }
    }
    if (confirm) Modal({ confirm = false }, width = 560.dp) {
        Text(tr("Update despite the conflicts?", "Trotz der Konflikte aktualisieren?"), style = MaterialTheme.typography.titleLarge)
        Text(trn(issues.size, "With this selection a mod won't load, so the game won't start:",
            "With this selection ${issues.size} mods won't load, so the game won't start:",
            "Mit dieser Auswahl lädt ein Mod nicht, das Spiel startet also nicht:",
            "Mit dieser Auswahl laden ${issues.size} Mods nicht, das Spiel startet also nicht:"), color = extra.muted)
        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            issues.forEach { WarningText(describeIssue(it, selected), color = MaterialTheme.colorScheme.error) }
        }
        Text(tr("They come along as notices in the planned changes, nothing is applied yet.",
            "Sie stehen als Hinweise in den geplanten Änderungen, angewendet wird noch nichts."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { confirm = false }) { Text(tr("Cancel", "Abbrechen")) }
            if (safe.isNotEmpty() && safe != selected) BlockButton(variant = BlockVariant.Secondary, onClick = { confirm = false; onApply(safe) }) {
                Text(trn(safe.size, "Only the one that fits", "Only the ${safe.size} that fit", "Nur das passende", "Nur die ${safe.size} passenden"))
            }
            BlockButton(variant = BlockVariant.Warning, onClick = { confirm = false; onApply(selected) }) {
                IconLabel(Icons.TriangleAlert, tr("Update anyway", "Trotzdem aktualisieren"))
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
    compat: dev.visualpakku.desktop.state.CompatState, skipCheck: Boolean, issues: List<dev.visualpakku.core.compat.CompatIssue>,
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
        compat is dev.visualpakku.desktop.state.CompatState.Checking && !skipCheck -> Row(
            box.background(extra.card).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Checking whether the updates fit the other mods …", "Prüfe, ob die Updates zu den anderen Mods passen …"), style = MaterialTheme.typography.bodyMedium)
            if (compat.total > 0) LinearProgressIndicator({ compat.done / compat.total.toFloat() }, Modifier.weight(1f)) else LinearProgressIndicator(Modifier.weight(1f))
            TextButton(onClick = onSkip) { Text(tr("Don't wait", "Nicht warten"), color = extra.muted) }
        }
        compat is dev.visualpakku.desktop.state.CompatState.Failed -> Row(box.background(extra.warning.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            WarningText(tr("Couldn't check the mod files (${compat.message}). You can still update.", "Konnte die Mod-Dateien nicht prüfen (${compat.message}). Aktualisieren geht trotzdem."))
        }
        compat !is dev.visualpakku.desktop.state.CompatState.Ready -> Unit
        issues.isEmpty() -> Row(box.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 16.dp)
            Text(tr("No conflicts: the selected updates fit the other mods.", "Keine Konflikte: Die ausgewählten Updates passen zu den anderen Mods."), color = MaterialTheme.colorScheme.primary)
            if (together > 0) Text(trn(together, "1 of them needs another update and comes with it.", "$together of them need another update and come with it.",
                "1 davon braucht ein anderes Update und kommt mit ihm.", "$together davon brauchen ein anderes Update und kommen mit ihm."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        else -> Column(box.background(error.copy(alpha = 0.12f)).border(1.dp, error.copy(alpha = 0.6f), MaterialTheme.shapes.small)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Icons.TriangleAlert, error, 16.dp)
                Text(trn(issues.size, "1 conflict found while checking the updates", "${issues.size} conflicts found while checking the updates",
                    "1 Konflikt beim Prüfen der Updates gefunden", "${issues.size} Konflikte beim Prüfen der Updates gefunden"),
                    color = error, fontWeight = FontWeight.SemiBold)
                Text(if (selectionFits) trn(issues.size, "The update isn't selected.", "Those updates aren't selected.", "Das Update ist nicht ausgewählt.", "Diese Updates sind nicht ausgewählt.")
                    else tr("Selected updates are involved.", "Ausgewählte Updates sind betroffen."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.weight(1f))
                if (!selectionFits && safe != selected && safe.isNotEmpty()) TextButton(onClick = onSafe) {
                    Text(trn(safe.size, "Keep only the one that fits", "Keep only the ${safe.size} that fit", "Nur das passende behalten", "Nur die ${safe.size} passenden behalten"))
                }
                // the whole row opens and closes the list; the chevron only shows which way
                val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, androidx.compose.animation.core.tween(Motion.MEDIUM))
                Box(Modifier.graphicsLayer { rotationZ = turn }) { AppIcon(Icons.ChevronDown, error, 16.dp) }
            }
            AnimatedVisibility(open) {
                Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(start = 40.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    issues.forEach { i ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(i.causedBy.mapNotNull { names[it] }.joinToString(" + "), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            IssueLine(i, selected, names, onAdd)
                            if (i.fixedByAlsoUpdating == null) Text(tr("No update fixes this yet: leave it out or wait for a new version.",
                                "Noch kein Update behebt das: Lass es weg oder warte auf eine neue Version."), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                        }
                    }
                }
            }
        }
    }
}

/** A list section: a checkbox for all of it, the name and count, a hint, and actions on the right. */
@Composable
private fun SectionHeader(
    title: String, updates: List<AvailableUpdate>, selected: Set<String>, onSelect: (Set<String>) -> Unit,
    color: androidx.compose.ui.graphics.Color, hint: String?, modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val ids = updates.map { it.projectId }.toSet()
    val on = ids.count { it in selected }
    Row(modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Checkbox(on == ids.size && ids.isNotEmpty(), { all -> onSelect(if (all) selected + ids else selected - ids) }, partial = on in 1 until ids.size)
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = color)
        Text("${ids.size}", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
        Box(Modifier.weight(1f)) { hint?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        actions()
    }
}

@Composable
private fun PinnedStrip(pinned: List<dev.visualpakku.core.model.ProjectEntry>, onPin: (String, Boolean) -> Unit) {
    val extra = AppTheme.extra
    Spacer(Modifier.height(10.dp))
    Text(tr("PINNED", "FESTGEHALTEN") + "  ${pinned.size}", style = MaterialTheme.typography.labelSmall, color = extra.muted)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        pinned.take(6).forEach { p ->
            Row(Modifier.clip(MaterialTheme.shapes.medium).background(extra.card).padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Icons.Pin, extra.muted, 13.dp)
                Spacer(Modifier.width(6.dp))
                Text(p.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                IconAction(Icons.PinOff, tr("Unpin: update again", "Freigeben: wieder aktualisieren")) { onPin(p.id, false) }
            }
        }
        if (pinned.size > 6) Text("+${pinned.size - 6}", color = extra.subtle, modifier = Modifier.align(Alignment.CenterVertically))
    }
}

/** One conflict in a sentence, with the update that fixes it one click away. */
@Composable
internal fun IssueLine(i: dev.visualpakku.core.compat.CompatIssue, selected: Set<String>, names: Map<String, String>, onAdd: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(Icons.TriangleAlert, MaterialTheme.colorScheme.error, 13.dp)
        Text(describeIssue(i, selected), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted, modifier = Modifier.weight(1f))
        val fix = i.fixedByAlsoUpdating?.takeIf { it !in selected && it in names }
        if (fix != null) BlockButton(variant = BlockVariant.Secondary, onClick = { onAdd(fix) }) {
            IconLabel(Icons.Plus, tr("Also update ${names[fix]}", "${names[fix]} mitaktualisieren"))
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
    origins: List<dev.visualpakku.core.model.Origin> = emptyList(),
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
                FitState.CHECKING -> CircularProgressIndicator(Modifier.size(14.dp))
                FitState.BREAKS -> Pill(tr("Doesn't fit", "Passt nicht"), MaterialTheme.colorScheme.error)
                FitState.BREAKS_ALONE -> Pill(tr("Doesn't fit alone", "Passt allein nicht"), extra.subtle)
                FitState.FITS -> if (checked) Pill(tr("Fits", "Passt"), MaterialTheme.colorScheme.primary)
                FitState.TOGETHER -> Pill(tr("Comes with another", "Kommt mit einem anderen"), extra.warning)
                FitState.UNKNOWN -> Unit
            }
            Spacer(Modifier.width(4.dp))
            IconAction(Icons.Pin, tr("Pin this version (no more updates)", "Diese Version festhalten (keine Updates mehr)"), enabled = !busy, onClick = onPin)
            AppIcon(if (expanded) Icons.ChevronDown else Icons.ChevronRight, extra.muted, 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.padding(start = 60.dp, end = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { problems() }
        AnimatedVisibility(expanded) {
            Box(Modifier.fillMaxWidth().padding(start = 60.dp, end = 16.dp, bottom = 14.dp)) {
                val text = info?.changelog?.let(::plainChangelog)
                SelectionContainer {
                    Text(
                        text ?: if (u.newFileIds.containsKey(Platform.MODRINTH)) tr("No changelog provided.", "Kein Changelog angegeben.") else tr("Changelog only available on Modrinth.", "Changelog nur auf Modrinth verfügbar."),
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
        d.toDays() >= 365 -> tr("${d.toDays() / 365} y ago", "vor ${d.toDays() / 365} J.")
        d.toDays() >= 30 -> tr("${d.toDays() / 30} mo ago", "vor ${d.toDays() / 30} Mon.")
        d.toDays() >= 1 -> tr("${d.toDays()} d ago", "vor ${d.toDays()} T.")
        d.toHours() >= 1 -> tr("${d.toHours()} h ago", "vor ${d.toHours()} Std.")
        else -> tr("just now", "gerade eben")
    }
}
