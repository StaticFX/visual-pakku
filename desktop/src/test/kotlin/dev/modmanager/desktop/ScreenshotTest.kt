package dev.modmanager.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.modmanager.core.Outcome
import dev.modmanager.core.ProjectInstaller
import dev.modmanager.core.ProjectSearch
import dev.modmanager.core.model.AdditionPlan
import dev.modmanager.core.model.Category
import dev.modmanager.core.model.PlannedProject
import dev.modmanager.core.model.SearchHit
import dev.modmanager.core.model.SearchPage
import dev.modmanager.core.model.SearchQuery
import dev.modmanager.desktop.state.AdditionState
import dev.modmanager.desktop.state.AppEvents
import dev.modmanager.desktop.state.Operations
import dev.modmanager.desktop.state.SearchResults
import dev.modmanager.desktop.state.SearchViewModel
import dev.modmanager.core.catalog.LoaderKind
import dev.modmanager.core.catalog.McVersion
import dev.modmanager.core.catalog.VersionCatalog
import dev.modmanager.core.model.AvailableUpdate
import dev.modmanager.core.model.PackDetails
import dev.modmanager.core.model.PackId
import dev.modmanager.core.model.Platform
import dev.modmanager.core.model.ProjectKind
import dev.modmanager.core.model.Side
import dev.modmanager.core.pakku.PakkuPackEditor
import dev.modmanager.core.pakku.PakkuPackRepository
import dev.modmanager.core.plan.RemovalPlanner
import dev.modmanager.desktop.state.NewPackViewModel
import dev.modmanager.desktop.state.PackListItem
import dev.modmanager.desktop.state.PackListState
import dev.modmanager.desktop.state.PackState
import dev.modmanager.desktop.state.Remote
import dev.modmanager.desktop.state.UpdatesState
import dev.modmanager.desktop.theme.ModManagerTheme
import dev.modmanager.desktop.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/** Renders screens offscreen with real pack data, so the UI can be reviewed without a display. */
class ScreenshotTest {
    private val repo = PakkuPackRepository()
    private val noActions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, ProjectActions({ _, _ -> }, {}, {}))
    private val network = System.getenv("NETWORK_TESTS") == "1"
    private val metadata = if (network) dev.modmanager.core.meta.ModrinthMetadataService(Files.createTempDirectory("meta")) else null

    private fun load(dir: Path): PackDetails = runBlocking { (repo.loadDetails(PackId.of(dir)) as Outcome.Ok).value }

    /** Demo pack copy with one local file added, so local entries show up too. */
    private fun demoWithLocalFile(): PackDetails {
        val dir = Files.createTempDirectory("demo")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val jar = Files.createTempFile("cf-exclusive-mod-2.1", ".jar")
        runBlocking { PakkuPackEditor(repo).addLocalFile(PackId.of(dir), jar, ProjectKind.MOD, Side.BOTH) }
        return load(dir)
    }

    @Test
    fun `main screen with updates and local file`() {
        val details = demoWithLocalFile()
        val sodium = details.projects.first { it.slugs[Platform.MODRINTH] == "sodium" }
        val updates = UpdatesState.Checked(mapOf(sodium.id to AvailableUpdate(sodium.id, sodium.name, sodium.fileName, "sodium-fabric-0.9.0+mc1.21.1.jar")))
        val meta = metadata?.let { m -> runBlocking { m.metadata(details.projects) } }.orEmpty()
        render("main.png", details) { PackScreen(PackState.Success(details), updates, emptySet(), noActions, meta) }
        // only the interesting cards: updated, local, server-only
        val subset = details.copy(projects = details.projects.filter { it.isLocal || it.id == sodium.id || it.side == Side.SERVER })
        render("cards.png", subset) { PackScreen(PackState.Success(subset), updates, emptySet(), noActions, meta) }
    }

    @Test
    fun `multiplatform edge cases`() {
        val details = load(Path.of(System.getProperty("coreFixturesDir"), "multiplatform"))
        render("multiplatform.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions) }
    }

    @Test
    fun `removal dialog`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val modMenu = details.projects.first { it.slugs[Platform.MODRINTH] == "modmenu" }
        val plan = RemovalPlanner.plan(details, modMenu.id)!!
        render("removal.png", details) {
            Box { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions); RemovalDialog(plan, {}, {}) }
        }
    }

    @Test
    fun `new pack dialog`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val catalog = object : VersionCatalog {
            override suspend fun minecraftVersions() = Outcome.Ok(listOf(McVersion("26.4-pre-2", false), McVersion("26.3", true), McVersion("1.21.1", true)))
            override suspend fun loaderVersions(loader: LoaderKind, mcVersion: String) = Outcome.Ok(listOf("0.20.1", "0.20.0"))
        }
        val vm = NewPackViewModel(catalog, PakkuPackEditor(repo), Path.of("/Users/me/ModManager"), hasCurseForgeKey = false) {}
        vm.setName("Create Abenteuer")
        runBlocking { withTimeout(5_000) { while (vm.form.value.loaderVersions !is Remote.Ready) delay(20) } }
        render("new-pack.png", details) {
            Box { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions); NewPackDialog(vm, null) {} }
        }
        vm.dispose()
    }

    @Test
    fun `search screen and addition preview`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val hits = listOf(
            SearchHit("YL57xq9U", "Iris Shaders", "A modern shader pack loader for Minecraft intended to be compatible with existing OptiFine shader packs", "coderbot", "https://cdn.modrinth.com/data/YL57xq9U/icon.png", 98_000_000, mapOf(Platform.MODRINTH to "iris"), Side.CLIENT, listOf("decoration", "optimization")),
            SearchHit("AANobbMI", "Sodium", "The fastest and most compatible rendering optimization mod for Minecraft", "jellysquid3", "https://cdn.modrinth.com/data/AANobbMI/icon.png", 120_000_000, mapOf(Platform.MODRINTH to "sodium"), Side.CLIENT, listOf("optimization")),
            SearchHit("cf:1", "CF Only Mod", "Only on CurseForge", "someone", null, 12_000, mapOf(Platform.CURSEFORGE to "cf-only"), null, listOf("utility")),
        )
        val search = object : ProjectSearch {
            override suspend fun search(query: SearchQuery, platforms: Set<Platform>) = Outcome.Ok(SearchPage(hits, 3))
            override suspend fun categories(kind: ProjectKind) = Outcome.Ok(listOf(Category("optimization", kind)))
        }
        val plan = AdditionPlan(
            "t", PlannedProject("Mod Menu", "modmenu-11.0.5.jar", Side.CLIENT, setOf(Platform.MODRINTH)),
            listOf(PlannedProject("Text Placeholder API", "placeholder-api-2.4.2+1.21.jar", Side.BOTH, setOf(Platform.MODRINTH))),
            listOf("Fabric API"), emptyList(), false,
        )
        val installer = object : ProjectInstaller {
            override suspend fun planAddition(pack: PackId, hit: SearchHit, kind: ProjectKind) = Outcome.Ok(plan)
            override suspend fun applyAddition(pack: PackId, token: String) = Outcome.Ok(1)
            override fun discard(token: String) {}
        }
        val vm = SearchViewModel(details, search, installer, false, AppEvents(), Operations()) {}
        runBlocking { withTimeout(5_000) { while (vm.results.value !is SearchResults.Ready) delay(20) } }
        render("search.png", details) { SearchScreen(vm) {} }
        vm.requestAdd(hits[0])
        runBlocking { withTimeout(5_000) { while (vm.addition.value !is AdditionState.Preview) delay(20) } }
        render("addition.png", details) { SearchScreen(vm) {} }
        vm.dispose()
    }

    @Test
    fun `sync instance picker, review and export`() {
        val details = demoWithLocalFile()
        val home = Files.createTempDirectory("home")
        fun write(rel: String, text: String) = home.resolve(rel).also { it.parent.toFile().mkdirs(); it.toFile().writeText(text) }
        write("Library/Application Support/PrismLauncher/instances/Demo/instance.cfg", "name=Demo Pack (Prism)")
        write("Library/Application Support/PrismLauncher/instances/Demo/mmc-pack.json",
            "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.21.1\"},{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"0.16.14\"}]}")
        write("Library/Application Support/PrismLauncher/instances/Demo/minecraft/mods/my-own-mod.jar", "x")
        write("Library/Application Support/PrismLauncher/instances/Old/instance.cfg", "name=Create 1.20")
        write("Library/Application Support/PrismLauncher/instances/Old/mmc-pack.json",
            "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.20.1\"},{\"uid\":\"net.neoforged\",\"version\":\"20.1\"}]}")
        write("Documents/curseforge/minecraft/Instances/Willy/minecraftinstance.json", "{\"name\":\"Willy Brandtmeister\",\"gameVersion\":\"1.21.1\",\"baseModLoader\":{\"name\":\"neoforge-21.1.172\"}}")
        home.resolve("Library/Application Support/ModrinthApp/profiles/Fabulously Optimized").toFile().mkdirs()

        val discovery = dev.modmanager.core.instances.InstanceDiscovery("Mac OS X", home) { null }
        val settings = dev.modmanager.core.config.SettingsStore(Files.createTempDirectory("settings"))
        val vm = dev.modmanager.desktop.state.SyncViewModel(details.summary, discovery, dev.modmanager.core.sync.InstanceSyncer(), settings, Operations())
        runBlocking { withTimeout(5_000) { while (vm.step.value !is dev.modmanager.desktop.state.SyncStep.ChooseInstance) delay(20) } }
        render("sync-pick.png", details) { SyncScreen(vm, null, {}, {}) }

        val prism = (vm.step.value as dev.modmanager.desktop.state.SyncStep.ChooseInstance).instances.first { it.name.startsWith("Demo") }
        vm.select(prism)
        runBlocking { withTimeout(10_000) { while (vm.step.value !is dev.modmanager.desktop.state.SyncStep.Review) delay(20) } }
        render("sync-review.png", details) { SyncScreen(vm, null, {}, {}) }
        vm.dispose()

        val exportVm = dev.modmanager.desktop.state.ExportViewModel(details.summary, dev.modmanager.core.export.PackExporter(), settings, Operations())
        val withExport = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, ProjectActions({ _, _ -> }, {}, {}),
            exportTab = { ExportPanel(exportVm, null) {} })
        render("export.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withExport, initialTab = "EXPORT") }
        exportVm.dispose()
    }

    @Test
    fun `welcome and import wizard`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        render("welcome.png", details) { PackScreen(PackState.NoSelection, UpdatesState.NotChecked, emptySet(), noActions) }

        val importer = dev.modmanager.core.importing.PakkuImporter { false }
        val vm = dev.modmanager.desktop.state.ImportViewModel(importer, dev.modmanager.core.instances.InstanceDiscovery(), Path.of("/Users/me/ModManager"), false, Operations()) {}
        render("import-source.png", details) { ImportScreen(vm, null, {}, {}) }

        if (network) {
            dev.modmanager.core.pakku.PakkuBootstrap.configure(dev.modmanager.core.config.AppConfig(null, Files.createTempDirectory("d")))
            val root = Files.createTempDirectory("prism")
            root.resolve("instance.cfg").toFile().writeText("name=Mein Survival\n")
            root.resolve("mmc-pack.json").toFile().writeText("{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.21.1\"},{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"0.16.14\"}]}")
            root.resolve("minecraft/config").toFile().mkdirs()
            root.resolve("minecraft/config/a.json").toFile().writeText("{}")
            val instance = dev.modmanager.core.instances.InstanceDiscovery().inspect(root)!!
            val syncer = dev.modmanager.core.sync.InstanceSyncer()
            runBlocking { syncer.apply((syncer.plan(details.summary, instance) as Outcome.Ok).value.token) }
            root.resolve("minecraft/mods/handmade-mod.jar").toFile().writeText("x")
            vm.analyzeInstance(instance)
            runBlocking { withTimeout(60_000) { while (vm.step.value !is dev.modmanager.desktop.state.ImportStep.Preview) delay(50) } }
            render("import-preview.png", details) { ImportScreen(vm, null, {}, {}) }
        }
        vm.dispose()
    }

    private fun render(fileName: String, details: PackDetails, content: @Composable () -> Unit) {
        val listState = PackListState.Success(listOf(PackListItem.Loaded(details.summary)))
        val scene = ImageComposeScene(width = 1320, height = 860, density = Density(1f)) {
          androidx.compose.runtime.CompositionLocalProvider(LocalMetadata provides metadata) {
            ModManagerTheme {
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) {
                        Sidebar(listState, details.summary.id, {}, {}, {}, {}, {}, {}, curseForgeEnabled = false)
                        content()
                    }
                }
            }
          }
        }
        scene.render()
        if (network) Thread.sleep(2500) // let icons download and decode
        scene.render(1_000_000_000)
        val image = scene.render(2_000_000_000)
        scene.close()
        val out = File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(fileName)
        out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        assertTrue(out.length() > 10_000)
    }
}
