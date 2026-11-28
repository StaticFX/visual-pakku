package dev.visualpakku.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.issues.IssueDelta
import dev.visualpakku.core.issues.IssueFix
import dev.visualpakku.core.issues.IssueSeverity
import dev.visualpakku.core.issues.PackIssue
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Compact banner in the pack view: staged changes would break something. */
@Composable
fun IssueDeltaBanner(delta: IssueDelta?, onShow: () -> Unit, modifier: Modifier = Modifier) {
    val introduced = delta?.introduced?.filter { it.severity != IssueSeverity.INFO }.orEmpty()
    AnimatedVisibility(introduced.isNotEmpty(), modifier, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val errors = introduced.any { it.severity == IssueSeverity.ERROR }
        val color = if (errors) MaterialTheme.colorScheme.error else AppTheme.extra.warning
        Row(
            Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(MaterialTheme.shapes.medium)
                .background(color.copy(alpha = 0.12f)).border(1.dp, color.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(Icons.TriangleAlert, color, 18.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    trn(introduced.size, "Your changes would cause 1 problem", "Your changes would cause ${introduced.size} problems",
                        "Deine Änderungen würden 1 Problem verursachen", "Deine Änderungen würden ${introduced.size} Probleme verursachen"),
                    fontWeight = FontWeight.SemiBold, color = color,
                )
                Text(introduced.first().title + if (introduced.size > 1) tr(" and more", " und mehr") else "",
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            }
            BlockButton(variant = BlockVariant.Secondary, onClick = onShow) { IconLabel(Icons.ChevronRight, tr("Show", "Anzeigen")) }
        }
    }
}

/** Detailed before/after list in Changes and Review: what breaks (with fixes) and what gets fixed. */
@Composable
fun IssueDeltaList(delta: IssueDelta?, onFix: (IssueFix) -> Unit, modifier: Modifier = Modifier) {
    if (delta == null || delta.isEmpty) return
    val extra = AppTheme.extra
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (delta.introduced.isNotEmpty()) {
            Text(tr("NEW PROBLEMS", "NEUE PROBLEME"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
            delta.introduced.sortedBy { it.severity }.forEach { IssueRow(it, onFix) }
        }
        if (delta.resolved.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(tr("FIXED BY THESE CHANGES", "DADURCH BEHOBEN"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
            delta.resolved.forEach { issue ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
                    Text(issue.title, style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                }
            }
        }
    }
}

@Composable
private fun IssueRow(issue: PackIssue, onFix: (IssueFix) -> Unit) {
    val color = severityColor(issue.severity)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card)
            .border(1.dp, color.copy(alpha = 0.45f), MaterialTheme.shapes.medium).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(if (issue.severity == IssueSeverity.ERROR) Icons.CircleX else Icons.TriangleAlert, color, 18.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(issue.title, fontWeight = FontWeight.SemiBold)
            Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
        issue.fixes.filter { it is IssueFix.SetSide || it is IssueFix.AddDependency }.take(2).forEachIndexed { i, fix ->
            BlockButton(variant = if (i == 0) BlockVariant.Primary else BlockVariant.Secondary, onClick = { onFix(fix) }) { Text(fix.label) }
        }
    }
}
