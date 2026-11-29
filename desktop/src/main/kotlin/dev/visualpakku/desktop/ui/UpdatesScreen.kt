package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
 * The update manager, a two-step wizard. 1) Choose: every update with its changelog and whether it
 * fits the mods around it (read from the jars), with the update that fixes a conflict one click
 * away. 2) Confirm: what gets updated and what's left to look out for, then into the planned changes.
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
    var step by remember { mutableStateOf(0) }
    var skipCheck by remember { mutableStateOf(false) }

    val report = (compat as? dev.visualpakku.desktop.state.CompatState.Ready)?.report
    val issues = remember(report, selected) { report?.check(selected).orEmpty() }
    val safe = remember(report, selected) { report?.safeSubset(selected) ?: selected }
    val checking = compat is dev.visualpakku.desktop.state.CompatState.Checking && !skipCheck
    val names = byId.mapValues { it.value.name }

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

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackLink(details.summary.name, onClose)
            Spacer(Modifier.width(8.dp))
            Text(tr("Update mods", "Mods aktualisieren"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(24.dp))
            if (available.isNotEmpty()) Stepper(listOf(tr("Choose", "Auswählen"), tr("Confirm", "Bestätigen")), step) { if (it < step) step = it }
            Spacer(Modifier.weight(1f))
            if (step == 0) BlockButton(variant = BlockVariant.Secondary, enabled = updates != UpdatesState.Checking, onClick = onCheck) {
                IconLabel(Icons.RefreshCw, if (updates == UpdatesState.Checking) tr("Checking …", "Prüfe …") else tr("Check again", "Erneut prüfen"))
            }
        }
        Spacer(Modifier.height(16.dp))

        when {
            updates == UpdatesState.NotChecked || updates == UpdatesState.Checking ->
                LoadingState(tr("Asking Modrinth and CurseForge for new versions …", "Frage Modrinth und CurseForge nach neuen Versionen …"))
            available.isEmpty() ->
                CenteredMessage(tr("Everything is up to date", "Alles aktuell"), tr("No mod has a newer matching version.", "Für keinen Mod gibt es eine neuere passende Version."), icon = Icons.Check)
            step == 0 -> Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                // the updates
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(trn(available.size, "1 update", "${available.size} updates", "1 Update", "${available.size} Updates"), color = extra.muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { selected = byId.keys }) { Text(tr("All", "Alle")) }
                        TextButton(onClick = { selected = available.filter { it.isStable }.map { it.projectId }.toSet() }) { Text(tr("Stable only", "Nur stabile")) }
                        if (report != null) TextButton(onClick = { selected = report.safeSubset(byId.keys) }) { Text(tr("Everything that fits", "Alles, was passt")) }
                        TextButton(onClick = { selected = emptySet() }) { Text(tr("None", "Keine")) }
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(available, key = { it.projectId }) { u ->
                            val entry = details.projectById(u.projectId)
                            val on = u.projectId in selected
                            val mine = issues.filter { u.projectId in it.causedBy }
                            val alone = report?.perUpdate?.get(u.projectId).orEmpty()
                            val fit = when {
                                checking -> FitState.CHECKING
                                report == null -> FitState.UNKNOWN
                                on && mine.isNotEmpty() -> FitState.BREAKS
                                !on && alone.isNotEmpty() -> FitState.BREAKS_ALONE
                                else -> FitState.FITS
                            }
                            UpdateRow(
                                u, entry?.let { meta[it.id] }, infos[u.newFileIds[Platform.MODRINTH]], versions(u),
                                checked = on, expanded = expanded == u.projectId, busy = u.projectId in busy,
                                onCheck = { selected = if (it) selected + u.projectId else selected - u.projectId },
                                onExpand = { expanded = if (expanded == u.projectId) null else u.projectId },
                                onPin = { onPin(u.projectId, true) },
                                modifier = Modifier.animateItem(),
                                origins = entry?.let(dev.visualpakku.core.model.Origin::of).orEmpty(),
                                fit = fit,
                                problems = { if (on) mine.forEach { i -> IssueLine(i, selected, names) { fix -> selected = selected + fix } } },
                            )
                        }
                    }
                    if (pinned.isNotEmpty()) PinnedStrip(pinned, onPin)
                }
                // what the selection does
                SelectionPanel(compat, skipCheck, issues, selected, safe, names,
                    onSkip = { skipCheck = true }, onAdd = { selected = selected + it }, onSafe = { selected = safe },
                    onContinue = { step = 1 }, modifier = Modifier.width(340.dp).fillMaxHeight())
            }
            else -> ConfirmStep(selected.mapNotNull { byId[it] }.sortedBy { it.name.lowercase() }, ::versions, issues, safe, names, meta,
                onBack = { step = 0 }, onApply = onApply, modifier = Modifier.weight(1f))
        }
    }
}

private enum class FitState { CHECKING, UNKNOWN, FITS, BREAKS, BREAKS_ALONE }

