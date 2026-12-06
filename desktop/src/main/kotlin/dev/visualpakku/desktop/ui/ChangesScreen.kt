package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedContent
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.remember
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.changes.ChangesetDiff
import dev.visualpakku.core.changes.FileDiff
import dev.visualpakku.core.changes.LineKind
import dev.visualpakku.core.changes.ProjectChange
import dev.visualpakku.core.changes.ProjectChangeKind
import dev.visualpakku.core.changes.Step
import dev.visualpakku.core.changes.StepState
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.ReviewState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.issues.IssueDelta
import dev.visualpakku.core.issues.IssueFix
import dev.visualpakku.core.issues.IssueSeverity
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.Origin
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.theme.Radii
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * The checkout: 1) what's in the cart, 2) the exact diff from a dry run, 3) live progress while
 * applying, 4) a final step with commit & push.
 */
@Composable
fun ChangesScreen(
    details: PackDetails,
    changes: List<Change>,
    review: ReviewState,
    canPush: Boolean,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onReview: () -> Unit,
    onApply: () -> Unit,
    onCommitMessage: (String) -> Unit,
    onCommit: (push: Boolean) -> Unit,
    onBackToCart: () -> Unit,
    onSync: () -> Unit,
    onClose: () -> Unit,
    /** After a rejected upload: get the new versions, then upload. */
    onGetNewThenUpload: () -> Unit = {},
    issueDelta: IssueDelta? = null,
    onFix: (IssueFix) -> Unit = {},
    /** Planned updates that don't fit the mods around them, one sentence each. */
    updateNotices: List<String> = emptyList(),
    /** The pack's linked instance, for the "update the instance" step. */
    instanceName: String? = null, launcher: LauncherKind? = null,
) {
    val extra = AppTheme.extra
    // after applying: first save it as a version, then update the instance (no versions: straight there)
    val done = review as? ReviewState.Done
    var instanceStep by remember(done != null) { mutableStateOf(false) }
    LaunchedEffect(done?.git?.isRepo, done != null) { if (done != null && done.git?.isRepo != true) instanceStep = true }
    // saved: let the bar top up and the check pop, then move on
    LaunchedEffect(done?.committed == true && !done.uploadRejected) {
        if (done?.committed == true && !done.uploadRejected) { delay(1600); instanceStep = true }
    }
    val stage = when (review) {
        ReviewState.Closed -> 0
        is ReviewState.Staging, is ReviewState.Ready, is ReviewState.Failed -> 1
        is ReviewState.Applying -> 2
        is ReviewState.Done -> if (instanceStep) 4 else 3
    }
    // the same chrome as the other wizards: back to the pack, title, where you are; actions at the bottom
    WizardScreen(
        tr("Planned changes", "Geplante Änderungen"),
        listOf(tr("Changes", "Änderungen"), tr("Review", "Prüfen"), tr("Apply", "Anwenden"), tr("Save", "Sichern"), tr("Update instance", "Instanz aktualisieren")),
        stage, details.summary.name, onBack = onClose, onCancel = null,
    ) {
        AnimatedContent(review::class, transitionSpec = { with(Motion) { fadeThrough(1) } }, modifier = Modifier.weight(1f)) { _ ->
            when (val r = review) {
                ReviewState.Closed -> Cart(changes, onRemove, onClear, onReview, issueDelta, onFix, details, updateNotices)
                is ReviewState.Staging -> LiveSteps(tr("Trying out your changes …", "Probiere deine Änderungen aus …"),
                    tr("They run on a copy first. Nothing is written to your pack yet.", "Sie laufen erst auf einer Kopie. In dein Pack wird noch nichts geschrieben."), r.steps)
                is ReviewState.Ready -> Review(r.staged.diff, r.staged.warnings.filterNot(::isKeyNoise), onBackToCart, onApply, issueDelta, updateNotices)
                is ReviewState.Applying -> LiveSteps(tr("Applying changes …", "Wende Änderungen an …"), null, r.steps)
                is ReviewState.Failed -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        WarningText(r.message, color = MaterialTheme.colorScheme.error)
                        StepList(r.steps)
                    }
                    WizardActions(onBack = onBackToCart)
                }
                is ReviewState.Done -> Done(r, canPush, onCommitMessage, onCommit, onSync, onClose, onGetNewThenUpload, instanceName, launcher,
                    instanceStep = instanceStep, onSkipSave = { instanceStep = true })
            }
        }
    }
}

