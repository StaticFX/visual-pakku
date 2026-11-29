package dev.visualpakku.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.compat.CompatIssue
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** "[6.0,6.1)" → "6.0 up to below 6.1"; falls back to the range as written. */
fun describeRange(range: String): String {
    val r = range.replace(" ", "")
    Regex("""^\[([^,\]]+)]$""").find(r)?.let { return tr("exactly ${it.groupValues[1]}", "genau ${it.groupValues[1]}") }
    Regex("""^([\[(])([^,]*),([^\])]*)([\])])$""").find(r)?.let { m ->
        val (lo, low, high, hi) = m.destructured
        val from = low.takeIf { it.isNotEmpty() }?.let { if (lo == "[") tr("$it or newer", "$it oder neuer") else tr("newer than $it", "neuer als $it") }
        val to = high.takeIf { it.isNotEmpty() }?.let { if (hi == "]") tr("up to $it", "bis $it") else tr("below $it", "unter $it") }
        return listOfNotNull(from, to).joinToString(tr(", ", ", ")).ifEmpty { tr("any version", "jede Version") }
    }
    Regex("""^>=(\S+)$""").find(r)?.let { return tr("${it.groupValues[1]} or newer", "${it.groupValues[1]} oder neuer") }
    Regex("""^~(\d+)\.(\d+)\S*$""").find(r)?.let { return tr("${it.groupValues[1]}.${it.groupValues[2]}.x", "${it.groupValues[1]}.${it.groupValues[2]}.x") }
    Regex("""^\^(\d+)\S*$""").find(r)?.let { return tr("${it.groupValues[1]}.x", "${it.groupValues[1]}.x") }
    Regex("""^<(\S+)$""").find(r)?.let { return tr("below ${it.groupValues[1]}", "unter ${it.groupValues[1]}") }
    return range
}

private fun required(i: CompatIssue) = i.providerName ?: i.modId

/** One sentence per problem, for the dialog and the row's tooltip. */
fun describeIssue(i: CompatIssue, updated: Set<String>): String {
    val dep = i.dependentName + (i.dependentVersion?.let { " $it" } ?: "")
    val depIsUpdate = i.dependentProject in updated
    return when (i.kind) {
        CompatIssue.Kind.WRONG_VERSION ->
            if (depIsUpdate) tr("$dep (the update) needs ${required(i)} ${describeRange(i.range)}; the pack has ${i.foundVersion}.",
                "$dep (das Update) braucht ${required(i)} ${describeRange(i.range)}; im Pack ist ${i.foundVersion}.")
            else tr("$dep needs ${required(i)} ${describeRange(i.range)}; the update brings ${i.foundVersion}.",
                "$dep braucht ${required(i)} ${describeRange(i.range)}; das Update bringt ${i.foundVersion}.")
        CompatIssue.Kind.MISSING -> tr("$dep needs ${i.modId}, which isn't in the pack.", "$dep braucht ${i.modId}, das nicht im Pack ist.")
        CompatIssue.Kind.INCOMPATIBLE -> tr("$dep doesn't work with ${required(i)} ${describeRange(i.range)}; the pack has ${i.foundVersion}.",
            "$dep funktioniert nicht mit ${required(i)} ${describeRange(i.range)}; im Pack ist ${i.foundVersion}.")
    }
}

/**
 * Updates that don't fit the mods around them: each problem in a sentence, the update that would
 * fix it as well, and the choice to update only what fits.
 */
@Composable
fun UpdateConflictsModal(
    requested: Set<String>, issues: List<CompatIssue>, safe: Set<String>, names: Map<String, String>,
    onUpdate: (Set<String>) -> Unit, onUpdateAnyway: () -> Unit, onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    val blamed = issues.flatMap { it.causedBy }.toSet()
    Modal(onClose, width = 640.dp) {
        Text(
            if (requested.size == 1) tr("${names[requested.first()] ?: "This update"} doesn't fit other mods", "${names[requested.first()] ?: "Dieses Update"} passt nicht zu anderen Mods")
            else trn(blamed.size, "1 update doesn't fit other mods", "${blamed.size} updates don't fit other mods",
                "1 Update passt nicht zu anderen Mods", "${blamed.size} Updates passen nicht zu anderen Mods"),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(tr("Mods state in their files which versions of other mods they work with. With these versions, the game won't start.",
            "Mods geben in ihren Dateien an, mit welchen Versionen anderer Mods sie laufen. Mit diesen Versionen startet das Spiel nicht."),
            color = extra.muted)
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            issues.forEach { i ->
                Row(Modifier.fillMaxWidth().slot().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppIcon(Icons.TriangleAlert, MaterialTheme.colorScheme.error, 16.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(i.causedBy.mapNotNull { names[it] }.joinToString(" + ")) }
                        }, style = MaterialTheme.typography.bodyMedium)
                        Text(describeIssue(i, requested), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    val fix = i.fixedByAlsoUpdating?.takeIf { it !in requested }
                    if (fix != null) BlockButton(variant = BlockVariant.Secondary, onClick = { onUpdate(requested + fix) }) {
                        IconLabel(Icons.ArrowUp, tr("Also update ${names[fix] ?: "it"}", "${names[fix] ?: "Ihn"} mitaktualisieren"))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onUpdateAnyway) { Text(tr("Update anyway", "Trotzdem aktualisieren"), color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            if (safe.isNotEmpty()) BlockButton(onClick = { onUpdate(safe) }) {
                IconLabel(Icons.ArrowUp, trn(safe.size, "Update only the one that fits", "Update the ${safe.size} that fit",
                    "Nur das passende aktualisieren", "Die ${safe.size} passenden aktualisieren"))
            }
        }
    }
}
