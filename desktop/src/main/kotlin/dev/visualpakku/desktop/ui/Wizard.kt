package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.style.LineHeightStyle

/*
 * The shared chrome of the full-screen wizards (import, planned changes, save version, update
 * manager, update instance, onboarding): a header with back link, title, stepper and cancel; right
 * under it one action bar, the same place in every wizard, with the step's way back and context on
 * the left and its actions on the right; then the step body with a fade-through between steps.
 * Steps put their buttons into the bar with [WizardActions], wherever they sit in the tree.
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
    val slot = rememberWizardActionSlot()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        WizardHeader(title, steps, step, backLabel, onBack, onCancel, onStep, showSteps, actions)
        Spacer(Modifier.height(12.dp))
        WizardActionBar(slot)
        Spacer(Modifier.height(16.dp))
        CompositionLocalProvider(LocalWizardActions provides slot) { content() }
    }
}

/** One step's entry in the action bar: its way back, what goes on the left, and its actions. */
class WizardActionEntry internal constructor(
    internal val key: Any,
    internal val onBack: (() -> Unit)?,
    internal val start: @Composable RowScope.() -> Unit,
    internal val actions: @Composable RowScope.() -> Unit,
)

/** Where a wizard's steps put their actions; the bar shows the entry of the step registered last (the one coming in). */
class WizardActionSlot {
    internal val entries = mutableStateListOf<WizardActionEntry>()
}

val LocalWizardActions = staticCompositionLocalOf<WizardActionSlot?> { null }

@Composable
fun rememberWizardActionSlot(): WizardActionSlot = remember { WizardActionSlot() }

/**
 * The action bar: one fixed height (so the step below never jumps), Back and [WizardActionEntry.start]
 * on the left, the actions on the right. Empty while a step has nothing to offer.
 */
@Composable
fun WizardActionBar(slot: WizardActionSlot, modifier: Modifier = Modifier) {
    val entry = slot.entries.lastOrNull()
    AnimatedContent(entry?.key, modifier.fillMaxWidth().height(40.dp), transitionSpec = { with(Motion) { fadeThrough(1) } }) { key ->
        val e = slot.entries.lastOrNull { it.key == key } ?: return@AnimatedContent
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            e.onBack?.let { BackLink(S.back, it) }
            e.start(this)
            Spacer(Modifier.weight(1f))
            e.actions(this)
        }
    }
}

/**
 * The current step's actions, shown in the wizard's action bar. Outside a wizard (no bar) they're a
 * plain row where they're called.
 */
@Composable
fun WizardActions(
    onBack: (() -> Unit)? = null,
    start: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val slot = LocalWizardActions.current
    if (slot == null) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            onBack?.let { BackLink(S.back, it) }
            start()
            Spacer(Modifier.weight(1f))
            actions()
        }
        return
    }
    val key = remember { Any() }
    val entry = WizardActionEntry(key, onBack, start, actions)
    SideEffect {
        val i = slot.entries.indexOfFirst { it.key === key }
        if (i >= 0) slot.entries[i] = entry else slot.entries.add(entry)
    }
    DisposableEffect(key) { onDispose { slot.entries.removeAll { it.key === key } } }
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
    // the same line as ScreenHeader: one height, everything centred on it. Baselines would line up the
    // text bottoms, but the big pixel title then looks higher than the small link next to it.
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        // fixed slot, so title and stepper don't move when the back label changes
        Box(Modifier.widthIn(min = 110.dp)) { BackLink(backLabel, onBack) }
        Box(Modifier.padding(end = 14.dp).width(2.dp).height(20.dp).background(AppTheme.extra.bevelDark))
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
        Spacer(Modifier.weight(1f))
        if (showSteps) Stepper(steps, step, onStep)
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        // a separate Cancel only when the back link doesn't already leave (it steps back inside the wizard)
        if (onCancel != null && onCancel !== onBack) TextLink(S.cancel, onCancel, modifier = Modifier.padding(start = 12.dp), color = AppTheme.extra.muted)
    }
}

/** The body of the current step; moving between steps fades through in the step's direction. */
@Composable
fun ColumnScope.WizardBody(step: Int, modifier: Modifier = Modifier.weight(1f).fillMaxWidth(), content: @Composable (Int) -> Unit) {
    AnimatedContent(step, modifier, transitionSpec = { with(Motion) { fadeThrough(if (targetState > initialState) 1 else -1) } }) { content(it) }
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
                        lineHeightStyle = LineHeightStyle(
                            LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    ))
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            }
            if (i < steps.lastIndex) Box(Modifier.width(18.dp).height(1.dp).background(AppTheme.extra.subtle.copy(alpha = 0.4f)))
        }
    }
}
