package dev.visualpakku.desktop.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.LocalExtraColors
import kotlinx.coroutines.launch
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent

/**
 * Whether the last way the user moved around was the keyboard (Tab or the arrow keys) rather than
 * the mouse. On desktop a click also gives a control focus, so the ring is only shown after keyboard
 * navigation, like a browser's focus-visible. Listens to every window of the app, popups included.
 */
object FocusVisible {
    var keyboard by mutableStateOf(false)
        private set
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        Toolkit.getDefaultToolkit().addAWTEventListener({ e ->
            when {
                e.id == KeyEvent.KEY_PRESSED && (e as KeyEvent).keyCode in NAV_KEYS -> keyboard = true
                e.id == MouseEvent.MOUSE_PRESSED -> keyboard = false
            }
        }, AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK)
    }

    private val NAV_KEYS = setOf(KeyEvent.VK_TAB, KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT)
}

/**
 * The app's click indication: no ripple or highlight (blocks show hover and press themselves), only
 * a 2dp ring inside the control's edge while it has keyboard focus. Pass it as `indication` wherever
 * a control would otherwise use `indication = null`.
 */
object FocusRing : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = FocusRingNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 0x46524E47
}

private class FocusRingNode(private val source: InteractionSource) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var focused = false

    override fun onAttach() {
        FocusVisible.install()
        coroutineScope.launch {
            val active = mutableListOf<FocusInteraction.Focus>()
            source.interactions.collect {
                when (it) {
                    is FocusInteraction.Focus -> active += it
                    is FocusInteraction.Unfocus -> active -= it.focus
                }
                val now = active.isNotEmpty()
                if (now != focused) { focused = now; invalidateDraw() }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // reading FocusVisible.keyboard here redraws the ring when the user switches to or from the keyboard
        if (focused && FocusVisible.keyboard) {
            val w = 2.dp.toPx()
            drawRect(currentValueOf(LocalExtraColors).slotEdgeFocused, Offset(w / 2, w / 2),
                Size(size.width - w, size.height - w), style = Stroke(w))
        }
    }
}
