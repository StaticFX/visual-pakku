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
) {
    val extra = AppTheme.extra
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
            issues.isEmpty() -> CenteredMessage(tr("No problems found", "Keine Probleme gefunden"), tr("No duplicate mods, no missing dependencies, no conflicts.", "Keine doppelten Mods, keine fehlenden Abhängigkeiten, keine Konflikte."), icon = Icons.Check)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(issues, key = { it.kind.name + it.title + it.entryIds.joinToString() }) { issue ->
                    IssueCard(issue, details, meta, onFix, onInspect, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun IssueCard(
    issue: PackIssue, details: PackDetails, meta: Map<String, ProjectMeta>,
    onFix: (IssueFix) -> Unit, onInspect: (String) -> Unit, modifier: Modifier,
) {
    val extra = AppTheme.extra
    val color = severityColor(issue.severity)
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        // stacked actions share the widest button's width, so their edges line up
        Column(Modifier.padding(14.dp).width(IntrinsicSize.Max), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            issue.fixes.filter { it !is IssueFix.Inspect }.forEachIndexed { i, fix ->
                val icon = when (fix) {
                    is IssueFix.Remove -> Icons.Trash2
                    is IssueFix.AddDependency -> Icons.Plus
                    is IssueFix.AddLocalFile -> Icons.FilePlus
                    is IssueFix.ViewProject -> Icons.Eye
                    is IssueFix.Inspect -> Icons.ChevronRight
                    is IssueFix.SetSide -> Icons.Monitor
                }
                if (i == 0) BlockButton(onClick = { onFix(fix) }, modifier = Modifier.fillMaxWidth()) { IconLabel(icon, fix.label) }
                else BlockButton(variant = BlockVariant.Secondary, onClick = { onFix(fix) }, modifier = Modifier.fillMaxWidth()) { IconLabel(icon, fix.label) }
            }
        }
    }
}
