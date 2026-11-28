package dev.visualpakku.core

import dev.visualpakku.core.catalog.HttpVersionCatalog
import dev.visualpakku.core.catalog.LoaderKind
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/** Talks to real APIs. Only runs with NETWORK_TESTS=1 so normal builds stay offline and deterministic. */
class NetworkIntegrationTest {
    private val enabled = System.getenv("NETWORK_TESTS") == "1"

    @Test
    fun `version catalog returns data`() = runBlocking {
        if (!enabled) return@runBlocking
        val catalog = HttpVersionCatalog()
        assertTrue(catalog.minecraftVersions().orFail().any { it.id == "1.21.1" && it.isRelease })
        for (loader in LoaderKind.entries) {
            val versions = catalog.loaderVersions(loader, "1.21.1").orFail()
            println("$loader: ${versions.take(3)}")
            assertTrue(versions.isNotEmpty(), "$loader")
        }
    }

    @Test
    fun `check and apply updates on demo pack`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val dir = Fixtures.copyOf("demo")
        // Pretend Sodium is outdated so there is always at least one update to find.
        val lockPath = dir.resolve("pakku-lock.json")
        val lock = Files.readString(lockPath)
        Files.writeString(lockPath, Regex("\"sodium-fabric-[^\"]+\\.jar\"").replace(lock, "\"sodium-OLD.jar\""))
        val id = PackId.of(dir)
        val repo = PakkuPackRepository()
        val editor = PakkuPackEditor(repo)

