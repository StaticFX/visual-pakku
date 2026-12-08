package dev.visualpakku.desktop.e2e

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.desktop.state.PackState
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.LocalModSwitcher
import dev.visualpakku.desktop.ui.PackScreen
import dev.visualpakku.desktop.ui.PackScreenActions
import dev.visualpakku.desktop.ui.ProjectActions
import dev.visualpakku.desktop.ui.rememberModSwitcher
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertTrue

/** Switches mods off and on from the pack's mod list, on a real mods folder. */
@OptIn(ExperimentalTestApi::class)
class ModSwitchClickTest {
    private fun jar(dir: Path, file: String, id: String, vararg depends: String) {
        val deps = depends.joinToString(",") { "\"$it\":\"*\"" }
        ZipOutputStream(Files.newOutputStream(dir.resolve(file))).use { z ->
            z.putNextEntry(ZipEntry("fabric.mod.json"))
            z.write("""{"schemaVersion":1,"id":"$id","version":"1.0","depends":{$deps}}""".toByteArray())
            z.closeEntry()
        }
    }

    private val switchTag = SemanticsMatcher("a mod switch") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("switch:") == true }

    private fun shot(test: androidx.compose.ui.test.ComposeUiTest, name: String, root: Int = 0) = with(test) {
        val img = onAllNodes(isRoot()).fetchSemanticsNodes().let { _ -> onAllNodes(isRoot())[minOf(root, onAllNodes(isRoot()).fetchSemanticsNodes().size - 1)] }.captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(img, "png", java.io.File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(name))
    }

    @Test fun `switch mods off in the list, filter them, and switch all back on`() = runComposeUiTest {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        val game = Files.createTempDirectory("instance")
        val mods = Files.createDirectories(game.resolve("mods"))
        val files = details.projects.filter { it.kind == ProjectKind.MOD }.mapNotNull { it.fileName }
        files.forEach { jar(mods, it, it.removeSuffix(".jar")) }
        val inst = GameInstance(LauncherKind.PRISM, "Test Instance", game, game)
        var reload by mutableStateOf(0)
        val toasts = mutableListOf<String>()
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}, onPin = { _, _ -> }))
        setContent {
            VisualPakkuTheme {
                val switcher = rememberModSwitcher(inst, reload) { toasts += it }
                CompositionLocalProvider(LocalModSwitcher provides switcher) {
                    PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions)
                }
            }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodes(switchTag).fetchSemanticsNodes().size >= 2 }
        // the first two rows: the second needs the first
        val (first, second) = onAllNodes(switchTag).fetchSemanticsNodes().take(2).map { it.config[SemanticsProperties.TestTag].removePrefix("switch:") }
        jar(mods, second, second.removeSuffix(".jar"), first.removeSuffix(".jar"))
        reload++
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()

        onNodeWithTag("switch:$first").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("1 mod needs it and won't start without it:").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(mods.resolve(first).exists(), "asked first, nothing renamed yet")
        shot(this, "mods-switch-dialog.png")
        onNodeWithText("Disable 2").performClick()
        waitUntil(timeoutMillis = 5000) { mods.resolve("$first.disabled").exists() && mods.resolve("$second.disabled").exists() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Enable all again (2)").fetchSemanticsNodes().isNotEmpty() }
        check(onAllNodesWithText("2 mods disabled in Test Instance").fetchSemanticsNodes().isNotEmpty())
        shot(this, "mods-switched-off.png")

        // the quick filter next to "Filter": Off, On, All
        onNodeWithText("Disabled 2").performClick()
        waitForIdle()
        check(onAllNodes(switchTag).fetchSemanticsNodes().size == 2) { "Off: only the 2 switched-off mods" }
        shot(this, "mods-quick-off.png")
        onNodeWithText("Enabled ${files.size - 2}").performClick()
        waitForIdle()
        onAllNodes(switchTag).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }.let {
            check(it.isNotEmpty() && "switch:$first" !in it && "switch:$second" !in it) { "On: only mods that are on" }
        }
        onNodeWithText("All").performClick()
        waitForIdle()

        // the filter: once only what's off, twice everything but
        onNodeWithText("Filter").performClick()
        waitForIdle()
        onNodeWithText("Disabled in the instance").performClick()
        waitForIdle()
        check(onAllNodes(switchTag).fetchSemanticsNodes().size == 2) { "only the 2 switched-off mods" }
        check(onAllNodesWithText("Click twice: all but these").fetchSemanticsNodes().isNotEmpty()) { "the filter menu closed after one click" }
        // the menu entry (the chip under the bar says the same)
        onAllNodesWithText("Disabled in the instance").let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        waitForIdle()
        shot(this, "mods-filter-menu.png", root = 1)
        check(onAllNodesWithText("Not: Disabled in the instance").fetchSemanticsNodes().isNotEmpty())
        val shown = onAllNodes(switchTag).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
        check("switch:$first" !in shown && "switch:$second" !in shown) { "inverted filter still shows the switched-off mods" }
        check(shown.isNotEmpty())

        onNodeWithText("2 mods disabled in Test Instance").performClick() // a click beside the menu closes it
        waitForIdle()
        check(onAllNodesWithText("Click twice: all but these").fetchSemanticsNodes().isEmpty())
        onNodeWithText("Enable all again (2)").performClick()
        waitUntil(timeoutMillis = 5000) { mods.resolve(first).exists() && mods.resolve(second).exists() }
        // the "disabled" message from before is already there: wait for this one, not just any
        runCatching { waitUntil(timeoutMillis = 5000) { toasts.lastOrNull() == "Enabled 2 mods again." } }
        check(toasts.last() == "Enabled 2 mods again.") { toasts.toString() }
    }
}
