package dev.visualpakku.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.LockBlur
import dev.visualpakku.desktop.ui.LockState
import kotlin.test.Test
import kotlin.test.assertEquals

/** Locked content can't be clicked: the layer on top takes the click. */
@OptIn(ExperimentalComposeUiApi::class)
class LockBlurTest {
    private fun clicksThrough(locked: Boolean): Int {
        var clicks = 0
        val scene = ImageComposeScene(200, 200, Density(1f)) {
            VisualPakkuTheme { LockBlur(LockState(shown = locked, opening = 0f, base = null)) { Box(Modifier.size(200.dp).clickable { clicks++ }) } }
        }
        scene.render()
        scene.sendPointerEvent(PointerEventType.Press, Offset(100f, 100f))
        scene.sendPointerEvent(PointerEventType.Release, Offset(100f, 100f))
        scene.render()
        scene.close()
        return clicks
    }

    @Test fun `unlocked content gets the click`() = assertEquals(1, clicksThrough(locked = false))
    @Test fun `locked content doesn't`() = assertEquals(0, clicksThrough(locked = true))
}
