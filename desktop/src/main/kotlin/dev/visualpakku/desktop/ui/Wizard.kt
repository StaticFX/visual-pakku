package dev.visualpakku.desktop.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme

/*
 * The shared chrome of the full-screen wizards (import, update manager, onboarding):
 * a header with back link, title, stepper and cancel; the step body with a fade-through
 * between steps; and a footer with Back on the left and the step's actions on the right.
 */

/** A full-screen wizard: [WizardHeader] on top, [content] below it, filling the rest. */
@Composable
fun WizardScreen(
    title: String,
    steps: List<String>,
    step: Int,
    backLabel: String,
    onBack: () -> Unit,
    onCancel: (() -> Unit)?,
    onStep: (Int) -> Unit = {},
    showSteps: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        WizardHeader(title, steps, step, backLabel, onBack, onCancel, onStep, showSteps, actions)
        Spacer(Modifier.height(20.dp))
        content()
    }
}

@Composable
fun WizardHeader(
    title: String,
    steps: List<String>,
    step: Int,
    backLabel: String,
    onBack: () -> Unit,
    onCancel: (() -> Unit)?,
    onStep: (Int) -> Unit = {},
    showSteps: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    // the same line as ScreenHeader: one height, everything with text on one baseline
    // (the pixel title sits lower in its box than the Inter text around it)
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        // fixed slot, so title and stepper don't move when the back label changes
        Box(Modifier.widthIn(min = 110.dp).alignByBaseline()) { BackLink(backLabel, onBack) }
        Box(Modifier.padding(end = 14.dp).width(2.dp).height(20.dp).background(AppTheme.extra.bevelDark))
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.alignByBaseline())
        Spacer(Modifier.weight(1f))
        if (showSteps) Box(Modifier.alignByBaseline()) { Stepper(steps, step, onStep) }
        Row(Modifier.padding(start = 12.dp).alignByBaseline(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        if (onCancel != null) TextButton(onClick = onCancel, modifier = Modifier.alignByBaseline()) { Text(tr("Cancel", "Abbrechen")) }
    }
}

/** The body of the current step; moving between steps fades through in the step's direction. */
@Composable
fun ColumnScope.WizardBody(step: Int, modifier: Modifier = Modifier.weight(1f).fillMaxWidth(), content: @Composable (Int) -> Unit) {
    AnimatedContent(step, modifier, transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { content(it) }
}

/** Back on the left (if there is one), [start] next to it, the step's [actions] on the right. */
@Composable
fun WizardFooter(
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    start: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit,
) {
    Row(modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onBack != null) BackLink(tr("Back", "Zurück"), onBack)
        start()
        Spacer(Modifier.weight(1f))
        actions()
    }
}

@Composable
internal fun Stepper(steps: List<String>, current: Int, onStep: (Int) -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, label ->
            val active = i <= current
            val color = if (active) MaterialTheme.colorScheme.primary else AppTheme.extra.subtle
            // Finished steps can be clicked to go back.
            Row(
                Modifier.clip(MaterialTheme.shapes.small).then(if (i < current) Modifier.hoverScale(1.05f).clickable { onStep(i) } else Modifier).padding(2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(22.dp).clip(RoundedCornerShape(1.dp))
                        .background(if (i == current) color.copy(alpha = 0.22f) else MaterialTheme.colorScheme.background)
                        .border(1.dp, color, RoundedCornerShape(2.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    // trimmed line height: the digit sits in the optical center of the box
                    Text("${i + 1}", color = color, style = MaterialTheme.typography.labelSmall.copy(
                        lineHeight = MaterialTheme.typography.labelSmall.fontSize,
                        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both),
                    ))
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            }
            if (i < steps.lastIndex) Box(Modifier.width(18.dp).height(1.dp).background(AppTheme.extra.subtle.copy(alpha = 0.4f)))
        }
    }
}
