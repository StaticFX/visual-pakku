package dev.visualpakku.desktop.ui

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
    ignored: List<dev.visualpakku.core.issues.IgnoredIssue> = emptyList(),
    onIgnore: (PackIssue) -> Unit = {},
    onRestore: (String) -> Unit = {},
) {
    val extra = AppTheme.extra
    var showIgnored by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackLink(details.summary.name, onClose)
            Spacer(Modifier.width(8.dp))
            Text(tr("Problems", "Probleme"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            issues?.let { list ->
                IssueSeverity.entries.forEach { sev ->
                    val n = list.count { it.severity == sev }
                    if (n > 0) Box(Modifier.padding(start = 6.dp)) {
                        Pill(when (sev) {
                            IssueSeverity.ERROR -> trn(n, "1 error", "$n errors", "1 Fehler", "$n Fehler")
                            IssueSeverity.WARNING -> trn(n, "1 warning", "$n warnings", "1 Warnung", "$n Warnungen")
                            IssueSeverity.INFO -> trn(n, "1 note", "$n notes", "1 Hinweis", "$n Hinweise")
                        }, severityColor(sev), filled = true)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        when {
            issues == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text(tr("Checking dependencies …", "Prüfe Abhängigkeiten …"), color = extra.muted)
            }
            issues.isEmpty() && ignored.isEmpty() -> CenteredMessage(tr("No problems found", "Keine Probleme gefunden"), tr("No duplicate mods, no missing dependencies, no conflicts.", "Keine doppelten Mods, keine fehlenden Abhängigkeiten, keine Konflikte."), icon = Icons.Check)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (issues.isEmpty()) item(key = "none") {
                    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 18.dp)
                        Text(tr("No problems apart from the ignored ones.", "Keine Probleme außer den ignorierten."), color = extra.muted)
                    }
                }
                items(issues, key = { it.key }) { issue ->
                    IssueCard(issue, details, meta, onFix, onInspect, Modifier.animateItem(), onIgnore = { onIgnore(issue) })
                }
                if (ignored.isNotEmpty()) {
                    item(key = "ignored-header") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 10.dp).clip(MaterialTheme.shapes.medium).clickable { showIgnored = !showIgnored }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppIcon(if (showIgnored) Icons.ChevronDown else Icons.ChevronRight, extra.muted, 16.dp)
                            Text(tr("Ignored (${ignored.size})", "Ignoriert (${ignored.size})"), style = MaterialTheme.typography.titleSmall, color = extra.muted)
                            Text(tr("shared with everyone working on this pack", "gilt für alle, die an diesem Pack arbeiten"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        }
                    }
                    if (showIgnored) items(ignored, key = { "ignored:" + it.key }) { ig ->
                        Row(
                            Modifier.fillMaxWidth().animateItem().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppIcon(Icons.TriangleAlert, extra.subtle, 14.dp)
                            Text(ig.title, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onRestore(ig.key) }) { IconLabel(Icons.Undo2, tr("Stop ignoring", "Nicht mehr ignorieren")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IssueCard(
    issue: PackIssue, details: PackDetails, meta: Map<String, ProjectMeta>,
    onFix: (IssueFix) -> Unit, onInspect: (String) -> Unit, modifier: Modifier,
    onIgnore: () -> Unit = {},
) {
    val extra = AppTheme.extra
    val color = severityColor(issue.severity)
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(if (issue.severity == IssueSeverity.INFO) Icons.CircleHelp else Icons.TriangleAlert, color, 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(issue.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            if (issue.entryIds.size in 1..6) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    issue.entryIds.mapNotNull(details::projectById).forEach { p ->
                        Row(
                            Modifier.hoverScale(1.03f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.background)
                                .padding(end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Spacer(Modifier.width(6.dp))
                            ProjectIcon(meta[p.id]?.iconUrl, p.name, 18.dp, 4.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(p.name + (if (p.isLocal) tr(" (local)", " (lokal)") else ""), style = MaterialTheme.typography.bodySmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
                            IconAction(Icons.ChevronRight, tr("Details", "Details")) { onInspect(p.id) }
                        }
                    }
                }
            }
        }
        // actions side by side with short labels: the title already names the mod
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
            issue.fixes.filter { it !is IssueFix.Inspect }.forEachIndexed { i, fix ->
                val (icon, label) = when (fix) {
                    is IssueFix.Remove -> Icons.Trash2 to tr("Remove", "Entfernen")
                    is IssueFix.AddDependency -> Icons.Plus to tr("Add", "Hinzufügen")
                    is IssueFix.AddLocalFile -> Icons.FilePlus to tr("Add file", "Datei hinzufügen")
                    is IssueFix.ViewProject -> Icons.Eye to tr("View", "Ansehen")
                    is IssueFix.Inspect -> Icons.ChevronRight to fix.label
                    is IssueFix.SetSide -> Icons.Monitor to fix.label
                }
                WithTooltip(fix.label) {
                    BlockButton(variant = if (i == 0) BlockVariant.Primary else BlockVariant.Secondary, onClick = { onFix(fix) }) { IconLabel(icon, label) }
                }
            }
            WithTooltip(tr("Hide this problem, e.g. when a mod declares a dependency wrongly. You can undo it below.",
                "Dieses Problem ausblenden, z. B. wenn eine Mod eine Abhängigkeit falsch angibt. Lässt sich unten rückgängig machen.")) {
                TextButton(onClick = onIgnore, modifier = Modifier.height(30.dp), contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = extra.muted)) { Text(tr("Ignore", "Ignorieren"), style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}
