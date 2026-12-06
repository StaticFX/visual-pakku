package dev.visualpakku.desktop.e2e

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import dev.visualpakku.core.git.CommitChanges
import dev.visualpakku.core.git.GraphRow
import dev.visualpakku.core.git.HistoryEntry
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.GitHistory
import kotlin.test.Test
import kotlin.test.assertEquals

/** Right click on a version in the history: reset to here. */
@OptIn(ExperimentalTestApi::class)
class HistoryResetClickTest {
    private fun entry(id: String, subject: String, head: Boolean = false, parent: String? = null) = HistoryEntry(
        id = id, shortId = id.take(7), subject = subject, body = "", author = "Tester", authorEmail = "t@example.com",
        timeEpochSeconds = 1_796_400_000, parents = listOfNotNull(parent), branches = if (head) listOf("main") else emptyList(),
        remoteBranches = emptyList(), isHead = head, pushed = true, graph = GraphRow(0, listOf(id), listOfNotNull(parent)),
        changes = CommitChanges(), onCurrentBranch = true,
    )

    @Test fun `right click a version, reset to here`() = runComposeUiTest {
        val history = listOf(entry("c".repeat(40), "Broke everything", head = true, parent = "b".repeat(40)),
            entry("b".repeat(40), "Remove Create: Alerted", parent = "a".repeat(40)), entry("a".repeat(40), "Add Quark"))
        val picked = mutableListOf<String>()
        setContent { VisualPakkuTheme { GitHistory(history, onResetTo = { picked += it.subject }) } }
        waitForIdle()
        onNodeWithText("Remove Create: Alerted").performMouseInput { rightClick() }
        waitForIdle()
        val img = onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }.captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(img, "png", java.io.File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve("history-reset-menu.png"))
        onNodeWithText("Reset to here …").performClick()
        waitForIdle()
        assertEquals(listOf("Remove Create: Alerted"), picked)

        // the current version can't be reset to; expanding a version shows the same action
        onNodeWithText("Broke everything").performMouseInput { rightClick() }
        waitForIdle()
        check(onAllNodesWithText("This is the current version").fetchSemanticsNodes().isNotEmpty())
    }
}