        val updates = editor.checkUpdates(id) { println("warning: $it") }.orFail()
        updates.forEach { println("${it.name}: ${it.currentFile} -> ${it.newFile}") }
        assertTrue(updates.any { it.currentFile == "sodium-OLD.jar" }, "fake outdated Sodium detected")
        run {
            val applied = editor.applyUpdates(id, updates.map { it.projectId }.toSet()).orFail()
            assertTrue(applied > 0)
            val after = repo.loadDetails(id).orFail()
            updates.forEach { u -> assertTrue(after.projectById(u.projectId)!!.fileName == u.newFile, u.name) }
            assertTrue(editor.checkUpdates(id).orFail().isEmpty(), "second check finds nothing")
        }
    }

    @Test
    fun `search, plan and apply an addition with dependency`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val id = PackId.of(Fixtures.copyOf("demo"))
        val repo = PakkuPackRepository()
        val installer = dev.visualpakku.core.pakku.PakkuProjectInstaller()
        val search = dev.visualpakku.core.search.PlatformSearch { null }

        val page = search.search(
            dev.visualpakku.core.model.SearchQuery("iris", dev.visualpakku.core.model.ProjectKind.MOD, "1.21.1", "fabric"),
            setOf(dev.visualpakku.core.model.Platform.MODRINTH),
        ).orFail()
        val iris = page.hits.first { it.slugs[dev.visualpakku.core.model.Platform.MODRINTH] == "iris" }
        println("search: ${page.totalHits} hits, first=${page.hits.first().name}")

        val plan = installer.planAddition(id, iris, dev.visualpakku.core.model.ProjectKind.MOD).orFail()
        println("plan: root=${plan.root} deps=${plan.dependencies} present=${plan.alreadyPresent} warnings=${plan.warnings}")
        assertTrue("Sodium" in plan.alreadyPresent, "Iris requires Sodium, which is already in the pack")
        assertTrue(!plan.rootAlreadyInstalled)

        installer.applyAddition(id, plan.token).orFail()
        val after = repo.loadDetails(id).orFail()
        val irisEntry = after.projects.first { it.slugs[dev.visualpakku.core.model.Platform.MODRINTH] == "iris" }
        val sodium = after.projects.first { it.slugs[dev.visualpakku.core.model.Platform.MODRINTH] == "sodium" }
        assertTrue(irisEntry.id in sodium.dependentIds, "Sodium is linked as Iris dependency")

        val again = installer.planAddition(id, iris, dev.visualpakku.core.model.ProjectKind.MOD).orFail()
        assertTrue(again.rootAlreadyInstalled, "second plan sees Iris as installed")
    }

    @Test
    fun `metadata provides icons and version numbers`() = runBlocking {
        if (!enabled) return@runBlocking
        val details = PakkuPackRepository().loadDetails(PackId.of(Fixtures.pack("demo"))).orFail()
        val meta = dev.visualpakku.core.meta.ModrinthMetadataService(Files.createTempDirectory("meta")).metadata(details.projects)
        val appleSkin = details.projects.first { it.name == "AppleSkin" }
        println("AppleSkin meta: ${meta[appleSkin.id]}")
        assertTrue(meta[appleSkin.id]?.versionNumber == "3.0.6+mc1.21")
        assertTrue(meta.values.count { it.iconUrl != null } >= 10)
    }

    @Test
    fun `adding to an empty pack pulls in new dependencies`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val repo = PakkuPackRepository()
        val id = PakkuPackEditor(repo).createPack(
            dev.visualpakku.core.model.NewPackRequest(
                Files.createTempDirectory("new"), "p", "P", "1", "", "1.21.1",
                dev.visualpakku.core.model.Loader("fabric", "0.16.14"), dev.visualpakku.core.model.PackTarget.MODRINTH,
            )
        ).orFail()
        val installer = dev.visualpakku.core.pakku.PakkuProjectInstaller()
        val hit = dev.visualpakku.core.model.SearchHit(
            "mOgUt4GM", "Mod Menu", "", "", null, 0, mapOf(dev.visualpakku.core.model.Platform.MODRINTH to "modmenu"), null, emptyList(),
        )
        val plan = installer.planAddition(id, hit, dev.visualpakku.core.model.ProjectKind.MOD).orFail()
        println("empty-pack plan: deps=${plan.dependencies.map { it.name }} warnings=${plan.warnings}")
        assertTrue(plan.dependencies.any { it.name == "Fabric API" })

        installer.applyAddition(id, plan.token).orFail()
        val after = repo.loadDetails(id).orFail()
        assertTrue(after.projects.size == 1 + plan.dependencies.size)
        val modMenu = after.projects.first { it.name == "Mod Menu" }
        assertTrue(modMenu.dependencyIds.size == plan.dependencies.size, "all deps linked to Mod Menu")
    }

    @Test
    fun `dependency graph includes optional and incompatible deps`() = runBlocking {
        if (!enabled) return@runBlocking
        val details = PakkuPackRepository().loadDetails(PackId.of(Fixtures.pack("demo"))).orFail()
        val graph = dev.visualpakku.core.meta.ModrinthMetadataService(Files.createTempDirectory("meta")).dependencies(details.projects)
        val byName = details.projects.associateBy { it.name }
        val modMenu = graph.of(byName.getValue("Mod Menu").id)
        assertTrue(modMenu.any { it.name == "Fabric API" && it.type == dev.visualpakku.core.model.DependencyType.REQUIRED && it.installedEntryId != null })
        val fabricApi = byName.getValue("Fabric API").id
        assertTrue(graph.dependentsOf(fabricApi).map { it.first }.contains(byName.getValue("Mod Menu").id))
        val all = graph.edges.values.flatten()
        println("types in demo graph: " + all.groupingBy { it.type }.eachCount())
        assertTrue(all.any { it.type == dev.visualpakku.core.model.DependencyType.OPTIONAL && it.installedEntryId == null }, "JEI has an optional dep not in the pack")
        assertTrue(graph.missingRequired.isEmpty(), "demo pack is complete")
    }

    @Test
    fun `pinned projects are skipped by update checks`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val dir = Fixtures.copyOf("demo")
        val lockPath = dir.resolve("pakku-lock.json")
        Files.writeString(lockPath, Regex("\"sodium-fabric-[^\"]+\\.jar\"").replace(Files.readString(lockPath), "\"sodium-OLD.jar\""))
        val id = PackId.of(dir)
        val repo = PakkuPackRepository()
        val editor = PakkuPackEditor(repo)
        val sodium = repo.loadDetails(id).orFail().projects.first { it.name == "Sodium" }

        val before = editor.checkUpdates(id).orFail()
        val u = before.first { it.projectId == sodium.id }
        println("sodium update: $u")
        assertTrue(u.newFileIds.isNotEmpty() && u.published != null)

        editor.setPinned(id, sodium.id, true).orFail()
        assertTrue(editor.checkUpdates(id).orFail().none { it.projectId == sodium.id }, "pinned sodium is not offered")
    }

    @Test
    fun `changeset with add and update is staged and applied`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val dir = Fixtures.copyOf("demo")
        val lockPath = dir.resolve("pakku-lock.json")
        Files.writeString(lockPath, Regex("\"sodium-fabric-[^\"]+\\.jar\"").replace(Files.readString(lockPath), "\"sodium-OLD.jar\""))
        val id = PackId.of(dir)
        val repo = PakkuPackRepository()
        val runner = dev.visualpakku.core.changes.ChangesetRunner(repo, PakkuPackEditor(repo), dev.visualpakku.core.pakku.PakkuProjectInstaller())
        val sodium = repo.loadDetails(id).orFail().projects.first { it.name == "Sodium" }
        val emi = dev.visualpakku.core.model.SearchHit("fRiHVvU7", "EMI", "", "", null, 0, mapOf(dev.visualpakku.core.model.Platform.MODRINTH to "emi"), null, emptyList())

        val staged = runner.stage(id, listOf(
            dev.visualpakku.core.changes.Change.Add(emi, dev.visualpakku.core.model.ProjectKind.MOD),
            dev.visualpakku.core.changes.Change.Update(sodium.id, sodium.name, null),
        )) { steps -> println("steps: " + steps.joinToString { it.state.name.take(4) + ":" + it.label }) }.orFail()
        println("diff: " + staged.diff.projects)
        assertTrue(staged.diff.projects.any { it.kind == dev.visualpakku.core.changes.ProjectChangeKind.ADDED && it.name == "EMI" && !it.asDependency })
        assertTrue(staged.diff.projects.any { it.kind == dev.visualpakku.core.changes.ProjectChangeKind.UPDATED && it.name == "Sodium" })
        runner.apply(staged.token).orFail()
        assertTrue(repo.loadDetails(id).orFail().projects.any { it.name == "EMI" })
    }

    /** A multiplatform pack (e.g. imported from the CurseForge app) without a CurseForge key. */
    @Test
    fun `adding to a multiplatform pack without a CurseForge key resolves on Modrinth`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val dir = Fixtures.copyOf("demo")
        val lock = dir.resolve("pakku-lock.json")
        lock.toFile().writeText(lock.toFile().readText().replace("\"target\": \"modrinth\"", "\"target\": \"multiplatform\""))
        val id = PackId.of(dir)
        val hit = dev.visualpakku.core.model.SearchHit("iris", "Iris Shaders", "", "", null, 0,
            mapOf(dev.visualpakku.core.model.Platform.MODRINTH to "iris"), null, emptyList())

        val keyless = dev.visualpakku.core.pakku.PakkuProjectInstaller { false }
        val plan = keyless.planAddition(id, hit, dev.visualpakku.core.model.ProjectKind.MOD).orFail()
        println("keyless plan: root=${plan.root} warnings=${plan.warnings}")
        assertTrue(plan.root.fileName?.startsWith("iris") == true, plan.toString())
        keyless.applyAddition(id, plan.token).orFail()
        assertTrue(PakkuPackRepository().loadDetails(id).orFail().projects.any { it.slugs[dev.visualpakku.core.model.Platform.MODRINTH] == "iris" })

        // what used to happen: Pakku asks CurseForge too and fails without a key
        val before = dev.visualpakku.core.pakku.PakkuProjectInstaller().planAddition(PackId.of(Fixtures.copyOf("demo").also {
            val l = it.resolve("pakku-lock.json").toFile(); l.writeText(l.readText().replace("\"target\": \"modrinth\"", "\"target\": \"multiplatform\""))
        }), hit, dev.visualpakku.core.model.ProjectKind.MOD)
        println("with CurseForge but no key: $before")
    }
}