@Composable
private fun Cart(changes: List<Change>, onRemove: (String) -> Unit, onClear: () -> Unit, onReview: () -> Unit,
                 issueDelta: IssueDelta? = null, onFix: (IssueFix) -> Unit = {},
                 details: PackDetails? = null, updateNotices: List<String> = emptyList()) {
    val extra = AppTheme.extra
    if (changes.isEmpty()) {
        CenteredMessage(tr("Nothing planned yet", "Noch nichts geplant"), icon = Icons.ShoppingBasket)
        return
    }
    WizardActions(start = {
        Text(trn(changes.size, "1 change selected", "${changes.size} changes selected", "1 Änderung ausgewählt", "${changes.size} Änderungen ausgewählt"),
            color = extra.muted)
        TextLink(tr("Clear all", "Alle verwerfen"), onClear, color = extra.muted)
    }) {
        BlockButton(onClick = onReview) { IconLabel(Icons.FileDiff, tr("Review", "Prüfen")) }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (updateNotices.isNotEmpty()) Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().slot(focused = true).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Notices", "Hinweise").uppercase(), style = PixelSection, color = extra.muted)
            updateNotices.forEach { WarningText(it, color = MaterialTheme.colorScheme.error) }
        }
        IssueDeltaList(issueDelta, onFix)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(changes, key = { it.key }) { c ->
                Row(
                    Modifier.fillMaxWidth().animateItem().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val (icon, color) = changeStyle(c)
                    AppIcon(icon, color, 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(changeTitle(c), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        changeDetail(c)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    details?.let { changeOrigins(c, it) }?.takeIf { it.isNotEmpty() }?.let { Box(Modifier.padding(horizontal = 8.dp)) { OriginBadges(it) } }
                    IconAction(Icons.Undo2, tr("Remove from changes", "Aus den Änderungen nehmen")) { onRemove(c.key) }
                }
            }
        }
    }
}

/** Where the project of a change comes from. */
private fun changeOrigins(c: Change, details: PackDetails): List<Origin> = when (c) {
    is Change.Add -> c.hit.slugs.keys.sortedBy { it.ordinal }.map(Origin::of)
    is Change.AddLocalFile -> listOf(Origin.LOCAL_FILE)
    else -> c.projectId?.let(details::projectById)?.let(Origin::of).orEmpty()
}

@Composable
private fun changeStyle(c: Change) = when (c) {
    is Change.Add, is Change.AddLocalFile -> Icons.Plus to MaterialTheme.colorScheme.primary
    is Change.Remove -> Icons.Trash2 to MaterialTheme.colorScheme.error
    is Change.Update -> Icons.ArrowUp to MaterialTheme.colorScheme.secondary
    is Change.SetVersion -> Icons.ArrowRightLeft to MaterialTheme.colorScheme.secondary
    is Change.SetSide -> Icons.Layers to AppTheme.extra.sideBoth
    is Change.Pin -> (if (c.pinned) Icons.Pin else Icons.PinOff) to AppTheme.extra.muted
    is Change.EditInfo -> Icons.Settings to AppTheme.extra.muted
    is Change.SetLoader -> Icons.ArrowUp to MaterialTheme.colorScheme.secondary
    is Change.Resync -> Icons.Link2 to MaterialTheme.colorScheme.secondary
    is Change.Settings -> Icons.Settings to AppTheme.extra.muted
    is Change.EditConfig -> Icons.FileDiff to MaterialTheme.colorScheme.secondary
    is Change.UpdateBase -> Icons.Layers to AppTheme.extra.base
    is Change.EditFiles -> Icons.FileDiff to MaterialTheme.colorScheme.secondary
}

/** A change in a few words, e.g. "Add Sodium". */
fun changeLabel(c: Change): String = changeTitle(c)

