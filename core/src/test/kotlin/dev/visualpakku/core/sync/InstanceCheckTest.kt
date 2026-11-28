package dev.visualpakku.core.sync

import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InstanceCheckTest {
    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun want(rel: String, content: String, label: String, manual: Boolean = false) = DesiredFile(
        rel, label, label, if (rel.startsWith("mods")) SyncCategory.MOD else SyncCategory.RESOURCE, sha1(content),
        if (manual) FileSource.Manual(label) else FileSource.Remote("https://x.invalid/$rel", sha1(content), null, 1),
    )

    @Test
    fun `finds missing, disabled, other versions, changed and extra files`() = runTest {
        val dir = Files.createTempDirectory("inst")
        dir.resolve("mods").createDirectories(); dir.resolve("resourcepacks").createDirectories()
        dir.resolve("mods/jei-19.21.jar").writeText("jei")                  // ok
        dir.resolve("mods/sodium-neoforge-0.6.9.jar").writeText("old")      // other version of sodium 0.6.13
        dir.resolve("mods/iris-1.8.jar.disabled").writeText("iris")         // disabled in the launcher
        dir.resolve("mods/lithium-0.15.jar").writeText("changed by hand")   // same name, other content
        dir.resolve("mods/somethingelse-2.0.jar").writeText("x")            // not in the pack
        dir.resolve("config").createDirectories(); dir.resolve("config/a.toml").writeText("a")
        val desired = listOf(
            want("mods/jei-19.21.jar", "jei", "JEI"),
            want("mods/sodium-neoforge-0.6.13+mc1.21.1.jar", "new", "Sodium"),
            want("mods/iris-1.8.jar", "iris", "Iris"),
            want("mods/lithium-0.15.jar", "lithium", "Lithium"),
            want("mods/tempadtomapx-0.1.1+neoforge-1.21.1.jar", "t", "Tempad to Map"),
            want("mods/blocked-1.0.jar", "b", "Blocked Mod", manual = true),
            want("resourcepacks/fresh.zip", "f", "Fresh Animations"),
            DesiredFile("config/a.toml", "cfg", "config", SyncCategory.CONFIG, sha1("other"), FileSource.Local(dir)),
        )
        val r = InstanceCheck.compare(desired, GameInstance(LauncherKind.MODRINTH_APP, "Willy", dir, dir))
        fun state(label: String) = r.files.single { it.label == label }.state
        assertEquals(CheckState.OK, state("JEI"))
        assertEquals(CheckState.OTHER_VERSION, state("Sodium"))
        assertEquals("sodium-neoforge-0.6.9.jar", r.files.single { it.label == "Sodium" }.otherFile)
        assertEquals(CheckState.DISABLED, state("Iris"))
        assertEquals(CheckState.DIFFERENT, state("Lithium"))
        assertEquals(CheckState.MISSING, state("Tempad to Map"))
        assertEquals(CheckState.MISSING, state("Fresh Animations"))
        assertTrue(r.files.single { it.label == "Blocked Mod" }.needsBrowser)
        assertTrue(r.files.none { it.category == SyncCategory.CONFIG }, "configs aren't checked")
        assertEquals(listOf("mods/somethingelse-2.0.jar"), r.extra)
        assertEquals(1, r.ok)
        val text = r.asText("Willy Brandtmeister")
        assertTrue("Missing (3)" in text && "Tempad to Map" in text && "(has sodium-neoforge-0.6.9.jar)" in text, text)
    }

    @Test
    fun `version stems`() {
        assertEquals("sodiumneoforge", InstanceCheck.stem("sodium-neoforge-0.6.13+mc1.21.1.jar"))
        assertEquals("createqualityoflife", InstanceCheck.stem("Create Quality of Life-1.21.1-1.6.3-fix1.jar"))
        assertEquals("jei", InstanceCheck.stem("jei-1.21.1-neoforge-19.21.0.247.jar"))
    }
}
