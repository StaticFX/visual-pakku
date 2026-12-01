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

private fun required(i: CompatIssue) = when {
    i.providerName == null -> i.modId
    // the mod sits inside another jar: name the mod, not the jar ("Library (in Some Mod)")
    i.insideProvider -> tr("${modName(i.modId)} (in ${i.providerName})", "${modName(i.modId)} (in ${i.providerName})")
    else -> i.providerName
}

/** "example_mod" -> "Example Mod": jars only give the id, this reads better than the raw id. */
private fun modName(id: String) = id.split('_', '-').filter { it.isNotEmpty() }.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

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
