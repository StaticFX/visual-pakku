package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.compat.CompatIssue
import dev.visualpakku.core.compat.VersionFit
import dev.visualpakku.core.model.ModVersion
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.state.VersionChoice
import dev.visualpakku.desktop.theme.AppTheme

/** One problem around the mod being changed, in words, from its point of view. */
private fun describe(i: CompatIssue, projectId: String): String {
    val other = i.providerName ?: i.modId
    val own = i.dependentProject == projectId
    return when (i.kind) {
        CompatIssue.Kind.MISSING -> S.needsWhich(i.modId)
        CompatIssue.Kind.WRONG_VERSION -> if (own) S.needsDifferentVersion(other)
            else S.needsDifferent(i.dependentName)
        CompatIssue.Kind.INCOMPATIBLE -> if (own) S.doesntWorkOther(other)
            else S.doesntWork(i.dependentName)
    }
}

/** Picks another version of a mod; the newest ones are checked against the rest of the pack. */
@Composable
fun ChooseVersionDialog(choice: VersionChoice, onUse: (ModVersion) -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    val name = choice.entry.name
    val versions = choice.versions
    var picked by remember(choice) { mutableStateOf<String?>(null) }
    // once known, the newest version that works is suggested (until the user picks one)
    var touched by remember(choice) { mutableStateOf(false) }
    val suggestion = versions?.firstOrNull { !it.isCurrent && choice.fits[it.fileName]?.fits == true }?.fileName
    LaunchedEffect(suggestion) { if (!touched && suggestion != null) picked = suggestion }
    Modal(onDismiss, width = 640.dp) {
        DialogTitle(S.changeVersionName(name),
            S.visualPakkuChecks)
        when {
            choice.error != null -> Text(choice.error!!, style = MaterialTheme.typography.bodyMedium, color = extra.warning)
            versions == null -> Text(S.loadingVersions, style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            versions.isEmpty() -> Text(S.there,
                style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            else -> Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(MaterialTheme.shapes.medium).background(extra.slot).verticalScroll(rememberScrollState())) {
                versions.forEachIndexed { i, v ->
                    val fit = choice.fits[v.fileName]
                    val checking = fit == null && i < choice.checkLimit && v.fileName !in choice.unchecked
                    Row(Modifier.fillMaxWidth().clickable(enabled = !v.isCurrent) { picked = v.fileName; touched = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp).testTag("version:${v.fileName}"), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(picked == v.fileName, null, enabled = !v.isCurrent)
                        Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(v.fileName, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (v.releaseType != "release") Tag(if (v.releaseType == "beta") S.beta else S.alpha, Tone.WARNING)
                                if (v.isCurrent) Tag(S.packNow)
                            }
                            FitLine(fit, checking, choice.entry.id, v.isCurrent)
                        }
                        v.published?.take(10)?.let { Text(it, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
                    }
                }
            }
        }
        Text(S.staysVersion(name),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        DialogActions {
            BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(S.cancel) }
            val v = versions?.firstOrNull { it.fileName == picked }
            BlockButton(enabled = v != null, onClick = { v?.let(onUse) }) { Text(S.useVersion) }
        }
    }
}

@Composable
private fun FitLine(fit: VersionFit?, checking: Boolean, projectId: String, current: Boolean) {
    val extra = AppTheme.extra
    val (text, color) = when {
        fit != null && fit.fits && fit.solves.isNotEmpty() ->
            S.worksPack(fit.solves.joinToString { describe(it, projectId).replaceFirstChar(Char::lowercase) }, fit.solves.joinToString { describe(it, projectId) }) to MaterialTheme.colorScheme.primary
        fit != null && fit.fits -> S.works to MaterialTheme.colorScheme.primary
        fit != null -> (describe(fit.problems.first(), projectId) + if (fit.problems.size > 1) S.fitCount(fit.problems.size - 1) else "") to extra.warning
        checking -> S.checkingDotsWird to extra.subtle
        current -> "" to extra.subtle
        else -> S.notChecked to extra.subtle
    }
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
