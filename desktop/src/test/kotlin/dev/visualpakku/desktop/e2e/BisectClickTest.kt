package dev.visualpakku.desktop.e2e

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.visualpakku.desktop.runScaledComposeUiTest
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.debug.ModBisect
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Finds the broken mod by halving, from the mod list, with a pretend game. */
@OptIn(ExperimentalTestApi::class)
class BisectClickTest {
    private fun jar(dir: Path, file: String, id: String) {
        ZipOutputStream(Files.newOutputStream(dir.resolve(file))).use { z ->
            z.putNextEntry(ZipEntry("fabric.mod.json"))
            z.write("""{"schemaVersion":1,"id":"$id","version":"1.0","name":"Mod ${id.uppercase()}"}""".toByteArray())
            z.closeEntry()
        }
    }

    private fun shot(test: androidx.compose.ui.test.ComposeUiTest, name: String) = with(test) {
        val roots = onAllNodes(isRoot())
        val img = roots[roots.fetchSemanticsNodes().size - 1].captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(img, "png", java.io.File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(name))
    }

    @Volatile private var running = false

    @Test fun `halve, see the game start and crash, answer, and find the culprit`() = runScaledComposeUiTest {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        val game = Files.createTempDirectory("instance")
        val mods = Files.createDirectories(game.resolve("mods"))
        val files = details.projects.filter { it.kind == ProjectKind.MOD }.mapNotNull { it.fileName }.sorted()
        files.forEach { jar(mods, it, it.removeSuffix(".jar")) }
        val culprit = files[files.size / 3]
        val inst = GameInstance(LauncherKind.PRISM, "Test Instance", game, game)
        val toasts = mutableListOf<String>()
        var launched = 0
        var sw: dev.visualpakku.desktop.ui.ModSwitcher? = null
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}, onPin = { _, _ -> }))
        setContent {
            VisualPakkuTheme {
                val switcher = rememberModSwitcher(inst, 0, gameRunning = { running }, launch = { launched++; true }) { toasts += it }
                sw = switcher
                CompositionLocalProvider(LocalModSwitcher provides switcher) {
                    dev.visualpakku.desktop.InAppChrome(details) { switcher?.let { dev.visualpakku.desktop.ui.DebugScreen(it, details, {}, {}, {}, {}) } }
                }
            }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Binary search").fetchSemanticsNodes().isNotEmpty() }
        // the button is enabled once the jars' metadata is read; under load the screen can lag behind that a moment
        waitUntil(timeoutMillis = 15000) { sw?.complete == true && sw?.busy == false }
        waitForIdle()
        runCatching { waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasTestTag("bisect-start") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() } }
        onNodeWithTag("bisect-start").performClick()
        // a click that didn't land opens nothing: click again, but never onto an open dialog's backdrop (that closes it)
        runCatching { waitUntil(timeoutMillis = 3000) { sw?.bisectSetup == true } }
        if (sw?.bisectSetup != true) onNodeWithTag("bisect-start").performClick()
        runCatching { waitUntil(timeoutMillis = 15000) { onAllNodesWithText("Start").fetchSemanticsNodes().isNotEmpty() } }.onFailure {
            error("setup dialog never showed: bisectSetup=${sw?.bisectSetup} complete=${sw?.complete} busy=${sw?.busy} roots=${onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size} " +
                "texts=${onAllNodes(androidx.compose.ui.test.hasText("Start", substring = true)).fetchSemanticsNodes().map { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text) }}")
        }
        onNodeWithTag("which:CHOOSE").performClick()
        waitForIdle()
        check(onAllNodesWithText("${files.size} of ${files.size} selected").fetchSemanticsNodes().isNotEmpty()) { "starts from all mods" }
        onNodeWithTag("choose-all").performClick()
        waitForIdle()
        check(onAllNodesWithText("0 of ${files.size} selected").fetchSemanticsNodes().isNotEmpty())
        onNodeWithTag("choose-all").performClick()
        waitForIdle()
        shot(this, "bisect-setup.png")
        onNodeWithText("Start").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Binary search: step 1").fetchSemanticsNodes().isNotEmpty() }
        shot(this, "bisect-waiting.png")
        val offNow = files.count { mods.resolve("$it.disabled").exists() }
        assertTrue(offNow == files.size / 2, "half off: $offNow of ${files.size}")

        // the game: started from the game card, seen running, closed with a crash report
        onNodeWithText("Start the game").performClick()
        check(launched == 1)
        running = true
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("The game is running. Close it once you know whether the problem is still there.").fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Yes") and hasClickAction()).assertIsNotEnabled()
        Files.writeString(Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-12-05_10.00.00-client.txt"), "boom")
        running = false
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("The game was closed.").fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("The game crashed", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot(this, "bisect-round.png")

        // answer like a game that breaks while the culprit is on
        var rounds = 0
        while (onAllNodesWithText("This mod breaks your game:", substring = true).fetchSemanticsNodes().isEmpty()) {
            check(rounds++ < 10) { "too many rounds" }
            val broken = mods.resolve(culprit).exists()
            val before = ModBisect.load(game)?.previous?.size
            onNodeWithText(if (broken) "Yes" else "No").performClick()
            waitUntil(timeoutMillis = 5000) { ModBisect.load(game)?.previous?.size != before }
            waitForIdle()
        }
        val name = "Mod ${culprit.removeSuffix(".jar").uppercase()}"
        check(onAllNodesWithText("This mod breaks your game: $name").fetchSemanticsNodes().isNotEmpty()) { "found the wrong one" }
        assertTrue(mods.resolve("$culprit.disabled").exists(), "the culprit is off")
        (files - culprit).forEach { assertTrue(mods.resolve(it).exists(), "$it back on") }
        shot(this, "bisect-found.png")

        onNodeWithText("Keep it disabled").performClick()
        waitUntil(timeoutMillis = 5000) { toasts.any { it.contains("stays disabled") } }
        check(toasts.any { it.startsWith("Minecraft crashed") }) { "the crash during the search was noticed: $toasts" }
        assertNull(ModBisect.load(game))
        assertTrue(mods.resolve("$culprit.disabled").exists())
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Binary search").fetchSemanticsNodes().isNotEmpty() }
    }
}
