package dev.visualpakku.core.instances

import dev.visualpakku.core.launchers.LauncherControl
import dev.visualpakku.core.launchers.LauncherState
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LauncherControlTest {
    private val home = Files.createTempDirectory("home").also {
        val exe = it.resolve("Applications/Prism Launcher.app/Contents/MacOS/prismlauncher")
        Files.createDirectories(exe.parent); Files.writeString(exe, "")
        Files.createDirectories(it.resolve("Applications/Modrinth App.app/Contents/MacOS")); Files.writeString(it.resolve("Applications/Modrinth App.app/Contents/MacOS/Modrinth App"), "")
    }
    private val gameDir = home.resolve("Library/Application Support/PrismLauncher/instances/Willy/minecraft")
    private val instance = GameInstance(LauncherKind.PRISM, "Willy", gameDir.parent, gameDir)

    @Test
    fun `states, launching and running games`() {
        val ran = mutableListOf<List<String>>()
        var procs = listOf<LauncherControl.ProcessView>()
        val c = LauncherControl("Mac OS X", home, { null }, { procs }, { ran += it }, macAppDirs = listOf(home.resolve("Applications")))

        assertEquals(LauncherState.CLOSED, c.state(LauncherKind.PRISM))
        assertEquals(LauncherState.NOT_INSTALLED, c.state(LauncherKind.GDLAUNCHER))
        procs = listOf(LauncherControl.ProcessView("$home/Applications/Modrinth App.app/Contents/MacOS/Modrinth App", emptyList()))
        assertEquals(LauncherState.RUNNING, c.state(LauncherKind.MODRINTH_APP))

        // Prism starts the instance by its folder name
        c.launch(instance)
        assertEquals(listOf("$home/Applications/Prism Launcher.app/Contents/MacOS/prismlauncher", "--launch", "Willy"), ran.last())
        assertTrue(c.info(LauncherKind.PRISM).canLaunchInstance)

        // Minecraft running from this game folder
        procs = listOf(LauncherControl.ProcessView("/usr/bin/java", listOf("-Xmx4G", "net.minecraft.client.main.Main", "--gameDir", gameDir.toString())))
        assertTrue(c.gameRunning(instance))
        assertTrue(!c.gameRunning(instance.copy(gameDir = home.resolve("other"))))
    }

    @Test
    fun `a new Prism instance is a readable instance with Minecraft and the loader`() {
        val home = Files.createTempDirectory("home")
        Files.createDirectories(home.resolve("Library/Application Support/PrismLauncher/instances"))
        val discovery = InstanceDiscovery("Mac OS X", home) { null }
        val pack = dev.visualpakku.core.model.PackSummary(dev.visualpakku.core.model.PackId("/p"), "Willy Brandtmeister", "1.0", listOf("1.21.1"),
            listOf(dev.visualpakku.core.model.Loader("neoforge", "21.1.262")), emptySet())
        val inst = (dev.visualpakku.core.launchers.NewInstances.prism(discovery, pack) as dev.visualpakku.core.Outcome.Ok).value
        assertEquals("Willy Brandtmeister" to "1.21.1", inst.name to inst.mcVersion)
        assertEquals("neoforge", inst.loader)
        assertTrue(Files.readString(inst.root.resolve("mmc-pack.json")).contains("\"net.neoforged\""))
        // a second one doesn't overwrite the first
        val second = (dev.visualpakku.core.launchers.NewInstances.prism(discovery, pack) as dev.visualpakku.core.Outcome.Ok).value
        assertTrue(second.root != inst.root)
    }
}
