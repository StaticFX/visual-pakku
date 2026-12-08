package dev.visualpakku.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.ui.NavRail
import dev.visualpakku.desktop.ui.TopBar

/** `-PscreenshotChrome=1`: screens that tests render on their own get the app's rail and top bar, like in the app. */
private val chrome = System.getProperty("screenshotChrome") == "1"

/**
 * runComposeUiTest rendered at the `screenshotScale` system property (default 1x). With the app's chrome the
 * window is 1160 wide: the content stays below the debug screen's two-column width, so the tests' steps still apply.
 */
@Suppress("DEPRECATION")
@OptIn(ExperimentalTestApi::class)
fun runScaledComposeUiTest(block: suspend ComposeUiTest.() -> Unit) {
    val scale = System.getProperty("screenshotScale")?.toFloat() ?: 1f
    val (w, h) = if (chrome) 1160f to 860f else 1024f to 768f
    runSkikoComposeUiTest(Size(w * scale, h * scale), Density(scale)) { block() }
}

/** Wraps a screen in the app's rail and top bar when `-PscreenshotChrome=1` is set; otherwise just the screen. */
@Composable
fun InAppChrome(details: PackDetails, content: @Composable () -> Unit) {
    if (!chrome) return content()
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        NavRail(PackListState.Success(listOf(PackListItem.Loaded(details.summary, lastOpened = 0L))), details.summary.id, {}, {}, {}, account = "devin")
        Column(Modifier.weight(1f).fillMaxSize()) {
            TopBar(details.summary.name, 0, {}, {}, {}, {}, null, showSettings = false)
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}
