package dev.visualpakku.desktop.e2e

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.runComposeUiTest
import dev.visualpakku.core.config.PackKeybinds
import dev.visualpakku.core.config.Settings
import dev.visualpakku.desktop.ui.PackDefaultKeys
import dev.visualpakku.desktop.ui.PackKeysTab
import dev.visualpakku.desktop.ui.PackKeysUi
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Clicks through the pack's Keybinds tab the way a user does. */
@OptIn(ExperimentalTestApi::class)
class KeysTabClickTest {
    private val game = mapOf("key.jump" to "key.keyboard.space", "key.inventory" to "key.keyboard.e", "key.drop" to "key.keyboard.q")

    @Test fun `import from Global is previewed, then written`() = runComposeUiTest {
        var settings by mutableStateOf(Settings(myKeybinds = mapOf("key.inventory" to "key.keyboard.tab", "key.sprint" to "key.keyboard.r")))
        setContent {
            VisualPakkuTheme {
                PackKeysTab(ui(settings) { f -> settings = f(settings) })
            }
        }
        // Global sets inventory (differs) and sprint (missing): 2 to import
        onNodeWithText("Import 2").performClick()
        waitForIdle()
        // always previewed first: nothing written yet
        assertEquals(null, settings.packKeybinds["p"]?.own)
        check(onAllNodesWithText("1 overwritten · 1 added").fetchSemanticsNodes().size == 1)
        // a picture of the dialog, next to the other screenshots
        val img = onAllNodes(androidx.compose.ui.test.isRoot())[1].captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(img, "png", java.io.File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve("keys-import-dialog.png"))
        onNodeWithText("Import 2 keybinds").performClick()
        waitForIdle()
        assertEquals(mapOf("key.inventory" to "key.keyboard.tab", "key.sprint" to "key.keyboard.r"), settings.packKeybinds["p"]?.own)
    }

    @Test fun `export to Global is previewed, then written`() = runComposeUiTest {
        var settings by mutableStateOf(Settings())
        setContent { VisualPakkuTheme { PackKeysTab(ui(settings) { f -> settings = f(settings) }) } }
        onNodeWithText("Export 3").performClick()
        waitForIdle()
        assertEquals(emptyMap(), settings.myKeybinds)
        onNodeWithText("Export 3 keybinds").performClick()
        waitForIdle()
        assertEquals(game, settings.myKeybinds)
        onAllNodesWithText("Identical to Global").fetchSemanticsNodes().let { assertEquals(1, it.size) }
    }

    @Test fun `identical keybinds, buttons say so and do nothing`() = runComposeUiTest {
        var settings by mutableStateOf(Settings(myKeybinds = game))
        val messages = mutableListOf<String>()
        setContent { VisualPakkuTheme { PackKeysTab(ui(settings, messages::add) { f -> settings = f(settings) }) } }
        onNodeWithText("Import · identical").assertIsNotEnabled()
        onNodeWithText("Export · identical").assertIsNotEnabled()
    }

    @Test fun `cancel writes nothing, a confirmed import reports what it did`() = runComposeUiTest {
        var settings by mutableStateOf(Settings(myKeybinds = mapOf("key.sprint" to "key.keyboard.r")))
        val messages = mutableListOf<String>()
        setContent { VisualPakkuTheme { PackKeysTab(ui(settings, messages::add) { f -> settings = f(settings) }) } }
        onNodeWithText("Import 1").performClick()
        waitForIdle()
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertEquals(emptyList(), messages)
        assertEquals(null, settings.packKeybinds["p"])
        onNodeWithText("Import 1").performClick()
        waitForIdle()
        onNodeWithText("Import 1 keybind").performClick()
        waitForIdle()
        assertEquals(listOf("Imported 1 keybind from Global."), messages)
    }

    private fun ui(settings: Settings, notify: (String) -> Unit = {}, update: ((Settings) -> Settings) -> Unit) = PackKeysUi(
        packId = "p", packName = "Pack", settings = settings, update = update, instance = null, instanceBinds = game, preview = null,
        onApply = {}, otherPacks = emptyList(), keysOf = { emptyMap() }, onOpenMyKeybinds = {}, busy = false,
        packDefaults = PackDefaultKeys(emptyMap(), null, "config/yosbr/options.txt", "YOSBR"), onSaveToPack = {}, onFindMod = {}, notify = notify,
    )
}
