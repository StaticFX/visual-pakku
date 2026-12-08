package dev.visualpakku.desktop.e2e

import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import dev.visualpakku.desktop.runScaledComposeUiTest
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.DebugScreen
import dev.visualpakku.desktop.ui.LocalModSwitcher
import dev.visualpakku.desktop.ui.rememberModSwitcher
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Debug screen: the game starting and crashing, the likely cause, turning it off, the log. */
@OptIn(ExperimentalTestApi::class)
class DebugClickTest {
    private fun jar(dir: Path, file: String, id: String, name: String) {
        ZipOutputStream(Files.newOutputStream(dir.resolve(file))).use { z ->
            z.putNextEntry(ZipEntry("META-INF/neoforge.mods.toml"))
            z.write("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"$id\"\nversion=\"1.0\"\ndisplayName=\"$name\"\n".toByteArray())
            z.closeEntry()
        }
    }

    private fun shot(test: androidx.compose.ui.test.ComposeUiTest, name: String) = with(test) {
        val roots = onAllNodes(isRoot())
        val img = roots[roots.fetchSemanticsNodes().size - 1].captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(img, "png", java.io.File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(name))
    }

    @Volatile private var running = false

    @Test fun `sees the game start and crash, names the cause, shows the log`() = runScaledComposeUiTest {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        val game = Files.createTempDirectory("instance")
        val mods = Files.createDirectories(game.resolve("mods"))
        jar(mods, "reeses.jar", "reeses_sodium_options", "Reese's Sodium Options")
        jar(mods, "soapi.jar", "sodiumoptionsapi", "Sodium Options API")
        jar(mods, "sodium.jar", "sodium", "Sodium")
        jar(mods, "sable.jar", "sable", "Sable")
        Files.createDirectories(game.resolve("logs")).resolve("latest.log").toFile().writeText(
            listOf(
                "[05Dec2026 14:05:20.112] [main/INFO] [net.neoforged.fml.loading.moddiscovery.ModDiscoverer/SCAN]: Found 4 mods",
                "[05Dec2026 14:05:21.004] [main/WARN] [net.neoforged.fml.loading.moddiscovery.JarInJarDependencyLocator/]: Something odd with 'geckolib'",
                "[05Dec2026 14:05:22.371] [Render thread/ERROR] [net.neoforged.fml.ModLoader/LOADING]: Mod loading has failed",
                "java.lang.IllegalStateException: Duplicate client extensions registration for Block{cmverticaladditions:vertical_belt}",
                "\tat TRANSFORMER/create@6.0.6/com.simibubi.create.content.kinetics.belt.BeltBlock.initializeClient(BeltBlock.java:118) ~[create-1.21.1-6.0.6.jar%23500!/:6.0.6] {re:mixin}",
                "\tat TRANSFORMER/neoforge@21.1.265/net.neoforged.neoforge.client.ClientHooks.initClientHooks(ClientHooks.java:1022) ~[neoforge.jar] {pl:mixin:APP:sodium-neoforge.mixins.json:ClientHooksMixin from mod sodium}",
                "Caused by: java.lang.NullPointerException: Cannot invoke \"Object.hashCode()\" because \"key\" is null",
                "\t... 12 more",
                "[05Dec2026 14:05:23.001] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Stopping!",
            ).joinToString("\n", postfix = "\n"))
        val inst = GameInstance(LauncherKind.PRISM, "Test Instance", game, game)
        val toasts = mutableListOf<String>()
        setContent {
            VisualPakkuTheme {
                val switcher = rememberModSwitcher(inst, 0, gameRunning = { running }, launch = { true }) { toasts += it }
                CompositionLocalProvider(LocalModSwitcher provides switcher) {
                    dev.visualpakku.desktop.InAppChrome(details) { switcher?.let { DebugScreen(it, details, {}, {}, {}, {}) } }
                }
            }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Start the game to test your pack").fetchSemanticsNodes().isNotEmpty() }
        shot(this, "debug-start.png")
        // narrow window: the log opens on demand
        onNodeWithText("Show log").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Mod loading has failed", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Show in folder").performScrollTo()
        waitForIdle()
        shot(this, "debug-log.png")

        // the game starts …
        running = true
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("The game is running").fetchSemanticsNodes().isNotEmpty() }
        // … and NeoForge writes a crash report while its error screen is still open
        Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-12-05_13.37.22-fml.txt").toFile()
            .writeText(javaClass.getResource("/neoforge-loading.txt")!!.readText())
        waitUntil(timeoutMillis = 8000) { toasts.any { it.startsWith("Minecraft crashed. Likely cause: Reese's Sodium Options.") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Likely cause").fetchSemanticsNodes().isNotEmpty() }
        check(onAllNodesWithText("It doesn't work with Sodium Options API 1.0.10.").fetchSemanticsNodes().isNotEmpty())
        check(onAllNodesWithText("Very likely").fetchSemanticsNodes().size == 2)
        running = false
        // the status says what happened and offers the next step
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("The game crashed. Likely cause: Reese's Sodium Options").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("debug-status").performScrollTo()
        shot(this, "debug-crash.png")
        onNodeWithText("Disable Reese's Sodium Options and test").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { mods.resolve("reeses.jar.disabled").exists() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Reese's Sodium Options is disabled for testing").fetchSemanticsNodes().isNotEmpty() }
        shot(this, "debug-turned-off.png")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Enable again").fetchSemanticsNodes().isNotEmpty() }

        // the log: only errors, then the crash report
        onNodeWithText("Errors 1").performScrollTo().performClick()
        waitForIdle()
        shot(this, "debug-errors.png")
        check(onAllNodesWithText("Something odd with", substring = true).fetchSemanticsNodes().isEmpty()) { "warnings hidden" }
        check(onAllNodesWithText("Mod loading has failed", substring = true).fetchSemanticsNodes().isNotEmpty())
        onNodeWithText("Crash report").performScrollTo().performClick()
        onNodeWithText("All").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("---- Minecraft Crash Report ----").fetchSemanticsNodes().isNotEmpty() }
        shot(this, "debug-crash-report.png")
        assertTrue(onAllNodesWithText("Binary search").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `the top bar's debug button only shows while a debug session is going on`() = runComposeUiTest {
        val game = Files.createTempDirectory("instance")
        Files.createDirectories(game.resolve("mods")).resolve("testmod-1.0.jar").toFile().writeBytes(ByteArray(0))
        val inst = GameInstance(LauncherKind.GDLAUNCHER, "Test Instance", game, game)
        var sw: dev.visualpakku.desktop.ui.ModSwitcher? = null
        setContent {
            VisualPakkuTheme {
                val switcher = rememberModSwitcher(inst, 0, gameRunning = { running }) {}
                sw = switcher
                androidx.compose.foundation.layout.Column {
                    dev.visualpakku.desktop.ui.TopBar("Demo Pack", 0, {}, {}, {}, {}, "devin",
                        debug = { switcher?.let { dev.visualpakku.desktop.ui.DebugChip(it, open = false) {} } })
                }
            }
        }
        waitUntil(timeoutMillis = 5000) { sw?.complete == true }
        // nothing going on: no debug button (the debugger lives on the Problems page)
        assertTrue(onAllNodesWithTag("debug-chip").fetchSemanticsNodes().isEmpty())
        runOnIdle { sw!!.set(listOf("testmod-1.0.jar"), false) { null } }
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("1 mod disabled").fetchSemanticsNodes().isNotEmpty() }
        shot(this, "topbar-debug.png")
    }

    @Test fun `the log follows its end, stops when scrolled up, and keeps the indentation`() = runComposeUiTest {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        val game = Files.createTempDirectory("instance")
        Files.createDirectories(game.resolve("mods"))
        val log = Files.createDirectories(game.resolve("logs")).resolve("latest.log").toFile()
        log.writeText((1..200).joinToString("\n", postfix = "\n") { "[12:00:00] [main/INFO]: line $it" })
        val inst = GameInstance(LauncherKind.PRISM, "Test Instance", game, game)
        mainClock.autoAdvance = true
        setContent {
            VisualPakkuTheme {
                val switcher = rememberModSwitcher(inst, 0) {}
                CompositionLocalProvider(LocalModSwitcher provides switcher) { switcher?.let { DebugScreen(it, details, {}, {}, {}, {}) } }
            }
        }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Show log").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Show log").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("line 200").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Show in folder").performScrollTo()
        // new lines come in: the end stays in view
        log.appendText("[12:00:01] [main/ERROR]: boom\n\tat TRANSFORMER/create@6.0.6/com.simibubi.create.Foo.bar(Foo.java:1)\n")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Foo.bar  Foo.java:1").fetchSemanticsNodes().isNotEmpty() }
        check(onAllNodesWithText("line 1").fetchSemanticsNodes().isEmpty()) { "the start scrolled away" }
        shot(this, "debug-log-follow.png")
        // scrolled up: it stays there, with a way back to the end
        onNodeWithText("line 190").performMouseInput { moveTo(center); scroll(-5f) }
        waitForIdle()
        shot(this, "debug-log-scrolled.png")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Jump to end").fetchSemanticsNodes().isNotEmpty() }
        log.appendText("[12:00:02] [main/INFO]: later\n")
        Thread.sleep(2500); waitForIdle()
        check(onAllNodesWithText("later").fetchSemanticsNodes().isEmpty()) { "didn't jump while scrolled up" }
        onNodeWithText("Jump to end").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("later").fetchSemanticsNodes().isNotEmpty() }
        check(onAllNodesWithText("Jump to end").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `wide window - the crash gets the big side, next to the log`() = androidx.compose.ui.test.runDesktopComposeUiTest(1600, 1000) {
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(dir)) as Outcome.Ok).value }
        val game = Files.createTempDirectory("instance")
        val mods = Files.createDirectories(game.resolve("mods"))
        jar(mods, "reeses.jar", "reeses_sodium_options", "Reese's Sodium Options")
        jar(mods, "soapi.jar", "sodiumoptionsapi", "Sodium Options API")
        jar(mods, "sodium.jar", "sodium", "Sodium")
        jar(mods, "sable.jar", "sable", "Sable")
        Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-12-05_13.37.22-fml.txt").toFile()
            .writeText(javaClass.getResource("/neoforge-loading.txt")!!.readText())
        Files.createDirectories(game.resolve("logs")).resolve("latest.log").toFile().writeText("[14:05:20] [main/INFO]: hello\n")
        val inst = GameInstance(LauncherKind.PRISM, "Test Instance", game, game)
        setContent {
            VisualPakkuTheme {
                val switcher = rememberModSwitcher(inst, 0) {}
                CompositionLocalProvider(LocalModSwitcher provides switcher) { switcher?.let { DebugScreen(it, details, {}, {}, {}, {}, guide = true) } }
            }
        }
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("Very likely").fetchSemanticsNodes().size == 2 }
        check(onAllNodesWithText("The game crashed", substring = true).fetchSemanticsNodes().isNotEmpty())
        shot(this, "debug-wide.png")
        onNodeWithText("Log").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("hello").fetchSemanticsNodes().isNotEmpty() }
    }
}
