package dev.visualpakku.desktop

import androidx.compose.runtime.Composable
import dev.visualpakku.core.model.*
import dev.visualpakku.desktop.studio.ModuleLock
import dev.visualpakku.desktop.studio.ModuleRules
import dev.visualpakku.studio.api.*
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleRulesTest {
    private fun module(id: String, requires: Requirements = Requirements(), api: String = API_VERSION) = object : StudioModule {
        override val descriptor = ModuleDescriptor(id, id, "", "1", api, requires = requires)
        override fun create(context: ModuleContext) = object : ModuleInstance { @Composable override fun Content() {} }
    }
    private fun pack(loader: String = "neoforge", mc: String = "1.21.1", vararg mods: String) = PackDetails(
        PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf(mc), listOf(Loader(loader, "1")), setOf(Platform.MODRINTH)),
        mods.map { ProjectEntry(it, it, mapOf(Platform.MODRINTH to it), ProjectKind.MOD, Side.BOTH, emptySet(), "$it.jar", null, false, emptySet(), emptySet()) })

    @Test fun `version ranges`() {
        assertTrue(ModuleRules.inRange("1.20.1", "[1.20.1,1.21.2)"))
        assertTrue(ModuleRules.inRange("1.21.1", "[1.20.1,1.21.2)"))
        assertFalse(ModuleRules.inRange("1.21.2", "[1.20.1,1.21.2)"))
        assertFalse(ModuleRules.inRange("1.19.2", "[1.20.1,)"))
        assertTrue(ModuleRules.inRange("26.3", "[1.21,)"))
        assertTrue(ModuleRules.inRange("1.20.1", "1.20.1"))
    }

    @Test fun `api versions - same major, minor not newer than the host`() {
        assertTrue(ModuleRules.apiCompatible("1.0"))
        assertFalse(ModuleRules.apiCompatible("2.0"))
        assertFalse(ModuleRules.apiCompatible("1.9"))
    }

    @Test fun `every kind of lock`() {
        val create = ModRequirement("Create", setOf("create"), modrinth = "create")
        val mods = listOf(
            module("free"),
            module("needs-create", Requirements(mods = listOf(create))),
            module("fabric-only", Requirements(loaders = setOf("fabric"))),
            module("old-mc", Requirements(minecraft = "[1.20.1,1.21)")),
            module("needs-other", Requirements(modules = listOf("free"))),
            module("future", api = "1.5"),
        )
        val e = ModuleRules.entries(mods, emptySet(), pack(), emptyMap(), mods.map { it.descriptor.id }.toSet() - "free").associateBy { it.id }
        assertTrue(e.getValue("needs-create").locks.single() is ModuleLock.MissingMod)
        assertTrue(e.getValue("fabric-only").locks.single() is ModuleLock.WrongLoader)
        assertTrue(e.getValue("old-mc").locks.single() is ModuleLock.WrongMinecraft)
        assertTrue(e.getValue("needs-other").locks.single() is ModuleLock.NeedsModule, "free isn't on in the project")
        assertTrue(e.getValue("future").locks.single() is ModuleLock.IncompatibleApi)
        assertTrue(e.getValue("free").locks.isEmpty() && !e.getValue("free").enabled)
        // with Create in the pack, the module is ready
        assertTrue(ModuleRules.entries(mods, emptySet(), pack(mods = arrayOf("create")), emptyMap(), setOf("needs-create")).first { it.id == "needs-create" }.ready)
    }

    @Test fun `modules start after the ones they need`() {
        val a = module("a", Requirements(modules = listOf("b")))
        val b = module("b", Requirements(modules = listOf("c")))
        val c = module("c")
        val order = ModuleRules.startOrder(ModuleRules.entries(listOf(a, b, c), emptySet(), pack(), emptyMap(), setOf("a", "b", "c")))
        assertEquals(listOf("c", "b", "a"), order.map { it.id })
    }
}