@Composable
private fun SelectionPanel(
    compat: dev.visualpakku.desktop.state.CompatState, skipCheck: Boolean, issues: List<dev.visualpakku.core.compat.CompatIssue>,
    selected: Set<String>, safe: Set<String>, names: Map<String, String>,
    onSkip: () -> Unit, onAdd: (String) -> Unit, onSafe: () -> Unit, onContinue: () -> Unit, modifier: Modifier,
) {
    val extra = AppTheme.extra
    val checking = compat is dev.visualpakku.desktop.state.CompatState.Checking && !skipCheck
    Column(modifier.panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(trn(selected.size, "1 update selected", "${selected.size} updates selected", "1 Update ausgewählt", "${selected.size} Updates ausgewählt"),
            style = MaterialTheme.typography.titleMedium)
        Text(tr("Mods state in their files which versions of other mods they work with. Visual Pakku reads them for every update.",
            "Mods geben in ihren Dateien an, mit welchen Versionen anderer Mods sie laufen. Visual Pakku liest das für jedes Update."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        when {
            checking -> {
                val c = compat as dev.visualpakku.desktop.state.CompatState.Checking
                Text(tr("Reading the mod files …", "Lese die Mod-Dateien …"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (c.total > 0) LinearProgressIndicator({ c.done / c.total.toFloat() }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = onSkip, contentPadding = PaddingValues(0.dp)) { Text(tr("Don't wait for the check", "Nicht auf die Prüfung warten"), color = extra.muted) }
            }
            compat is dev.visualpakku.desktop.state.CompatState.Failed ->
                WarningText(tr("Couldn't check the mod files (${compat.message}). You can still update.", "Konnte die Mod-Dateien nicht prüfen (${compat.message}). Aktualisieren geht trotzdem."))
            compat !is dev.visualpakku.desktop.state.CompatState.Ready -> Unit
            issues.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 16.dp)
                Text(tr("Everything selected fits together.", "Alles Ausgewählte passt zusammen."), color = MaterialTheme.colorScheme.primary)
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(Icons.TriangleAlert, MaterialTheme.colorScheme.error, 16.dp)
                    Text(trn(issues.size, "1 conflict: the game won't start", "${issues.size} conflicts: the game won't start",
                        "1 Konflikt: Das Spiel startet nicht", "${issues.size} Konflikte: Das Spiel startet nicht"), color = MaterialTheme.colorScheme.error)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    issues.forEach { i ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(i.causedBy.mapNotNull { names[it] }.joinToString(" + "), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(describeIssue(i, selected), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                            val fix = i.fixedByAlsoUpdating?.takeIf { it !in selected && it in names }
                            if (fix != null) BlockButton(variant = BlockVariant.Secondary, onClick = { onAdd(fix) }) {
                                IconLabel(Icons.Plus, tr("Also update ${names[fix]}", "${names[fix]} mitaktualisieren"))
                            }
                            else if (i.fixedByAlsoUpdating == null) Text(tr("No update fixes this yet: leave it out or wait for a new version.",
                                "Noch kein Update behebt das: Lass es weg oder warte auf eine neue Version."), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                        }
                    }
                }
                if (safe != selected && safe.isNotEmpty()) TextButton(onClick = onSafe, contentPadding = PaddingValues(0.dp)) {
                    Text(trn(safe.size, "Keep only the one that fits", "Keep only the ${safe.size} that fit", "Nur das passende behalten", "Nur die ${safe.size} passenden behalten"))
                }
            }
        }
        // the conflicts take the room (and scroll); otherwise push the button down
        if (compat !is dev.visualpakku.desktop.state.CompatState.Ready || issues.isEmpty() || checking) Spacer(Modifier.weight(1f))
        BlockButton(enabled = selected.isNotEmpty() && !checking, onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.ArrowRight, tr("Continue", "Weiter"))
        }
    }
}

@Composable
private fun ConfirmStep(
    chosen: List<AvailableUpdate>, versions: (AvailableUpdate) -> Pair<String, String>,
    issues: List<dev.visualpakku.core.compat.CompatIssue>, safe: Set<String>, names: Map<String, String>, meta: Map<String, ProjectMeta>,
    onBack: () -> Unit, onApply: (Set<String>) -> Unit, modifier: Modifier,
) {
    val extra = AppTheme.extra
    val all = chosen.map { it.projectId }.toSet()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f).widthIn(max = 820.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (issues.isNotEmpty()) Column(Modifier.fillMaxWidth().slot(focused = true).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Notices", "Hinweise").uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.muted)
                issues.forEach { WarningText(describeIssue(it, all), color = MaterialTheme.colorScheme.error) }
            }
            Text(trn(chosen.size, "1 update", "${chosen.size} updates", "1 Update", "${chosen.size} Updates").uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.muted)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(chosen, key = { it.projectId }) { u ->
                    val (from, to) = versions(u)
                    val bad = issues.any { u.projectId in it.causedBy }
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card).padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ProjectIcon(meta[u.projectId]?.iconUrl, u.name, 24.dp, 4.dp)
                        Text(u.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("$from  →  $to", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 360.dp))
                        if (bad) Pill(tr("Doesn't fit", "Passt nicht"), MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onBack) { IconLabel(Icons.ArrowLeft, tr("Back", "Zurück")) }
            Spacer(Modifier.weight(1f))
            if (issues.isEmpty()) BlockButton(onClick = { onApply(all) }) {
                IconLabel(Icons.ArrowUp, trn(all.size, "Add 1 update to the planned changes", "Add ${all.size} updates to the planned changes",
                    "1 Update zu den geplanten Änderungen", "${all.size} Updates zu den geplanten Änderungen"))
            } else {
                TextButton(onClick = { onApply(all) }) { Text(tr("Add all anyway", "Trotzdem alle übernehmen"), color = MaterialTheme.colorScheme.error) }
                BlockButton(enabled = safe.isNotEmpty(), onClick = { onApply(safe) }) {
                    IconLabel(Icons.ArrowUp, trn(safe.size, "Add only the one that fits", "Add only the ${safe.size} that fit", "Nur das passende übernehmen", "Nur die ${safe.size} passenden übernehmen"))
                }
            }
        }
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
    Column(modifier.fillMaxWidth().slot(focused = fit == FitState.BREAKS)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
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
