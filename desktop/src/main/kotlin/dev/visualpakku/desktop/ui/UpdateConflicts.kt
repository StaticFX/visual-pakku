package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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
    Regex("""^\[([^,\]]+)]$""").find(r)?.let { return S.exactly(it.groupValues[1]) }
    Regex("""^([\[(])([^,]*),([^\])]*)([\])])$""").find(r)?.let { m ->
        val (lo, low, high, hi) = m.destructured
        val from = low.takeIf { it.isNotEmpty() }?.let { if (lo == "[") S.groupValuesNewer(it) else S.newer(it) }
        val to = high.takeIf { it.isNotEmpty() }?.let { if (hi == "]") S.upValueLower(it) else S.below(it) }
        return listOfNotNull(from, to).joinToString(S.text2).ifEmpty { S.any }
    }
    Regex("""^>=(\S+)$""").find(r)?.let { return S.groupValuesNewer(it.groupValues[1]) }
    Regex("""^~(\d+)\.(\d+)\S*$""").find(r)?.let { return S.groupValuesGroupValues2(it.groupValues[1], it.groupValues[2]) }
    Regex("""^\^(\d+)\S*$""").find(r)?.let { return S.groupValues(it.groupValues[1]) }
    Regex("""^<(\S+)$""").find(r)?.let { return S.below(it.groupValues[1]) }
    return range
}

private fun required(i: CompatIssue) = when {
    i.providerName == null -> i.modId
    // the mod sits inside another jar: name the mod, not the jar ("Library (in Some Mod)")
    i.insideProvider -> S.modName(modName(i.modId), i.providerName)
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
            if (depIsUpdate) S.updateNeeds(dep, required(i), describeRange(i.range), i.foundVersion)
            else S.needsUpdate(dep, required(i), describeRange(i.range), i.foundVersion)
        CompatIssue.Kind.MISSING -> S.needsWhichIsntPack(dep, i.modId)
        CompatIssue.Kind.INCOMPATIBLE -> S.doesntWorkPack(dep, required(i), describeRange(i.range), i.foundVersion)
    }
}