private fun changeTitle(c: Change) = when (c) {
    is Change.Add -> tr("Add ${c.hit.name}", "${c.hit.name} hinzufügen")
    is Change.Remove -> tr("Remove ${c.name}", "${c.name} entfernen")
    is Change.Update -> tr("Update ${c.name}", "${c.name} aktualisieren")
    is Change.SetVersion -> tr("Change ${c.name} version", "Version von ${c.name} ändern")
    is Change.SetSide -> tr("${c.name}: ${sideLabel(c.side)}", "${c.name}: ${sideLabel(c.side)}")
    is Change.Pin -> if (c.pinned) tr("Pin ${c.name}", "${c.name} festhalten") else tr("Unpin ${c.name}", "${c.name} freigeben")
    is Change.AddLocalFile -> tr("Add local file ${c.file.fileName}", "Lokale Datei ${c.file.fileName} hinzufügen")
    is Change.EditInfo -> tr("Pack info: ${c.name} ${c.version}", "Pack-Infos: ${c.name} ${c.version}")
    is Change.SetLoader -> Loader(c.loader, c.to).displayName.let { tr("$it ${c.to}", "$it ${c.to}") }
    is Change.Resync -> c.label
    is Change.Settings -> tr("Settings of ${c.name}", "Einstellungen von ${c.name}")
    is Change.EditConfig -> tr("Edit ${c.relPath.substringAfter('/')}", "${c.relPath.substringAfter('/')} bearbeiten")
    is Change.UpdateBase -> tr("Update ${c.modpack} to ${c.versionNumber}", "${c.modpack} auf ${c.versionNumber} aktualisieren")
    is Change.EditFiles -> c.label
}

private fun changeDetail(c: Change): String? = when (c) {
    is Change.Add -> tr("Dependencies are added during review", "Abhängigkeiten kommen beim Prüfen dazu")
    is Change.Remove -> if (c.ids.size > 1) trn(c.ids.size - 1, "and 1 unused dependency", "and ${c.ids.size - 1} unused dependencies",
        "und 1 ungenutzte Abhängigkeit", "und ${c.ids.size - 1} ungenutzte Abhängigkeiten") else null
    is Change.Update -> c.toFile
    is Change.SetVersion -> c.fileName
    is Change.SetLoader -> tr("from ${c.from}. The linked instance gets it when you update it.", "von ${c.from}. Die verknüpfte Instanz bekommt sie beim nächsten Aktualisieren.")
    is Change.EditConfig -> trn(c.options, "1 option changed", "${c.options} options changed", "1 Option geändert", "${c.options} Optionen geändert")
    is Change.EditFiles -> c.summary ?: trn(c.files.size, "1 file", "${c.files.size} files", "1 Datei", "${c.files.size} Dateien")
    is Change.UpdateBase -> tr("from ${c.fromVersion} · ", "von ${c.fromVersion} · ") + trn(c.accepted.size, "1 change taken", "${c.accepted.size} changes taken", "1 Änderung übernommen", "${c.accepted.size} Änderungen übernommen")
    else -> null
}

// -- LIVE PROGRESS --

@Composable
private fun LiveSteps(title: String, subtitle: String?, steps: List<Step>) {
    Column(Modifier.centered(720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        subtitle?.let { Text(it, color = AppTheme.extra.muted) }
        val done = steps.count { it.state == StepState.DONE }
        LinearProgressIndicator(
            progress = { if (steps.isEmpty()) 0f else done.toFloat() / steps.size },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(2.dp)),
        )
        StepList(steps)
    }
}

@Composable
fun StepList(steps: List<Step>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        steps.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    when (s.state) {
                        StepState.RUNNING -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        StepState.DONE -> AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
                        StepState.FAILED -> AppIcon(Icons.CircleX, MaterialTheme.colorScheme.error, 16.dp)
                        StepState.PENDING, StepState.SKIPPED -> AppIcon(Icons.Clock, AppTheme.extra.subtle, 14.dp)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(s.label, color = if (s.state == StepState.PENDING) AppTheme.extra.subtle else MaterialTheme.colorScheme.onSurface)
                s.detail?.let { Text("  ·  $it", style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted) }
            }
        }
    }
}

// -- 2. REVIEW --

