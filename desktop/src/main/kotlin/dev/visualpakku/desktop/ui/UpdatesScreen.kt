package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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

/** Update manager: review, select and apply updates, pin versions. */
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
) {
    val extra = AppTheme.extra
    LaunchedEffect(Unit) { if (updates == UpdatesState.NotChecked) onCheck() }
    val available = (updates as? UpdatesState.Checked)?.available?.values?.sortedBy { it.name.lowercase() }.orEmpty()
    var selected by remember(updates) { mutableStateOf(available.filter { it.isStable }.map { it.projectId }.toSet()) }
    var expanded by remember { mutableStateOf<String?>(null) }

    // Version numbers + changelogs for the new Modrinth versions.
    val metadata = LocalMetadata.current
    val infos by produceState(emptyMap<String, VersionInfo>(), available, metadata) {
        val ids = available.mapNotNull { it.newFileIds[Platform.MODRINTH] }
        if (metadata != null && ids.isNotEmpty()) value = metadata.versions(ids)
    }
    val pinned = details.projects.filter { it.pinned }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackLink(details.summary.name, onClose)
            Spacer(Modifier.width(8.dp))
            Text(tr("Updates", "Updates"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, enabled = updates != UpdatesState.Checking, onClick = onCheck) {
                IconLabel(Icons.RefreshCw, if (updates == UpdatesState.Checking) tr("Checking …", "Prüfe …") else tr("Check again", "Erneut prüfen"))
            }
            Spacer(Modifier.width(8.dp))
            BlockButton(enabled = selected.isNotEmpty() && busy.isEmpty(), onClick = { onApply(selected) }) {
                IconLabel(Icons.ArrowUp, tr("Update selected (${selected.size})", "Ausgewählte aktualisieren (${selected.size})"))
            }
        }
        Spacer(Modifier.height(14.dp))

        when (updates) {
            UpdatesState.NotChecked, UpdatesState.Checking -> Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(tr("Asking Modrinth and CurseForge for new versions …", "Frage Modrinth und CurseForge nach neuen Versionen …"), color = extra.muted)
            }
            is UpdatesState.Checked -> {
                if (available.isEmpty()) {
                    CenteredMessage(tr("Everything is up to date", "Alles aktuell"), tr("No mod has a newer matching version.", "Für keinen Mod gibt es eine neuere passende Version."), icon = Icons.Check)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(trn(available.size, "1 update", "${available.size} updates", "1 Update", "${available.size} Updates"), color = extra.muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { selected = available.map { it.projectId }.toSet() }) { Text(tr("All", "Alle")) }
                        TextButton(onClick = { selected = available.filter { it.isStable }.map { it.projectId }.toSet() }) { Text(tr("Stable only", "Nur stabile")) }
                        TextButton(onClick = { selected = emptySet() }) { Text(tr("None", "Keine")) }
                    }
                    // fill = false: the pinned section follows the list instead of sticking to the window bottom
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(available, key = { it.projectId }) { u ->
                            val entry = details.projectById(u.projectId)
                            UpdateRow(
                                u, entry?.let { meta[it.id] }, infos[u.newFileIds[Platform.MODRINTH]],
                                checked = u.projectId in selected, expanded = expanded == u.projectId, busy = u.projectId in busy,
                                onCheck = { selected = if (it) selected + u.projectId else selected - u.projectId },
                                onExpand = { expanded = if (expanded == u.projectId) null else u.projectId },
                                onPin = { onPin(u.projectId, true) },
                                modifier = Modifier.animateItem(),
                                origins = entry?.let(dev.visualpakku.core.model.Origin::of).orEmpty(),
                            )
                        }
                    }
                }
            }
        }

        if (pinned.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(tr("PINNED", "FESTGEHALTEN") + "  ${pinned.size}", style = MaterialTheme.typography.labelSmall, color = extra.muted)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                pinned.take(8).forEach { p ->
                    Row(
                        Modifier.clip(MaterialTheme.shapes.medium).background(extra.card).padding(start = 10.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(Icons.Pin, extra.muted, 13.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(p.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                        IconAction(Icons.PinOff, tr("Unpin: update again", "Freigeben: wieder aktualisieren")) { onPin(p.id, false) }
                    }
                }
                if (pinned.size > 8) Text("+${pinned.size - 8}", color = extra.subtle, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
    }
}

@Composable
private fun UpdateRow(
    u: AvailableUpdate,
    meta: ProjectMeta?,
    info: VersionInfo?,
    checked: Boolean,
    expanded: Boolean,
    busy: Boolean,
    onCheck: (Boolean) -> Unit,
    onExpand: () -> Unit,
    onPin: () -> Unit,
    modifier: Modifier,
    origins: List<dev.visualpakku.core.model.Origin> = emptyList(),
) {
    val extra = AppTheme.extra
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card)) {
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
                    // Version numbers when they differ; otherwise the file names (which always differ for an update).
                    val fromVersion = meta?.versionNumber; val toVersion = info?.versionNumber
                    val useVersions = fromVersion != null && toVersion != null && fromVersion != toVersion
                    val from = if (useVersions) fromVersion!! else u.currentFile ?: fromVersion.orEmpty()
                    val to = if (useVersions) toVersion!! else u.newFile ?: toVersion.orEmpty()
                    Text(from, style = MaterialTheme.typography.bodySmall, color = extra.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp)); AppIcon(Icons.ChevronRight, extra.subtle, 12.dp); Spacer(Modifier.width(6.dp))
                    Text(to, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            IconAction(Icons.Pin, tr("Pin this version (no more updates)", "Diese Version festhalten (keine Updates mehr)"), enabled = !busy, onClick = onPin)
            AppIcon(if (expanded) Icons.ChevronDown else Icons.ChevronRight, extra.muted, 16.dp)
            Spacer(Modifier.width(6.dp))
        }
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
