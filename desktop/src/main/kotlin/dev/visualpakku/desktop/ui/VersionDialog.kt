package dev.visualpakku.desktop.ui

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
import androidx.compose.ui.graphics.Color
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
        CompatIssue.Kind.MISSING -> tr("Needs ${i.modId}, which isn't in the pack", "Braucht ${i.modId}, die nicht im Pack ist")
        CompatIssue.Kind.WRONG_VERSION -> if (own) tr("Needs a different version of $other", "Braucht eine andere Version von $other")
            else tr("${i.dependentName} needs a different version of it", "${i.dependentName} braucht eine andere Version davon")
        CompatIssue.Kind.INCOMPATIBLE -> if (own) tr("Doesn't work with $other", "Funktioniert nicht mit $other")
            else tr("${i.dependentName} doesn't work with it", "${i.dependentName} funktioniert nicht damit")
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
        DialogTitle(tr("Change the version of $name", "Version von $name ändern"),
            tr("Visual Pakku checks the newest versions against the other mods in your pack.", "Visual Pakku prüft die neuesten Versionen gegen die anderen Mods in deinem Pack."))
        when {
            choice.error != null -> Text(choice.error!!, style = MaterialTheme.typography.bodyMedium, color = extra.warning)
            versions == null -> Text(tr("Loading versions …", "Versionen werden geladen …"), style = MaterialTheme.typography.bodyMedium, color = extra.subtle)
            versions.isEmpty() -> Text(tr("There are no other versions for this Minecraft version and loader.", "Für diese Minecraft-Version und diesen Loader gibt es keine anderen Versionen."),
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
                                if (v.releaseType != "release") Text(if (v.releaseType == "beta") tr("Beta", "Beta") else tr("Alpha", "Alpha"),
                                    style = MaterialTheme.typography.labelSmall, color = extra.warning)
                                if (v.isCurrent) Text(tr("In the pack now", "Jetzt im Pack"), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                            }
                            FitLine(fit, checking, choice.entry.id, v.isCurrent)
                        }
                        v.published?.take(10)?.let { Text(it, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
                    }
                }
            }
        }
        Text(tr("$name stays on the version you pick. Updates won't change it until you unpin it.",
            "$name bleibt auf der gewählten Version. Updates ändern sie nicht, bis du sie wieder freigibst."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(tr("Cancel", "Abbrechen")) }
            val v = versions?.firstOrNull { it.fileName == picked }
            BlockButton(enabled = v != null, onClick = { v?.let(onUse) }) { Text(tr("Use this version", "Diese Version nutzen")) }
        }
    }
}

@Composable
private fun FitLine(fit: VersionFit?, checking: Boolean, projectId: String, current: Boolean) {
    val extra = AppTheme.extra
    val (text, color) = when {
        fit != null && fit.fits && fit.solves.isNotEmpty() ->
            tr("Works with your pack. Fixes: ${fit.solves.joinToString { describe(it, projectId).replaceFirstChar(Char::lowercase) }}",
                "Passt zu deinem Pack. Behebt: ${fit.solves.joinToString { describe(it, projectId) }}") to Color(0xFF7BC96F)
        fit != null && fit.fits -> tr("Works with your pack", "Passt zu deinem Pack") to Color(0xFF7BC96F)
        fit != null -> (describe(fit.problems.first(), projectId) + if (fit.problems.size > 1) tr(" (and ${fit.problems.size - 1} more)", " (und ${fit.problems.size - 1} weitere)") else "") to extra.warning
        checking -> tr("Checking …", "Wird geprüft …") to extra.subtle
        current -> "" to extra.subtle
        else -> tr("Not checked", "Nicht geprüft") to extra.subtle
    }
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
