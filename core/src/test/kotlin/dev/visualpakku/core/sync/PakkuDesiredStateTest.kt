package dev.visualpakku.core.sync

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PakkuDesiredStateTest {
    @Test
    fun `client files follow pakku side rules and include local and config overrides`() = runTest {
        val dir = Fixtures.copyOf("demo")
        dir.resolve("config/sodium-options.json").apply { parent.createDirectories(); writeText("{}") }
        dir.resolve(".pakku/client-overrides/mods/client-local.jar").apply { parent.createDirectories(); writeText("c") }
        dir.resolve(".pakku/server-overrides/mods/server-local.jar").apply { parent.createDirectories(); writeText("s") }

        val files = PakkuDesiredState.clientFiles(dir).orFail().associateBy { it.relPath }

        assertTrue(files.keys.any { it.startsWith("mods/sodium-fabric") }, "client mod")
        assertTrue(files.keys.any { it.startsWith("mods/lithium-fabric") }, "both")
        assertTrue(files.keys.none { it.startsWith("mods/ledger") }, "server-only mod excluded")
        assertTrue(files.keys.any { it.startsWith("resourcepacks/") })
        assertTrue(files.keys.any { it.startsWith("shaderpacks/") })
        assertEquals(SyncCategory.CONFIG, files.getValue("config/sodium-options.json").category)
        assertTrue("mods/client-local.jar" in files)
        assertTrue("mods/server-local.jar" !in files)
        assertTrue(files.values.filter { it.category == SyncCategory.MOD && it.source is FileSource.Remote }.all { it.sha1 != null })
    }
}
