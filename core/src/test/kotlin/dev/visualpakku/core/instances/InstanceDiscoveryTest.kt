package dev.visualpakku.core.instances

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstanceDiscoveryTest {
    private fun Path.file(rel: String, text: String) = resolve(rel).also { it.parent.createDirectories(); it.writeText(text) }

    @Test
    fun `finds prism, curseforge and modrinth instances on macOS`() {
        val home = Files.createTempDirectory("home")
        val prism = home.resolve("Library/Application Support/PrismLauncher")
        prism.file("prismlauncher.cfg", "[General]\nInstanceDir=/does/not/matter\n")
        // custom absolute InstanceDir pointing into the temp home
        val customInstances = home.resolve("Games/Prism")
        prism.file("prismlauncher.cfg", "InstanceDir=${customInstances}\n")
        customInstances.file("Fabric Pack/instance.cfg", "name=Mein Fabric Pack\n")
        customInstances.file("Fabric Pack/mmc-pack.json", """{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.fabricmc.fabric-loader","version":"0.16.14"}]}""")
        customInstances.resolve("Fabric Pack/minecraft/mods").createDirectories()

        home.file("Documents/curseforge/minecraft/Instances/CF Pack/minecraftinstance.json",
            """{"name":"CF Pack","gameVersion":"1.20.1","baseModLoader":{"name":"forge-47.3.0"}}""")
        home.resolve("Library/Application Support/ModrinthApp/profiles/MR Profile/mods").createDirectories()

        val found = InstanceDiscovery("Mac OS X", home) { null }.discover()
        assertEquals(listOf(LauncherKind.PRISM, LauncherKind.CURSEFORGE, LauncherKind.MODRINTH_APP), found.map { it.launcher })

        val p = found[0]
        assertEquals("Mein Fabric Pack", p.name)
        assertEquals("1.21.1", p.mcVersion)
        assertEquals("fabric", p.loader)
        assertEquals(customInstances.resolve("Fabric Pack/minecraft"), p.gameDir)

        val cf = found[1]
        assertEquals("forge", cf.loader)
        assertEquals(cf.root, cf.gameDir)
        assertNull(found[2].mcVersion)
    }

    @Test
    fun `windows paths use APPDATA and user profile`() {
        val home = Files.createTempDirectory("home")
        val appData = home.resolve("AppData/Roaming")
        appData.file("PrismLauncher/instances/X/instance.cfg", "name=X\n")
        home.file("curseforge/minecraft/Instances/Y/minecraftinstance.json", "{}")
        val found = InstanceDiscovery("Windows 11", home) { if (it == "APPDATA") appData.toString() else null }.discover()
        assertEquals(listOf("X", "Y"), found.map { it.name })
    }

    @Test
    fun `finds gdlauncher carbon and legacy instances`() {
        val home = Files.createTempDirectory("home")
        val carbon = home.resolve("Library/Application Support/gdlauncher_carbon/data/instances/Willy")
        carbon.file("instance.json", """{"_version":"1","name":"Willy Brandtmeister","game_configuration":{"version":{"release":"1.21.1","modloaders":[{"type":"Neoforge","version":"21.1.262"}]}}}""")
        carbon.resolve("instance/mods").createDirectories()
        home.file("Library/Application Support/gdlauncher_next/instances/Old Pack/config.json",
            """{"loader":{"loaderType":"fabric","mcVersion":"1.20.1","loaderVersion":"0.15.0"}}""")
        home.resolve("Library/Application Support/gdlauncher_next/instances/NoConfig").createDirectories()

        val discovery = InstanceDiscovery("Mac OS X", home) { null }
        val found = discovery.discover()
        assertEquals(listOf("Old Pack", "Willy Brandtmeister"), found.map { it.name })
        val willy = found.single { it.name == "Willy Brandtmeister" }
        assertEquals(LauncherKind.GDLAUNCHER, willy.launcher)
        assertEquals("neoforge", willy.loader)
        assertEquals("1.21.1", willy.mcVersion)
        assertEquals(carbon.resolve("instance"), willy.gameDir)
        assertEquals("fabric", found.single { it.name == "Old Pack" }.loader)

        // picking either the instance folder or its game folder resolves to the same instance
        assertEquals(willy.gameDir, discovery.inspect(carbon)!!.gameDir)
        assertEquals(LauncherKind.GDLAUNCHER, discovery.inspect(carbon.resolve("instance"))!!.launcher)
    }

    @Test
    fun `any picked folder is usable`() {
        val dir = Files.createTempDirectory(".minecraft")
        assertEquals(LauncherKind.FOLDER, InstanceDiscovery("Linux", dir) { null }.inspect(dir)!!.launcher)
    }

    @Test
    fun `instance icons are found for prism, curseforge and gdlauncher`() {
        val home = Files.createTempDirectory("home")
        val prism = home.resolve("Library/Application Support/PrismLauncher")
        prism.file("instances/A/instance.cfg", "name=A\niconKey=my_icon\n")
        prism.file("instances/B/instance.cfg", "name=B\niconKey=flame\n")
        prism.file("icons/my_icon.webp", "img")
        val cfImage = home.file("cf-images/pack.jpeg", "img")
        home.file("Documents/curseforge/minecraft/Instances/C/minecraftinstance.json", """{"name":"C","profileImagePath":"${cfImage.toString().replace("\\", "/")}"}""")
        home.file("Library/Application Support/gdlauncher_carbon/data/instances/D/instance.json", """{"name":"D","icon":"icon.jpeg","game_configuration":{"version":{"release":"1.21.1","modloaders":[]}}}""")
        home.file("Library/Application Support/gdlauncher_carbon/data/instances/D/icon.jpeg", "img")

        val found = InstanceDiscovery("Mac OS X", home) { null }.discover().associateBy { it.name }
        assertEquals(prism.resolve("icons/my_icon.webp"), found.getValue("A").iconPath)
        assertNull(found.getValue("B").iconPath, "built-in prism icon has no file")
        assertEquals(cfImage, found.getValue("C").iconPath)
        assertEquals("icon.jpeg", found.getValue("D").iconPath?.fileName?.toString())
    }
}
