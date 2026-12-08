package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** What a problem card is about; decides its icon and colour. */
enum class ProblemTone { ERROR, WARNING, NOTE, UPGRADE, PENDING, DONE }

@Composable
fun problemInk(t: ProblemTone): Color = when (t) {
    ProblemTone.ERROR -> MaterialTheme.colorScheme.error
    ProblemTone.WARNING -> AppTheme.extra.warning
    ProblemTone.NOTE -> AppTheme.extra.muted
    ProblemTone.UPGRADE, ProblemTone.DONE -> MaterialTheme.colorScheme.primary
    ProblemTone.PENDING -> AppTheme.extra.pending
}

private fun problemIcon(t: ProblemTone): ImageVector = when (t) {
    ProblemTone.NOTE -> Icons.CircleHelp
    ProblemTone.UPGRADE -> Icons.ArrowUp
    ProblemTone.DONE -> Icons.CircleCheck
    else -> Icons.TriangleAlert
}

/**
 * The one card every problem uses (a conflict, a crash, what planned changes would break, a better
 * source): icon, title with an optional time, one line of detail, then what's involved and what to do,
 * indented under the title. Hiding it (Ignore, Dismiss) is always the same × button at the top right.
 */
@Composable
fun ProblemCard(
    title: String,
    detail: String?,
    tone: ProblemTone,
    modifier: Modifier = Modifier,
    /** A quiet word after the title, e.g. "yesterday". */
    meta: String? = null,
    /** Right of the title, before ×: e.g. "Planned". */
    trailing: (@Composable () -> Unit)? = null,
    /** Scales the icon (a check that pops in). */
    iconScale: Float = 1f,
    /** Fades the title block (a planned problem steps back). */
    alpha: Float = 1f,
    onDismiss: (() -> Unit)? = null,
    dismissTooltip: String = S.dismiss,
    /** What's involved: mod chips, choices, suspects. */
    body: (@Composable ColumnScope.() -> Unit)? = null,
    /** What to do: one button, then quiet links. */
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val extra = AppTheme.extra
    // plain stone card; the colour is in the header strip only (a note's header stays plain)
    // a card that changes tone (a problem gets planned: red to green) blends over instead of switching
    val ink by androidx.compose.animation.animateColorAsState(problemInk(tone), androidx.compose.animation.core.tween(Motion.LONG))
    val head by androidx.compose.animation.animateColorAsState(
        if (tone == ProblemTone.NOTE) extra.card else androidx.compose.ui.graphics.lerp(extra.card, problemInk(tone), if (tone == ProblemTone.DONE) 0.2f else 0.14f),
        androidx.compose.animation.core.tween(Motion.LONG))
    val shape = MaterialTheme.shapes.large
    Column(modifier.fillMaxWidth().clip(shape).background(extra.card)) {
        // header: icon, title, a quiet word, the ×
        Row(Modifier.fillMaxWidth().background(head).padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).heightIn(min = 32.dp).graphicsLayer { this.alpha = alpha }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(20.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }, contentAlignment = Alignment.Center) {
                    AppIcon(problemIcon(tone), ink, 20.dp)
                }
                Text(title, Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold)
                meta?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1) }
            }
            trailing?.let { it() }
            onDismiss?.let { dismiss ->
                WithTooltip(dismissTooltip) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = dismiss, horizontalPadding = 8.dp) { AppIcon(Icons.X, size = 16.dp) }
                }
            }
        }
        // below: the detail, what's involved and what to do, lined up under the title
        if (detail != null || body != null || actions != null) Column(Modifier.fillMaxWidth().padding(start = 48.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            detail?.let { Text(it, Modifier.graphicsLayer { this.alpha = alpha }, style = MaterialTheme.typography.bodyMedium, color = extra.muted) }
            body?.let { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { it() } }
            actions?.let { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { it() } }
        }
    }
}
