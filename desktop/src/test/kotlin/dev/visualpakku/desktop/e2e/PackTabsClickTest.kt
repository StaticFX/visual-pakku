package dev.visualpakku.desktop.e2e

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.material3.Text
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.desktop.state.PackState
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.PackScreen
import dev.visualpakku.desktop.ui.PackScreenActions
import dev.visualpakku.desktop.ui.ProjectActions
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test

/** Switches between the pack's tabs by clicking them, and back. */
@OptIn(ExperimentalTestApi::class)
class PackTabsClickTest {
    @Test fun `every tab can be left again`() = runComposeUiTest {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}, onPin = { _, _ -> }),
            keysTab = { Text("KEYS-TAB-CONTENT") })
        setContent { VisualPakkuTheme { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions) } }
        waitForIdle()
        for (tab in listOf("Configs", "Mods", "Keybinds", "Configs", "Keybinds", "Mods")) {
            // the Mods view's label carries its count ("Mods 13")
            onAllNodesWithText(tab, substring = tab == "Mods").onFirstClickable(tab).performClick()
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
            if (tab == "Keybinds") check(onAllNodesWithText("KEYS-TAB-CONTENT").fetchSemanticsNodes().isNotEmpty()) { "Keybinds tab didn't open" }
            if (tab == "Configs") onAllNodesWithText("Search configs and options").fetchSemanticsNodes().let {
                check(it.isNotEmpty()) { "Configs tab didn't open" }
            }
            if (tab == "Mods") check(onAllNodesWithText("Search configs and options").fetchSemanticsNodes().isEmpty()) { "Still on Configs after clicking Mods" }
        }
    }
}

@OptIn(ExperimentalTestApi::class)
private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.onFirstClickable(label: String) =
    this[0].also { check(fetchSemanticsNodes().isNotEmpty()) { "No node \"$label\"" } }
