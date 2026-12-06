package dev.visualpakku.desktop.e2e

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectEntry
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
import kotlin.test.assertEquals

/** Right click on a mod in the list: "Change version…" is there and opens the picker for that mod. */
@OptIn(ExperimentalTestApi::class)
class ChangeVersionMenuTest {
    @Test fun `change version from the mod list's right click menu`() = runComposeUiTest {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        var chosen: ProjectEntry? = null
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {},
            project = ProjectActions({ _, _ -> }, {}, {}, onPin = { _, _ -> }, onChooseVersion = { chosen = it }))
        setContent { VisualPakkuTheme { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions) } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Sodium").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Sodium").performMouseInput { rightClick() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Change version…").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Change version…").performClick()
        waitForIdle()
        assertEquals("Sodium", chosen?.name)
    }
}