/** Pakku's "needs the CurseForge API key" while previewing: nothing the user can or must act on here. */
private fun isKeyNoise(w: String) = w.contains("requires the CurseForge API key", ignoreCase = true)

@Composable
private fun Review(diff: ChangesetDiff, warnings: List<String>, onBack: () -> Unit, onApply: () -> Unit,
                   issueDelta: IssueDelta? = null, updateNotices: List<String> = emptyList()) {
    val extra = AppTheme.extra
    var selectedFile by remember(diff) { mutableStateOf(diff.files.firstOrNull { it.path == "pakku-lock.json" } ?: diff.files.firstOrNull()) }
    var showFiles by remember(diff) { mutableStateOf(false) }
    var sideBySide by remember { mutableStateOf(true) }
    val problems = issueDelta?.introduced.orEmpty().filter { it.severity != IssueSeverity.INFO }
    val risky = problems.isNotEmpty() || updateNotices.isNotEmpty()

    // what changes, and what to look out for
    val summary = @Composable { m: Modifier ->
        Column(m, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (updateNotices.isNotEmpty() || problems.isNotEmpty() || warnings.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().slot(focused = risky).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Notices", "Hinweise").uppercase(), style = PixelSection, color = extra.muted)
                    updateNotices.forEach { WarningText(it, color = MaterialTheme.colorScheme.error) }
                    problems.forEach { issue ->
                        WarningText(tr("New problem: ", "Neues Problem: ") + issue.title,
                            color = if (issue.severity == IssueSeverity.ERROR) MaterialTheme.colorScheme.error else extra.warning)
                    }
                    warnings.forEach { WarningText(it) }
                }
            }
            issueDelta?.resolved?.takeIf { it.isNotEmpty() }?.let {
                Text(trn(it.size, "Fixes 1 problem", "Fixes ${it.size} problems", "Behebt 1 Problem", "Behebt ${it.size} Probleme"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (diff.isEmpty) Text(tr("These changes don't modify anything.", "Diese Änderungen verändern nichts."), color = extra.muted)
            Text(trn(diff.projects.size + diff.info.size, "1 change", "${diff.projects.size + diff.info.size} changes", "1 Änderung", "${diff.projects.size + diff.info.size} Änderungen").uppercase(),
                style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.padding(top = 4.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(diff.info, key = { "info:" + it.first }) { (field, a, b) ->
                    SummaryRow(Icons.Settings, extra.muted, field, "${a.ifBlank { "—" }} → ${b.ifBlank { "—" }}")
                }
                items(diff.projects, key = { it.kind.name + it.name }) { SummaryRow(it) }
            }
        }
    }
    // the files Pakku will write, line by line
    val files = @Composable { m: Modifier ->
        Column(m) {
            Text(tr("File changes", "Dateiänderungen").uppercase(), style = PixelSection, color = extra.muted)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                diff.files.forEach { f ->
                    val active = f == selectedFile
                    Row(
                        Modifier.clip(MaterialTheme.shapes.small).background(if (active) extra.cardHover else extra.card)
                            .clickable { selectedFile = f }.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(f.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                        Spacer(Modifier.width(6.dp))
                        if (f.added > 0) Text("+${f.added}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        if (f.removed > 0) Text(" −${f.removed}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        if (f.hunks.isEmpty()) Text(if (f.isNew) tr(" new", " neu") else tr(" changed", " geändert"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            selectedFile?.let { FileDiffView(it, Modifier.weight(1f)) }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 1000.dp
            val summaryWidth = (maxWidth * 0.4f).coerceIn(380.dp, 560.dp)
            SideEffect { sideBySide = wide && diff.files.isNotEmpty() }
            when {
                // side by side: the summary left, the file diff right
                wide && diff.files.isNotEmpty() -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    summary(Modifier.width(summaryWidth).fillMaxHeight())
                    files(Modifier.weight(1f).fillMaxHeight())
                }
                showFiles -> files(Modifier.fillMaxSize())
                else -> summary(Modifier.widthIn(max = 820.dp).fillMaxHeight())
            }
        }
        WizardActions(onBack, start = {
            // narrow windows: one at a time
            if (!sideBySide && diff.files.isNotEmpty()) TextLink(if (showFiles) tr("Show the summary", "Zusammenfassung zeigen") else tr("Show file changes", "Dateiänderungen zeigen"),
                { showFiles = !showFiles })
        }) {
            if (risky)
                BlockButton(variant = if (issueDelta?.introducesErrors == true || updateNotices.isNotEmpty()) BlockVariant.Danger else BlockVariant.Primary, onClick = onApply, enabled = !diff.isEmpty) {
                    IconLabel(Icons.TriangleAlert, tr("Apply anyway", "Trotzdem anwenden"))
                }
            else BlockButton(onClick = onApply, enabled = !diff.isEmpty) { IconLabel(Icons.Check, tr("Apply", "Anwenden")) }
        }
    }
}

@Composable
private fun SummaryRow(c: ProjectChange) {
    val extra = AppTheme.extra
    val (icon, color, label) = when (c.kind) {
        ProjectChangeKind.ADDED -> Triple(Icons.Plus, MaterialTheme.colorScheme.primary, if (c.asDependency) tr("added as dependency", "als Abhängigkeit") else tr("added", "hinzugefügt"))
        ProjectChangeKind.REMOVED -> Triple(Icons.Trash2, MaterialTheme.colorScheme.error, tr("removed", "entfernt"))
        ProjectChangeKind.UPDATED -> Triple(Icons.ArrowUp, MaterialTheme.colorScheme.secondary, "${c.before} → ${c.after}")
        ProjectChangeKind.SIDE_CHANGED -> Triple(Icons.Layers, extra.sideBoth, "${c.before?.lowercase() ?: "?"} → ${c.after?.lowercase()}")
        ProjectChangeKind.PINNED -> Triple(Icons.Pin, extra.muted, tr("pinned", "festgehalten"))
        ProjectChangeKind.UNPINNED -> Triple(Icons.PinOff, extra.muted, tr("unpinned", "freigegeben"))
    }
    SummaryRow(icon, color, c.name, label)
}

@Composable
private fun SummaryRow(icon: ImageVector, color: Color, title: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(AppTheme.extra.card).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, color, 15.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FileDiffView(file: FileDiff, modifier: Modifier) {
    val extra = AppTheme.extra
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    Box(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surface)) {
        if (file.hunks.isEmpty()) {
            Text(tr("Binary file", "Binärdatei") + ": ${file.path}", color = extra.muted, modifier = Modifier.padding(16.dp))
            return@Box
        }
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().padding(vertical = 6.dp)) {
                file.hunks.forEachIndexed { hi, hunk ->
                    item(key = "h$hi") {
                        Text(hunk.header, style = mono, color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.fillMaxWidth().background(extra.card).padding(horizontal = 12.dp, vertical = 3.dp))
                    }
                    items(hunk.lines.size, key = { "h$hi-$it" }) { li ->
                        val line = hunk.lines[li]
                        val (bg, fg, sign) = when (line.kind) {
                            LineKind.ADDED -> Triple(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), MaterialTheme.colorScheme.primary, "+")
                            LineKind.REMOVED -> Triple(MaterialTheme.colorScheme.error.copy(alpha = 0.12f), MaterialTheme.colorScheme.error, "−")
                            LineKind.CONTEXT -> Triple(Color.Transparent, extra.muted, " ")
                        }
                        Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 12.dp)) {
                            Text((line.oldLine ?: "").toString().padStart(5), style = mono, color = extra.subtle)
                            Text((line.newLine ?: "").toString().padStart(5), style = mono, color = extra.subtle)
                            Text("  $sign ", style = mono, color = fg)
                            Text(line.text, style = mono, color = if (line.kind == LineKind.CONTEXT) extra.muted else MaterialTheme.colorScheme.onSurface, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

// -- 4. DONE --

@Composable
private fun Done(
    r: ReviewState.Done, canPush: Boolean,
    onCommitMessage: (String) -> Unit, onCommit: (Boolean) -> Unit, onSync: () -> Unit, onClose: () -> Unit,
    onGetNewThenUpload: () -> Unit = {},
    instanceName: String? = null, launcher: LauncherKind? = null,
    /** Past saving: the instance is the step now. */
    instanceStep: Boolean = false, onSkipSave: () -> Unit = {},
) {
    val extra = AppTheme.extra
    val d = r.staged.diff
    // the badge pops, then the lines and cards rise in one after another
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(1100, easing = LinearEasing)) }
    fun Modifier.rise(from: Float) = graphicsLayer {
        val t = ((appear.value - from) / 0.35f).coerceIn(0f, 1f).let { Motion.EmphasizedDecelerate.transform(it) }
        alpha = t; translationY = (1f - t) * 14.dp.toPx()
    }
    Column(Modifier.fillMaxSize()) {
    Column(Modifier.weight(1f).centered(720.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SuccessBadge(appear.value)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.rise(0.12f)) {
                Text(tr("Changes applied", "Änderungen angewendet"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(
                        d.projects.count { it.kind == ProjectChangeKind.ADDED }.takeIf { it > 0 }?.let { tr("$it added", "$it hinzugefügt") },
                        d.projects.count { it.kind == ProjectChangeKind.REMOVED }.takeIf { it > 0 }?.let { tr("$it removed", "$it entfernt") },
                        d.projects.count { it.kind == ProjectChangeKind.UPDATED }.takeIf { it > 0 }?.let { tr("$it updated", "$it aktualisiert") },
                        d.projects.count { it.kind !in setOf(ProjectChangeKind.ADDED, ProjectChangeKind.REMOVED, ProjectChangeKind.UPDATED) }
                            .takeIf { it > 0 }?.let { trn(it, "1 setting", "$it settings", "1 Einstellung", "$it Einstellungen") },
                    ).joinToString(" · ").ifEmpty { tr("Pack info updated", "Pack-Infos aktualisiert") },
                    color = extra.muted,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(tr("NEXT", "ALS NÄCHSTES"), style = PixelSection, color = extra.subtle, modifier = Modifier.rise(0.22f))

        // one step at a time: save it as a version, then bring it into the game
        AnimatedContent(instanceStep, Modifier.rise(0.3f), transitionSpec = { with(Motion) { fadeThrough(1) } }) { inInstance ->
            if (!inInstance) SaveCard(r, canPush, onCommitMessage, onCommit, onGetNewThenUpload, onSkipSave)
            else UpdateInstanceCard(instanceName, launcher, onSync)
        }
    }
    WizardActions {
        BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { IconLabel(Icons.Check, tr("Done", "Fertig")) }
    }
    }
}

/** The step after saving: bring the changes into the linked instance (or pick one). */
@Composable
internal fun UpdateInstanceCard(instanceName: String?, launcher: LauncherKind?, onSync: () -> Unit) {
    val extra = AppTheme.extra
    NextCard(Icons.Download, tr("Update instance", "Instanz aktualisieren"), done = false) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            launcher?.let { LauncherLogo(it, 28.dp) }
            Text(
                if (instanceName != null) tr("$instanceName${launcher?.let { " in ${it.displayName}" } ?: ""} doesn't have these changes yet.",
                    "$instanceName${launcher?.let { " in ${it.displayName}" } ?: ""} hat diese Änderungen noch nicht.")
                else tr("No instance is linked yet. Pick one to play these changes.", "Noch keine Instanz verknüpft. Wähle eine, um mit diesen Änderungen zu spielen."),
                color = extra.muted, modifier = Modifier.weight(1f),
            )
            BlockButton(onClick = onSync) {
                IconLabel(Icons.Download, if (instanceName != null) tr("Update instance", "Instanz aktualisieren") else tr("Choose instance", "Instanz wählen"))
            }
        }
    }
}

/**
 * Saving the applied changes as a version. While it saves, an XP bar fills with orbs flying into
 * it; once saved it tops up, the check pops with its burst, and the screen moves on by itself.
 */
@Composable
private fun SaveCard(
    r: ReviewState.Done, canPush: Boolean, onCommitMessage: (String) -> Unit, onCommit: (Boolean) -> Unit,
    onGetNewThenUpload: () -> Unit, onSkip: () -> Unit,
) {
    val extra = AppTheme.extra
    val git = r.git ?: return
    val saving = r.committing != null && !r.committed
    val saved = r.committed && !r.uploadRejected
    NextCard(Icons.GitCommitHorizontal, tr("Save as a version", "Als Version sichern"), done = saved) {
        when {
            saving || saved -> SaveProgress(saving = saving, saved = saved, label = r.committing
                ?: if (r.pushed) tr("Saved and uploaded.", "Gesichert und hochgeladen.") else tr("Saved.", "Gesichert."))
            r.committed && r.uploadRejected -> {
                Text(tr("Saved here, but not uploaded: someone uploaded newer versions in the meantime.",
                    "Hier gesichert, aber nicht hochgeladen: Jemand hat inzwischen neuere Versionen hochgeladen."), color = extra.warning)
                Text(tr("Get those first. Yours are uploaded right after.", "Hol die zuerst. Deine werden direkt danach hochgeladen."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlockButton(enabled = r.committing == null, onClick = onGetNewThenUpload) { IconLabel(Icons.RefreshCw, tr("Get the new versions, then upload", "Neue Versionen holen, dann hochladen")) }
                    r.committing?.let {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    Spacer(Modifier.weight(1f))
                    TextLink(tr("Skip", "Überspringen"), onSkip, color = extra.muted)
                }
                Text(tr("If they change the same lines, the History tab lets you keep yours separately or overwrite what's online.",
                    "Ändern sie dieselben Zeilen, kannst du im Verlauf-Tab deine getrennt behalten oder online überschreiben."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
            else -> {
                TextInput(r.commitMessage, onCommitMessage, placeholder = tr("What changed?", "Was hat sich geändert?"))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    // one button: saving also uploads when the pack is online and you're signed in
                    val upload = canPush && git.remoteUrl != null
                    BlockButton(enabled = r.commitMessage.isNotBlank(), onClick = { onCommit(upload) }) {
                        IconLabel(Icons.Check, tr("Save version", "Version sichern"))
                    }
                    if (upload) TextLink(tr("Save without uploading", "Ohne Hochladen sichern"), { onCommit(false) }, enabled = r.commitMessage.isNotBlank())
                    Spacer(Modifier.weight(1f))
                    TextLink(tr("Skip", "Überspringen"), onSkip, color = extra.muted)
                }
                if (!canPush) Text(tr("Sign in with GitHub in Settings to upload versions.", "Zum Hochladen in den Einstellungen mit GitHub anmelden."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
    }
}

/**
 * Minecraft's XP bar as the save progress: green orbs drift up into it and it fills while saving
 * (slowing down, it can't know how long the upload takes); once saved it tops up in a flash and
 * the check pops beside the label.
 */
@Composable
internal fun SaveProgress(saving: Boolean, saved: Boolean, label: String) {
    val green = MaterialTheme.colorScheme.primary
    val gold = AppTheme.extra.pending
    val track = AppTheme.extra.card
    val outline = MaterialTheme.colorScheme.outline
    val fill = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val check = remember { Animatable(0f) }
    LaunchedEffect(saving) {
        if (saving) fill.animateTo(0.88f, tween(4000, easing = CubicBezierEasing(0.1f, 0.6f, 0.3f, 1f)))
    }
    LaunchedEffect(saved) {
        if (!saved) return@LaunchedEffect
        fill.animateTo(1f, tween(260, easing = Motion.Emphasized))
        coroutineScope {
            launch { flash.animateTo(1f, tween(120)); flash.animateTo(0f, tween(500)) }
            launch { check.animateTo(1f, tween(900, easing = LinearEasing)) }
        }
    }
    // orbs: a looping phase while saving
    val orbs = if (saving) {
        val t = rememberInfiniteTransition()
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing))).value
    } else null
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(40.dp)) {
            if (saved) SuccessBadge(check.value, Modifier.size(40.dp))
            Text(label, color = if (saved) green else AppTheme.extra.muted, style = MaterialTheme.typography.bodyLarge)
        }
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val px = 3.dp.toPx()
            val barH = px * 4
            val top = size.height - barH
            val segments = 18
            val gap = px
            val segW = (size.width - gap * (segments - 1)) / segments
            val filledW = size.width * fill.value
            for (i in 0 until segments) {
                val x = i * (segW + gap)
                drawRect(outline, Offset(x, top), Size(segW, barH))
                drawRect(track, Offset(x + px / 2, top + px / 2), Size(segW - px, barH - px))
                val w = (filledW - x).coerceIn(0f, segW)
                if (w > 0f) {
                    drawRect(green, Offset(x, top), Size(w, barH))
                    // the top pixel row lighter, like the in-game bar
                    drawRect(Color.White.copy(alpha = 0.25f), Offset(x, top), Size(w, px))
                }
            }
            if (flash.value > 0f) drawRect(Color.White.copy(alpha = 0.6f * flash.value), Offset(0f, top), Size(filledW, barH))
            // orbs rise from below the label and fall into the bar's filling edge
            orbs?.let { phase ->
                for (k in 0 until 5) {
                    val p = (phase + k / 5f) % 1f
                    val startX = filledW + (k - 2) * 26.dp.toPx()
                    val x = startX + (filledW - startX) * p
                    val y = (top - 4 * px) * (1f - p) * (1f - p) + top * p - sin(p * Math.PI).toFloat() * 10.dp.toPx()
                    val sx = floor(x / px) * px; val sy = floor(y.coerceAtLeast(0f) / px) * px
                    val a = (if (p < 0.15f) p / 0.15f else if (p > 0.85f) (1f - p) / 0.15f else 1f)
                    drawRect((if (k % 2 == 0) green else gold).copy(alpha = a), Offset(sx.toFloat(), sy.toFloat()), Size(px * 2, px * 2))
                }
            }
        }
    }
}

/** A next step after applying: a block with its icon, title and body; a green check once it's done. */
@Composable
internal fun NextCard(icon: ImageVector, title: String, done: Boolean, modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().panel().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Crossfade(done, animationSpec = tween(Motion.MEDIUM)) { ok ->
                AppIcon(if (ok) Icons.CircleCheck else icon, MaterialTheme.colorScheme.primary, 18.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        body()
    }
}

/**
 * The check that pops in when changes are applied: a grass-green block bounces in, the check
 * draws itself, and little pixel squares burst outward and fade, like experience orbs. [t] runs 0→1.
 */
@Composable
private fun SuccessBadge(t: Float, modifier: Modifier = Modifier.size(56.dp)) {
    val green = MaterialTheme.colorScheme.primary
    val gold = AppTheme.extra.pending
    val pop = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
    val burst = ((t - 0.05f) / 0.6f).coerceIn(0f, 1f)
    val check = ((t - 0.15f) / 0.25f).coerceIn(0f, 1f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(120.dp)) {
            if (burst in 0.001f..0.999f) {
                val eased = Motion.EmphasizedDecelerate.transform(burst)
                val px = 4.dp.toPx()
                for (i in 0 until 12) {
                    val a = Math.toRadians(i * 30.0 + 15.0 * (i % 2))
                    val dist = (22.dp.toPx() + eased * (30.dp.toPx() + (i % 3) * 8.dp.toPx()))
                    val c = center + Offset((cos(a) * dist).toFloat(), (sin(a) * dist).toFloat())
                    // snapped to whole pixels: they stay crisp squares
                    val x = floor(c.x / px) * px; val y = floor(c.y / px) * px
                    drawRect((if (i % 3 == 0) gold else green).copy(alpha = 1f - burst), Offset(x, y), Size(px, px))
                }
            }
        }
        Box(
            Modifier.fillMaxSize(0.86f).graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = (pop.value * 2f).coerceAtMost(1f) }
                .panel(green.copy(alpha = 0.18f), corner = Radii.sm),
            contentAlignment = Alignment.Center,
        ) {
            // the check draws itself: short stroke down, long stroke up, in square pixel steps
            Canvas(Modifier.size(24.dp)) {
                val px = size.width / 12f
                val cells = listOf(2 to 6, 3 to 7, 4 to 8, 5 to 9, 6 to 8, 7 to 7, 8 to 6, 9 to 5, 10 to 4, 11 to 3)
                val shown = (cells.size * check).toInt()
                cells.take(shown).forEach { (x, y) ->
                    drawRect(green, Offset((x - 1) * px, (y - 1) * px), Size(px * 1.5f, px * 1.5f))
                }
            }
        }
    }
}
