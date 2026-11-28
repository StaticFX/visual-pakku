package dev.visualpakku.core.importing

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.export.ExportFormat
import dev.visualpakku.core.export.PackExporter
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.sync.InstanceSyncer
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImportIntegrationTest {
    private val enabled = System.getenv("NETWORK_TESTS") == "1"
    private val repo = PakkuPackRepository()

    @Test
    fun `mrpack loader keys are normalized`() {
        assertEquals(mapOf("fabric" to "0.16.14", "neoforge" to "21.1.1"),
            PakkuImporter.normalizeLoaders(mapOf("fabric-loader" to "0.16.14", "neoforge" to "21.1.1")))
    }

    @Test
    fun `import an mrpack round trip`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val source = Fixtures.copyOf("demo")
        source.resolve("config/test.toml").apply { parent.createDirectories(); writeText("a=1") }
        val mrpack = PackExporter().export(PackId.of(source), ExportFormat.MODRINTH, Files.createTempDirectory("out")).orFail().file

        val importer = PakkuImporter { false }
        val preview = importer.analyzeFile(mrpack).orFail()
        println("mrpack preview: ${preview.recognized.size} projects, loader=${preview.loader}, overrides=${preview.overrideFiles}, warnings=${preview.warnings}")
        assertEquals("fabric", preview.loader?.name)
        assertEquals(14, preview.recognized.size)

        val id = importer.import(ImportRequest(preview.token, Files.createTempDirectory("packs"), "imported", "Imported", emptySet())).orFail()
        val details = repo.loadDetails(id).orFail()
        assertEquals(14, details.projects.size)
        assertEquals(PackTarget.MODRINTH, details.summary.target)
        assertEquals("a=1", id.path.resolve("config/test.toml").readText())
        assertTrue("\"config\"" in id.path.resolve("pakku.json").readText())
    }

    @Test
    fun `import a prism instance with an unknown jar`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        // Build a real instance by syncing the demo pack into it
        val pack = repo.loadSummary(PackId.of(Fixtures.copyOf("demo"))).orFail()
        val root = Files.createTempDirectory("prism")
        root.resolve("instance.cfg").writeText("name=Imported Instance\n")
        root.resolve("mmc-pack.json").writeText("""{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.fabricmc.fabric-loader","version":"0.16.14"}]}""")
        root.resolve("minecraft/config").createDirectories()
        root.resolve("minecraft/config/x.json").writeText("{}")
        val instance = InstanceDiscovery().inspect(root)!!
        val syncer = InstanceSyncer()
        syncer.apply(syncer.plan(pack, instance).orFail().token).orFail()
        instance.gameDir.resolve("mods/handmade-mod.jar").writeText("not on modrinth")

        val importer = PakkuImporter { false }
        val preview = importer.analyzeInstance(instance, PackTarget.MODRINTH).orFail()
        println("instance preview: ${preview.recognized.map { it.name }} local=${preview.localFiles} folders=${preview.folders} warnings=${preview.warnings}")
        assertEquals("0.16.14", preview.loader?.version)
        assertEquals(listOf("mods/handmade-mod.jar"), preview.localFiles)
        assertTrue(preview.recognized.size >= 12, "client files of the demo pack are recognized by hash")

        val id = importer.import(ImportRequest(preview.token, Files.createTempDirectory("packs"), "from-prism", "From Prism", setOf("config"))).orFail()
        val details = repo.loadDetails(id).orFail()
        assertTrue(details.projects.any { it.isLocal && it.fileName == "handmade-mod.jar" })
        assertTrue(id.path.resolve("config/x.json").exists())
        val modMenu = details.projects.first { it.name == "Mod Menu" }
        assertTrue(modMenu.dependencyIds.isNotEmpty(), "dependency links are rebuilt from file metadata")
    }

    @Test
    fun `search, download and import a Modrinth modpack`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val browser = ModpackBrowser()
        val page = dev.visualpakku.core.search.PlatformSearch { null }.search(
            dev.visualpakku.core.model.SearchQuery("fabulously optimized", dev.visualpakku.core.model.ProjectKind.MODPACK, null, null),
            setOf(dev.visualpakku.core.model.Platform.MODRINTH),
        ).orFail()
        val hit = page.hits.first { it.slugs.values.contains("fabulously-optimized") }
        val version = browser.versions(hit).orFail().first { it.releaseType == "release" && "1.21.1" in it.gameVersions }
        println("modpack: ${hit.name} ${version.versionNumber} ${version.fileName}")
        val file = browser.download(version).orFail()

        val importer = PakkuImporter { false }
        val preview = importer.analyzeFile(file).orFail()
        println("preview: ${preview.recognized.size} projects, overrides=${preview.overrideFiles}, loader=${preview.loader}, warnings=${preview.warnings}")
        assertTrue(preview.recognized.size > 10)
        val id = importer.import(ImportRequest(preview.token, Files.createTempDirectory("packs"), "fo", hit.name, emptySet())).orFail()
        assertEquals(preview.recognized.size, repo.loadDetails(id).orFail().projects.count { !it.isLocal })
    }

    @Test
    fun `import a curseforge zip without an api key`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        // A minimal CurseForge export: JEI for NeoForge 1.21.1, a config override and a jar only the pack has.
        val zip = Files.createTempDirectory("cfzip").resolve("Tiny Pack-1.0.zip")
        java.util.zip.ZipOutputStream(Files.newOutputStream(zip)).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(java.util.zip.ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put("manifest.json", """
                {"minecraft":{"version":"1.21.1","modLoaders":[{"id":"neoforge-21.1.262","primary":true}]},
                 "manifestType":"minecraftModpack","manifestVersion":1,"name":"Tiny Pack","version":"1.0","author":"me",
                 "files":[{"projectID":238222,"fileID":9863867,"required":true}],"overrides":"overrides"}
            """.trimIndent())
            put("overrides/config/tiny.toml", "a=1")
            put("overrides/mods/own-addon.jar", "not a real jar")
        }
        val cache = Files.createTempDirectory("manual")
        val importer = PakkuImporter(dev.visualpakku.core.curseforge.ManualDownloads(cache)) { false }
        val preview = importer.analyzeFile(zip).orFail()
        println("CFIMPORT recognized=${preview.recognized.map { it.name to it.platforms }} local=${preview.localFiles} cfOnly=${preview.curseForgeOnly.map { it.fileName }} warnings=${preview.warnings}")

        assertEquals("Tiny Pack", preview.suggestedName)
        assertEquals("1.21.1", preview.mcVersion)
        assertEquals("neoforge", preview.loader?.name)
        kotlin.test.assertTrue(preview.recognized.any { it.name.contains("Just Enough Items") }, "JEI matched on Modrinth by hash")
        kotlin.test.assertTrue("mods/own-addon.jar" in preview.localFiles, "jar from the overrides is a local file")
        kotlin.test.assertTrue(preview.folders.single { it.name == "config" }.selectedByDefault)

        val parent = Files.createTempDirectory("packs")
        val id = importer.import(ImportRequest(preview.token, parent, "tiny", "Tiny Pack", preview.folders.map { it.name }.toSet())).orFail()
        val details = repo.loadDetails(id).orFail()
        kotlin.test.assertTrue(details.projects.any { it.name.contains("Just Enough Items") })
        kotlin.test.assertTrue(id.path.resolve("config/tiny.toml").exists())
    }
}
