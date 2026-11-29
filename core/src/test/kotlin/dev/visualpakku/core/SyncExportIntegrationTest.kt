package dev.visualpakku.core

import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.export.ExportFormat
import dev.visualpakku.core.export.PackExporter
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.core.sync.InstanceSyncer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real downloads. Only with NETWORK_TESTS=1. */
class SyncExportIntegrationTest {
    private val enabled = System.getenv("NETWORK_TESTS") == "1"
    private val repo = PakkuPackRepository()

    @Test
    fun `sync into a prism instance, resync and removal`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val packDir = Fixtures.copyOf("demo")
        packDir.resolve("config/test.toml").apply { parent.createDirectories(); writeText("a=1") }
        val id = PackId.of(packDir)
        val pack = repo.loadSummary(id).orFail()

        val root = Files.createTempDirectory("prism-instance")
        root.resolve("instance.cfg").writeText("name=Test\n")
        root.resolve("mmc-pack.json").writeText("""{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.fabricmc.fabric-loader","version":"0.16.14"}]}""")
        root.resolve("minecraft/mods").createDirectories()
        root.resolve("minecraft/mods/users-own-mod.jar").writeText("mine")
        val instance = InstanceDiscovery().inspect(root)!!

        val syncer = InstanceSyncer()
        val plan = syncer.plan(pack, instance).orFail()
        println("plan1: " + ChangeKind.entries.associateWith { plan.count(it) } + " warnings=${plan.warnings}")
        assertEquals(listOf("mods/users-own-mod.jar"), plan.unmanaged)
        assertTrue(plan.changes.none { it.relPath.startsWith("mods/ledger") }, "server-only mod not synced to client")

        var lastProgress = 0L
        val result = syncer.apply(plan.token) { done, _ -> lastProgress = done }.orFail()
        println("result1: $result progress=$lastProgress")
        assertTrue(result.errors.isEmpty(), result.errors.toString())
        val mods = instance.gameDir.resolve("mods").listDirectoryEntries().map { it.name }
        assertTrue(mods.any { it.startsWith("sodium-fabric") })
        assertTrue("users-own-mod.jar" in mods)
        assertEquals("a=1", instance.gameDir.resolve("config/test.toml").readText())

        val plan2 = syncer.plan(pack, instance).orFail()
        assertTrue(plan2.actionable.isEmpty(), "second sync has nothing to do: ${plan2.actionable}")

        // remove Mod Menu from the pack, edit a config in the instance and in the pack
        val modMenu = repo.loadDetails(id).orFail().projects.first { it.slugs[Platform.MODRINTH] == "modmenu" }
        PakkuPackEditor(repo).remove(id, setOf(modMenu.id)).orFail()
        instance.gameDir.resolve("config/test.toml").writeText("a=user")
        packDir.resolve("config/test.toml").writeText("a=2")

        val plan3 = syncer.plan(pack, instance).orFail()
        val kinds = plan3.actionable.associate { it.relPath to it.kind }
        println("plan3: $kinds")
        assertEquals(ChangeKind.REMOVED, kinds.entries.first { it.key.startsWith("mods/modmenu") }.value)
        assertEquals(ChangeKind.CONFLICT, kinds["config/test.toml"])

        val result3 = syncer.apply(plan3.token).orFail()
        assertTrue(instance.gameDir.resolve("mods").listDirectoryEntries().none { it.name.startsWith("modmenu") })
        assertEquals("a=user", instance.gameDir.resolve("config/test.toml").readText(), "conflict skipped by default")
        assertTrue(result3.backupDir!!.resolve("mods").listDirectoryEntries().any { it.name.startsWith("modmenu") }, "removed file is in backup")
        assertTrue(instance.gameDir.resolve("mods/users-own-mod.jar").exists())

        // without configs: the config is neither written nor removed, mods still are
        packDir.resolve("config/test.toml").writeText("a=3")
        val plan4 = syncer.plan(pack, instance, includeConfigs = false).orFail()
        assertTrue(plan4.changes.none { it.relPath.startsWith("config/") }, "configs left out: ${plan4.changes}")
        syncer.apply(plan4.token).orFail()
        assertEquals("a=user", instance.gameDir.resolve("config/test.toml").readText())
    }

    @Test
    fun `server pack excludes client-only content, mrpack carries env`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val id = PackId.of(Fixtures.copyOf("demo"))
        val out = Files.createTempDirectory("export")
        val exporter = PackExporter()

        val server = exporter.export(id, ExportFormat.SERVER_PACK, out).orFail()
        val entries = ZipFile(server.file.toFile()).use { z -> z.entries().toList().map { it.name } }
        println("serverpack ${server.file.name}: ${entries.filter { it.endsWith(".jar") }} warnings=${server.warnings}")
        val jars = entries.filter { it.endsWith(".jar") }.map { it.substringAfterLast('/') }
        assertTrue(jars.any { it.startsWith("ledger") }, "server-only mod present")
        assertTrue(jars.any { it.startsWith("lithium") }, "both-sides mod present")
        assertTrue(jars.none { it.startsWith("sodium") || it.startsWith("modmenu") }, "client-only mods absent: $jars")
        assertTrue(entries.none { it.startsWith("resourcepacks/") || it.startsWith("shaderpacks/") })

        val mr = exporter.export(id, ExportFormat.MODRINTH, out).orFail()
        val index = ZipFile(mr.file.toFile()).use { z -> z.getInputStream(z.getEntry("modrinth.index.json")).readBytes().decodeToString() }
        val files = Json.parseToJsonElement(index).jsonObject["files"]!!.jsonArray.map { it.jsonObject }
        val sodium = files.first { it["path"]!!.jsonPrimitive.content.startsWith("mods/sodium") }
        val ledger = files.first { it["path"]!!.jsonPrimitive.content.startsWith("mods/ledger") }
        println("mrpack env sodium=${sodium["env"]} ledger=${ledger["env"]}")
        assertEquals("unsupported", sodium["env"]!!.jsonObject["server"]!!.jsonPrimitive.content)
        assertEquals("unsupported", ledger["env"]!!.jsonObject["client"]!!.jsonPrimitive.content)
    }

    /** Regression: Pakku's export rules aren't thread-safe; repeated exports must stay complete. */
    @Test
    fun `repeated mrpack exports are complete`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val id = PackId.of(Fixtures.copyOf("demo"))
        val exporter = PackExporter()
        val counts = (1..8).map {
            val file = exporter.export(id, ExportFormat.MODRINTH, Files.createTempDirectory("export")).orFail().file
            val index = ZipFile(file.toFile()).use { z -> z.getInputStream(z.getEntry("modrinth.index.json")).readBytes().decodeToString() }
            Json.parseToJsonElement(index).jsonObject["files"]!!.jsonArray.size
        }
        println("mrpack file counts: $counts")
        assertTrue(counts.all { it == 14 }, "every export lists all 14 files: $counts")
    }
}
