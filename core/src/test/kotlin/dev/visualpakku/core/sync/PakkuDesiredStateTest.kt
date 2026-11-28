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

    @Test
    fun `curseforge files use the mirror, blocked ones need the browser until downloaded`() = runTest {
        val dir = Fixtures.copyOf("multiplatform")
        val cache = java.nio.file.Files.createTempDirectory("cache")
        val manual = dev.visualpakku.core.curseforge.ManualDownloads(cache)
        val files = PakkuDesiredState.clientFiles(dir, manual).orFail().associateBy { it.label.lowercase() }

        // only on CurseForge and blocked: browser download with the right page
        val blocked = files.values.single { (it.source as? FileSource.Manual)?.blocked != null }
        val info = (blocked.source as FileSource.Manual).blocked!!
        assertEquals("blocked-mod-1.0.jar", info.fileName)
        assertEquals("https://www.curseforge.com/minecraft/mc-mods/blocked-mod/download/9001", info.pageUrl)
        // blocked on CurseForge but on Modrinth: the Modrinth file is used
        val dual = files.values.single { it.relPath.endsWith("dual-1.2.jar") }
        assertTrue((dual.source as FileSource.Remote).url.startsWith("https://cdn.modrinth.com/"))
        // origins: what the user sees next to each file
        assertEquals(dev.visualpakku.core.model.Origin.BROWSER_DOWNLOAD, blocked.origin)
        assertEquals(dev.visualpakku.core.model.Origin.MODRINTH, dual.origin)

        // after the user downloaded it in the browser, the verified copy is used
        val downloads = java.nio.file.Files.createTempDirectory("dl")
        val jar = downloads.resolve("blocked-mod-1.0.jar")
        java.nio.file.Files.write(jar, ByteArray(info.size.toInt()))
        assertEquals(setOf(info), manual.collect(listOf(info), listOf(downloads)))
        val again = PakkuDesiredState.clientFiles(dir, manual).orFail().single { it.relPath.endsWith("blocked-mod-1.0.jar") }
        assertTrue(again.source is FileSource.Local, "collected copy is used: ${again.source}")
    }
}
