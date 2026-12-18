package dev.visualpakku.desktop

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.ProjectInstaller
import dev.visualpakku.core.ProjectSearch
import dev.visualpakku.core.model.AdditionPlan
import dev.visualpakku.core.model.Category
import dev.visualpakku.core.model.PlannedProject
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.SearchPage
import dev.visualpakku.core.model.SearchQuery
import dev.visualpakku.desktop.state.AdditionState
import dev.visualpakku.desktop.state.AppEvents
import dev.visualpakku.desktop.state.Operations
import dev.visualpakku.desktop.state.SearchResults
import dev.visualpakku.desktop.state.SearchViewModel
import dev.visualpakku.core.catalog.LoaderKind
import dev.visualpakku.core.catalog.McVersion
import dev.visualpakku.core.catalog.VersionCatalog
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.plan.RemovalPlanner
import dev.visualpakku.desktop.state.NewPackViewModel
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.state.PackState
import dev.visualpakku.desktop.state.Remote
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import androidx.compose.foundation.background
import dev.visualpakku.desktop.ui.*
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
    private val noActions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}, onPin = { _, _ -> }))
    private val network = System.getenv("NETWORK_TESTS") == "1"
    private val metadata = if (network) dev.visualpakku.core.meta.ModrinthMetadataService(Files.createTempDirectory("meta")) else null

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
    fun `pack slots`() {
        val details = demoWithLocalFile()
        val flow = PackFlowState(instanceName = "Demo", launcher = dev.visualpakku.core.instances.LauncherKind.PRISM, notInGame = 6,
            instanceMc = "1.21.1", instanceLoader = "Fabric 0.16.14", tracked = true, hasRemote = true, notShared = 2,
            errors = 2, warnings = 1, updates = 1)
        val actions = PackFlowActions(onPlay = {}, onDebug = {})
        listOf("PROBLEMS" to "slot-problems.png", "PLAY" to "slot-play.png", "GIT" to "slot-share.png").forEach { (tab, file) ->
            render(file, details) {
                PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, initialTab = tab,
                    selection = PackSelection(issues = emptyList(), flow = flow, flowActions = actions))
            }
        }
        render("slot-play-unlinked.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, initialTab = "PLAY",
                selection = PackSelection(issues = emptyList(), flow = PackFlowState()))
        }
    }

    @Test
    fun `problems with fix choices`() {
        val details = demoWithLocalFile()
        val ps = details.projects
        val a = ps[0]; val b = ps[1]; val c = ps[2]
        val edge = dev.visualpakku.core.model.DependencyEdge(dev.visualpakku.core.model.DependencyType.REQUIRED, "Cloth Config", "9s6osm5g", Platform.MODRINTH, "cloth-config", null, null)
        val issues = listOf(
            dev.visualpakku.core.issues.PackIssue(dev.visualpakku.core.issues.IssueKind.DUPLICATE, dev.visualpakku.core.issues.IssueSeverity.ERROR,
                "${a.name} and ${b.name} do the same job", "Both replace the game's renderer. With both installed the game crashes on start.",
                listOf(a.id, b.id), listOf(dev.visualpakku.core.issues.IssueFix.Remove(b.id, "Keep ${a.name}"), dev.visualpakku.core.issues.IssueFix.Remove(a.id, "Keep ${b.name}"))),
            dev.visualpakku.core.issues.PackIssue(dev.visualpakku.core.issues.IssueKind.MISSING_DEPENDENCY, dev.visualpakku.core.issues.IssueSeverity.ERROR,
                "${c.name} needs Cloth Config, which isn't in the pack", "Without it, the game stops while loading mods.",
                listOf(c.id), listOf(dev.visualpakku.core.issues.IssueFix.AddDependency(edge, "Add Cloth Config"), dev.visualpakku.core.issues.IssueFix.Remove(c.id, "Remove ${c.name}"))),
            dev.visualpakku.core.issues.PackIssue(dev.visualpakku.core.issues.IssueKind.SIDE_MISMATCH, dev.visualpakku.core.issues.IssueSeverity.WARNING,
                "${b.name} only works on the client", "It's set to run on the server too, where it does nothing.",
                listOf(b.id), listOf(dev.visualpakku.core.issues.IssueFix.SetSide(b.id, Side.CLIENT, "Client only"))),
        )
        render("problems.png", details, height = 980) { IssuesScreen(details, issues, emptyMap(), {}, {}, {}, embedded = false) }
        render("problems-planned.png", details, height = 980) {
            IssuesScreen(details, issues, emptyMap(), {}, {}, {}, planned = setOf("add:9s6osm5g"))
        }
    }

    /** The UI kit on one page (kit.png): every shared component in its variants. */
    @Test
    fun `ui kit gallery`() {
        render("kit.png", demoWithLocalFile(), height = 1500) { dev.visualpakku.desktop.ui.KitGallery() }
    }

    @Test
    fun `library cards`() {
        val details = demoWithLocalFile()
        val other = load(Path.of(System.getProperty("coreFixturesDir")).resolve("multiplatform"))
        val list = PackListState.Success(listOf(
            PackListItem.Loaded(details.summary, lastOpened = System.currentTimeMillis() - 2 * 3_600_000L),
            PackListItem.Loaded(other.summary, lastOpened = System.currentTimeMillis() - 26 * 3_600_000L),
        ))
        render("library.png", details, home = true) {
            HomeScreen(list, mapOf(details.summary.id to 3), {}, {}, {},
                links = mapOf(other.summary.id to HomeLink(dev.visualpakku.core.instances.LauncherKind.PRISM, "Multi", null)),
                onPlay = {}, updateCounts = mapOf(details.summary.id to 12))
        }
    }

    @Test
    fun `main screen with updates and local file`() {
        val details = demoWithLocalFile()
        val sodium = details.projects.first { it.slugs[Platform.MODRINTH] == "sodium" }
        val updates = UpdatesState.Checked(mapOf(sodium.id to AvailableUpdate(sodium.id, sodium.name, sodium.fileName, "sodium-fabric-0.9.0+mc1.21.1.jar")))
        val meta = metadata?.let { m -> runBlocking { m.metadata(details.projects) } }.orEmpty()
        render("main.png", details) { PackScreen(PackState.Success(details), updates, emptySet(), noActions, meta) }
        run {
            // an update that breaks a mod depending on it, read from the jars
            val lith = details.projects.first { it.slugs[Platform.MODRINTH] == "lithium" }
            val ups = UpdatesState.Checked(mapOf(
                sodium.id to AvailableUpdate(sodium.id, sodium.name, sodium.fileName, "sodium-fabric-0.9.0+mc1.21.1.jar"),
                lith.id to AvailableUpdate(lith.id, lith.name, lith.fileName, "lithium-fabric-0.16.0+mc1.21.1.jar"),
            ))
            fun m(p: String, name: String, id: String, v: String, vararg deps: Pair<String, String>) = dev.visualpakku.core.compat.PackMod(p, name, listOf(
                dev.visualpakku.core.compat.ModInfo(id, v, deps.map { (d, r) -> dev.visualpakku.core.compat.ModDependency(d, listOf(r), dev.visualpakku.core.compat.RangeSyntax.FABRIC, true) })))
            val report = dev.visualpakku.core.compat.CompatReport(
                listOf(m(sodium.id, "Sodium", "sodium", "0.8.14"), m("iris", "Iris Shaders", "iris", "1.8.12", "sodium" to "~0.8"), m(lith.id, "Lithium", "lithium", "0.15.4")),
                mapOf(sodium.id to m(sodium.id, "Sodium", "sodium", "0.9.0"), lith.id to m(lith.id, "Lithium", "lithium", "0.16.0")),
            )
            val compat = dev.visualpakku.desktop.state.CompatState.Ready(report)
            render("update-conflict-row.png", details) {
                androidx.compose.runtime.CompositionLocalProvider(dev.visualpakku.desktop.ui.LocalCompat provides compat) {
                    PackScreen(PackState.Success(details), ups, emptySet(), noActions, meta)
                }
            }
            val ids = ups.available.keys
            // Aeronautics-style: the update of one needs the other's update
            val pair = dev.visualpakku.core.compat.CompatReport(
                listOf(m(sodium.id, "Sodium", "sodium", "0.8.14"), m("iris", "Iris Shaders", "iris", "1.8.12", "sodium" to "~0.8"),
                    m(lith.id, "Lithium", "lithium", "0.15.4"), m("p-ext", "Lithium Extras", "lithext", "1.0", "lithium" to "<0.16")),
                mapOf(sodium.id to m(sodium.id, "Sodium", "sodium", "0.9.0"), lith.id to m(lith.id, "Lithium", "lithium", "0.16.0"),
                    "iris" to m("iris", "Iris Shaders", "iris", "1.9.0", "sodium" to "~0.9")),
            )
            val withIris = UpdatesState.Checked(ups.available + ("iris" to AvailableUpdate("iris", "Iris Shaders", "iris-1.8.12.jar", "iris-1.9.0.jar")) +
                ("ferrite" to AvailableUpdate("ferrite", "FerriteCore", "ferritecore-7.0.0.jar", "ferritecore-7.0.2.jar")) +
                ("jei" to AvailableUpdate("jei", "Just Enough Items", "jei-19.21.0.jar", "jei-19.22.1.jar")))
            render("update-manager.png", details, height = 900) {
                dev.visualpakku.desktop.ui.UpdatesScreen(details, withIris, meta, emptySet(), {}, {}, { _, _ -> }, {}, initial = null,
                    compat = dev.visualpakku.desktop.state.CompatState.Ready(pair))
            }
            render("update-manager-checking.png", details) {
                dev.visualpakku.desktop.ui.UpdatesScreen(details, ups, meta, emptySet(), {}, {}, { _, _ -> }, {}, initial = ids,
                    compat = dev.visualpakku.desktop.state.CompatState.Checking(120, 340))
            }
        }
        // only the interesting cards: updated, local, server-only
        val subset = details.copy(projects = details.projects.filter { it.isLocal || it.id == sodium.id || it.side == Side.SERVER })
        render("cards.png", subset) { PackScreen(PackState.Success(subset), updates, emptySet(), noActions, meta) }

        // filters + sort by date (dates as they'd come from git history) + a custom pack icon
        val now = System.currentTimeMillis() / 1000
        val dates = details.projects.mapIndexed { i, p -> p.id to now - i * 86_400L * 9 }.toMap()
        val icon = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            val g = createGraphics(); g.color = java.awt.Color(0x5FD8DA); g.fillRect(0, 0, 16, 16); g.color = java.awt.Color(0x1B1B20); g.fillRect(4, 4, 8, 8); g.dispose()
        }
        val iconFile = Files.createTempFile("icon", ".png").also { javax.imageio.ImageIO.write(icon, "png", it.toFile()) }
        val packCopy = Files.createTempDirectory("iconpack")
        dev.visualpakku.core.library.PackIcon.set(packCopy, iconFile)
        val withIcon = details.copy(summary = details.summary.copy(id = dev.visualpakku.core.model.PackId(packCopy.toString())))
        render("filters.png", withIcon) {
            PackScreen(PackState.Success(withIcon), updates, emptySet(), noActions, meta,
                selection = PackSelection(addedDates = dates),
                initialFilter = dev.visualpakku.core.listing.ProjectFilter(
                    origins = setOf(dev.visualpakku.core.model.Origin.MODRINTH),
                    states = setOf(dev.visualpakku.core.listing.ProjectState.CLIENT_ONLY, dev.visualpakku.core.listing.ProjectState.UPDATE_AVAILABLE),
                    sort = dev.visualpakku.core.listing.ProjectSort.ADDED_NEWEST))
        }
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
        fun id(slug: String) = details.projects.first { it.slugs[Platform.MODRINTH] == slug }.id
        // Mod Menu needs Placeholder API (which needs the Kotlin language adapter) and Fabric API, which others need too
        val links = mapOf(modMenu.id to setOf(id("placeholder-api"), id("fabric-api")), id("placeholder-api") to setOf(id("fabric-language-kotlin")),
            id("sodium") to setOf(id("fabric-api")))
        val plan = RemovalPlanner.plan(details, modMenu.id, links)!!
        render("removal.png", details) {
            Box { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions); RemovalDialog(plan, {}, {}) }
        }
    }

    @Test
    fun `change version dialog`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val sodium = details.projects.first { it.slugs[Platform.MODRINTH] == "sodium" }
        val choice = dev.visualpakku.desktop.state.VersionChoice(sodium)
        fun v(name: String, type: String = "release", current: Boolean = false, date: String) =
            dev.visualpakku.core.model.ModVersion(mapOf("modrinth" to name), name, type, date, null, null, current)
        choice.versions = listOf(v("sodium-neoforge-0.8.14-beta.3+mc1.21.1.jar", "beta", current = true, date = "2026-11-30"),
            v("sodium-neoforge-0.8.14-beta.2+mc1.21.1.jar", "beta", date = "2026-11-12"), v("sodium-neoforge-0.8.13+mc1.21.1.jar", date = "2026-10-02"),
            v("sodium-neoforge-0.8.12+mc1.21.1.jar", date = "2026-08-20"))
        val clash = dev.visualpakku.core.compat.CompatIssue(dev.visualpakku.core.compat.CompatIssue.Kind.INCOMPATIBLE, sodium.id, "Sodium", "0.8.14", "veil", "[0,)",
            "sable", "Sable", "4.3.2", emptySet(), insideProvider = true)
        choice.fits[choice.versions!![0].fileName] = dev.visualpakku.core.compat.VersionFit(emptyList(), listOf(clash))
        choice.fits[choice.versions!![1].fileName] = dev.visualpakku.core.compat.VersionFit(listOf(clash), emptyList())
        choice.fits[choice.versions!![2].fileName] = dev.visualpakku.core.compat.VersionFit(listOf(clash), emptyList())
        render("change-version.png", details) {
            Box { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions); dev.visualpakku.desktop.ui.ChooseVersionDialog(choice, {}, {}) }
        }
    }

    @Test
    fun `new pack dialog`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val catalog = object : VersionCatalog {
            override suspend fun minecraftVersions() = Outcome.Ok(listOf(McVersion("26.4-pre-2", false), McVersion("26.3", true), McVersion("1.21.1", true)))
            override suspend fun loaderVersions(loader: LoaderKind, mcVersion: String) = Outcome.Ok(listOf("0.20.1", "0.20.0"))
        }
        val vm = NewPackViewModel(catalog, PakkuPackEditor(repo), Path.of("/Users/me/Visual Pakku"), hasCurseForgeKey = false) {}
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
        val vm = SearchViewModel(details, search, installer, false, AppEvents(), Operations(), onAdded = {})
        runBlocking { withTimeout(5_000) { while (vm.results.value !is SearchResults.Ready) delay(20) } }
        render("search.png", details) { SearchScreen(vm, onClose = {}, inCart = { it.name == "Iris Shaders" }) }
        vm.setHideInstalled(false)
        render("search-show-installed.png", details) { SearchScreen(vm, onClose = {}, inCart = { it.name == "Iris Shaders" }) }
        vm.setHideInstalled(true)
        if (network) renderFrames("search-mod-page", listOf(4000)) {
            ModrinthPageModal("iris", "Iris Shaders", action = { BlockButton(onClick = {}) { IconLabel(dev.visualpakku.desktop.theme.Icons.Plus, "Add") } }, onClose = {})
        }
        vm.requestAdd(hits[0])
        runBlocking { withTimeout(5_000) { while (vm.addition.value !is AdditionState.Preview) delay(20) } }
        render("addition.png", details) { SearchScreen(vm, onClose = {}) }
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

        val discovery = dev.visualpakku.core.instances.InstanceDiscovery("Mac OS X", home) { null }
        val settings = dev.visualpakku.core.config.SettingsStore(Files.createTempDirectory("settings"))
        val vm = dev.visualpakku.desktop.state.SyncViewModel(details.summary, discovery, dev.visualpakku.core.sync.InstanceSyncer(), settings, Operations())
        runBlocking { withTimeout(5_000) { while (vm.step.value !is dev.visualpakku.desktop.state.SyncStep.ChooseInstance) delay(20) } }
        // pretend Prism is installed and running
        val apps = Files.createTempDirectory("apps")
        apps.resolve("Prism Launcher.app/Contents/MacOS").toFile().mkdirs(); apps.resolve("Prism Launcher.app/Contents/MacOS/prismlauncher").toFile().writeText("")
        val fakeLaunchers = dev.visualpakku.core.launchers.LauncherControl("Mac OS X", home, { null },
            { listOf(dev.visualpakku.core.launchers.LauncherControl.ProcessView("$apps/Prism Launcher.app/Contents/MacOS/prismlauncher", emptyList())) }, {}, listOf(apps))
        val exportVmPick = dev.visualpakku.desktop.state.SyncViewModel(details.summary, discovery, dev.visualpakku.core.sync.InstanceSyncer(), dev.visualpakku.core.config.SettingsStore(Files.createTempDirectory("s2")), Operations(),
            launchers = fakeLaunchers)
        runBlocking { withTimeout(5_000) { while (exportVmPick.step.value !is dev.visualpakku.desktop.state.SyncStep.ChooseInstance) delay(20) } }
        render("export-pick.png", details) { androidx.compose.runtime.CompositionLocalProvider(LocalLaunchers provides fakeLaunchers) { SyncScreen(exportVmPick, null, {}, {}) } }
        exportVmPick.dispose()
        render("sync-pick.png", details) { androidx.compose.runtime.CompositionLocalProvider(LocalLaunchers provides fakeLaunchers) { SyncScreen(vm, null, {}, {}) } }

        val prism = (vm.step.value as dev.visualpakku.desktop.state.SyncStep.ChooseInstance).instances.first { it.name.startsWith("Demo") }
        vm.select(prism)
        runBlocking { withTimeout(10_000) { while (vm.step.value !is dev.visualpakku.desktop.state.SyncStep.Review) delay(20) } }
        render("sync-review.png", details) { androidx.compose.runtime.CompositionLocalProvider(LocalLaunchers provides fakeLaunchers) { SyncScreen(vm, null, {}, {}) } }
        vm.dispose()

        // A pack with a CurseForge file whose author blocks third-party downloads.
        val mp = load(Path.of(System.getProperty("coreFixturesDir"), "multiplatform"))
        val mpVm = dev.visualpakku.desktop.state.SyncViewModel(mp.summary, discovery,
            dev.visualpakku.core.sync.InstanceSyncer(dev.visualpakku.core.curseforge.ManualDownloads(Files.createTempDirectory("cfdl"))), settings, Operations())
        runBlocking { withTimeout(5_000) { while (mpVm.step.value !is dev.visualpakku.desktop.state.SyncStep.ChooseInstance) delay(20) } }
        mpVm.select(prism)
        runBlocking { withTimeout(10_000) { while (mpVm.step.value !is dev.visualpakku.desktop.state.SyncStep.Review) delay(20) } }
        render("sync-blocked.png", mp) { SyncScreen(mpVm, null, {}, {}) }
        mpVm.dispose()

        val exportVm = dev.visualpakku.desktop.state.ExportViewModel(details.summary, dev.visualpakku.core.export.PackExporter(), settings, Operations())
        val withExport = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}),
            exportTab = { ExportPanel(exportVm, null) {} })
        // "Find on external sources" for a local file: candidates by name, each with Link per missing platform
        val local = details.projects.first { it.isLocal }
        render("find-sources.png", details) {
            FindSourcesDialog(local, details, found = null, onLinkFound = {},
                search = { SourceSearch(listOf(
                    dev.visualpakku.core.model.SearchHit("a", "CF Exclusive Mod", "", "someone", null, 1200, mapOf(Platform.MODRINTH to "cf-exclusive", Platform.CURSEFORGE to "cf-exclusive"), null, emptyList()),
                    dev.visualpakku.core.model.SearchHit("b", "Exclusive Mods Pack", "", "other", null, 80, mapOf(Platform.MODRINTH to "exclusive-pack"), null, emptyList()),
                ), identity = "CF Exclusive (cf_exclusive)") },
                onLink = { _, _ -> null }, hasCurseForgeKey = false, onBrowseCurseForge = {}, onLinkByHand = {}, onClose = {})
        }
        render("sources-review.png", details) {
            SourcesReviewDialog(listOf(
                dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform("a", "Example Bearings", "l1", "examplebearings-1.2.6.jar", setOf(Platform.CURSEFORGE)),
                dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform("b", "Example Performance Mod", "l2", "exampleperf-2.0-neoforge-1.21.1.jar", setOf(Platform.CURSEFORGE), blocked = true),
                dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform("c", "Sodium", "l3", "sodium-old.jar", setOf(Platform.MODRINTH), byName = true),
                dev.visualpakku.core.resync.ResyncFinding.AlsoOnPlatform("d", "Iris Shaders", "p1", Platform.CURSEFORGE, "Iris Shaders"),
            ), pageOf = { "https://modrinth.com" }, onLink = {}, onClose = {})
        }
        // an upload with files whose own information doesn't allow sharing: public (blocked), private (confirm)
        val notShareable = listOf(
            dev.visualpakku.core.share.SharedFile(".pakku/overrides/mods/examplemod-1.0.jar", "a", dev.visualpakku.core.share.Sharing.NotShareable("All Rights Reserved")),
            dev.visualpakku.core.share.SharedFile(".pakku/overrides/mods/exampleassets-2.3.jar", "b", dev.visualpakku.core.share.Sharing.NotShareable(null)),
            dev.visualpakku.core.share.SharedFile(".pakku/overrides/mods/examplebridge-0.4.jar", "c", dev.visualpakku.core.share.Sharing.NotShareable("MIT (code), All Rights Reserved (assets)")),
        )
        listOf(dev.visualpakku.core.share.UploadDecision.BLOCK to dev.visualpakku.core.share.Visibility.PUBLIC,
            dev.visualpakku.core.share.UploadDecision.ASK to dev.visualpakku.core.share.Visibility.PRIVATE).forEach { (decision, vis) ->
            render("upload-${decision.name.lowercase()}.png", details) {
                UploadCheckDialog(dev.visualpakku.core.share.UploadGuard.Request(java.nio.file.Path.of("/tmp/pack"), "https://github.com/example/demo-pack.git",
                    dev.visualpakku.core.share.RepoVisibility(vis), decision, notShareable)) {}
            }
        }
        render("export.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withExport, initialTab = "EXPORT") }
        exportVm.preview(dev.visualpakku.desktop.state.ExportState.Running(dev.visualpakku.core.export.ExportFormat.SERVER_PACK,
            dev.visualpakku.core.export.ExportProgress(dev.visualpakku.core.export.ExportProgress.Phase.DOWNLOADING, 12, 31, "sodium-fabric-0.8.14+mc1.21.1.jar")))
        render("export-running.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withExport, initialTab = "EXPORT") }
        exportVm.dispose()
    }

    @Test
    fun `welcome and import wizard`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        render("welcome.png", details) { PackScreen(PackState.NoSelection, UpdatesState.NotChecked, emptySet(), noActions) }

        val importer = dev.visualpakku.core.importing.PakkuImporter { false }
        val vm = dev.visualpakku.desktop.state.ImportViewModel(importer, discovery = dev.visualpakku.core.instances.InstanceDiscovery(), defaultParentDir = Path.of("/Users/me/Visual Pakku"), hasCurseForgeKey = false, operations = Operations()) {}
        render("import-source.png", details) { ImportScreen(vm, null, {}, {}) }

        if (network) {
            dev.visualpakku.core.pakku.PakkuBootstrap.configure(dev.visualpakku.core.config.AppConfig(null, Files.createTempDirectory("d")))
            val root = Files.createTempDirectory("prism")
            root.resolve("instance.cfg").toFile().writeText("name=Mein Survival\n")
            root.resolve("mmc-pack.json").toFile().writeText("{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.21.1\"},{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"0.16.14\"}]}")
            root.resolve("minecraft/config").toFile().mkdirs()
            root.resolve("minecraft/config/a.json").toFile().writeText("{}")
            val instance = dev.visualpakku.core.instances.InstanceDiscovery().inspect(root)!!
            val syncer = dev.visualpakku.core.sync.InstanceSyncer()
            runBlocking { syncer.apply((syncer.plan(details.summary, instance) as Outcome.Ok).value.token) }
            root.resolve("minecraft/mods/handmade-mod.jar").toFile().writeText("x")
            vm.analyzeInstance(instance)
            runBlocking { withTimeout(60_000) { while (vm.step.value !is dev.visualpakku.desktop.state.ImportStep.Preview) delay(50) } }
            render("import-preview.png", details) { ImportScreen(vm, null, {}, {}) }
        }
        vm.dispose()
    }

    @Test
    fun `dependency graph and detail panel`() {
        if (!network) return
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val (meta, graph) = runBlocking { metadata!!.metadata(details.projects) to metadata.dependencies(details.projects) }
        val modMenu = details.projects.first { it.name == "Mod Menu" }
        println("graph: " + details.projects.joinToString { p -> p.name + "=" + graph.of(p.id).map { it.name + ":" + it.type + ":" + (it.installedEntryId != null) } })
        render("graph.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, meta, initialTab = "GRAPH",
                selection = PackSelection(graph, selected = null))
        }
        render("detail.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, meta,
                selection = PackSelection(graph, selected = modMenu.id))
        }

        // Staging a side change that breaks a dependency shows up immediately.
        val (from, edge) = details.projects.firstNotNullOf { p ->
            graph.of(p.id).firstOrNull { it.type == dev.visualpakku.core.model.DependencyType.REQUIRED && it.installedEntryId != null && (p.side ?: Side.BOTH) == Side.BOTH }?.let { p to it }
        }
        val dep = details.projectById(edge.installedEntryId!!)!!
        val delta = dev.visualpakku.core.issues.PendingPreview.delta(details, graph, mapOf(dep.id to Side.CLIENT), emptySet())
        println("delta: ${from.name} -> ${dep.name}: " + delta.introduced.map { it.title })
        kotlin.test.assertTrue(delta.introduced.isNotEmpty())
        val pending = dev.visualpakku.desktop.state.Pending(sides = mapOf(dep.id to Side.CLIENT), problemIds = delta.introduced.flatMap { it.entryIds }.toSet())
        render("pending-problem.png", details, changesCount = 1) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, meta,
                selection = PackSelection(graph, pending = pending, pendingIssues = delta))
        }
        render("cart-problem.png", details, changesCount = 1) {
            ChangesScreen(details, listOf(dev.visualpakku.core.changes.Change.SetSide(dep.id, dep.name, Side.CLIENT)),
                dev.visualpakku.desktop.state.ReviewState.Closed, true, {}, {}, {}, {}, {}, {}, {}, {}, {}, issueDelta = delta)
        }
    }

    @Test
    fun `git tab with changes`() {
        val packDir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(packDir.toFile())
        val remote = Files.createTempDirectory("remote.git")
        org.eclipse.jgit.api.Git.init().setBare(true).setDirectory(remote.toFile()).setInitialBranch("main").call().close()
        val git = dev.visualpakku.core.git.PackGit()
        val me = dev.visualpakku.core.git.PackGit.Identity("devin", "x@users.noreply.github.com")
        runBlocking {
            git.initAndPush(packDir, remote.toUri().toString(), "t", me)
            // show a GitHub remote (the real push went to the local bare repo)
            org.eclipse.jgit.api.Git.open(packDir.toFile()).use { g ->
                g.repository.config.apply { setString("remote", "origin", "url", "https://github.com/devin/demo-pack.git"); save() }
            }
            packDir.resolve("pakku.json").toFile().appendText("\n")
            git.commit(packDir, "Sodium aktualisiert", me)
            git.createBranch(packDir, "shader-test"); git.checkout(packDir, "main")
            packDir.resolve("config").toFile().mkdirs(); packDir.resolve("config/sodium-options.json").toFile().writeText("{}")
        }
        val details = load(packDir)
        val settings = dev.visualpakku.core.config.SettingsStore(Files.createTempDirectory("s"))
        runBlocking { settings.write(dev.visualpakku.core.config.Settings(githubToken = "t", githubLogin = "devin", githubUserId = 1)) }
        val account = dev.visualpakku.desktop.state.GitHubAccount(settings, dev.visualpakku.core.git.GitHubClient { null }, AppEvents())
        val vm = dev.visualpakku.desktop.state.GitViewModel(details.summary, git, account, AppEvents(), Operations()) {}
        runBlocking { withTimeout(5_000) { while (vm.state.value !is dev.visualpakku.desktop.state.GitState.Ready) delay(20) } }
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}),
            gitTab = { GitPanel(vm, account.session.value, onLogin = {}) })
        render("git.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions, initialTab = "GIT") }
        render("save-wizard.png", details) {
            SaveVersionScreen(vm, details.summary.name, canUpload = true, instanceName = "Willy Brandtmeister",
                launcher = dev.visualpakku.core.instances.LauncherKind.PRISM, instanceNeeds = 3, onSync = {}, onOpenHistory = {}, onClose = {})
        }
        vm.dispose()

        // an unversioned pack: connect to a new, own or someone else's repo
        val plainDir = Files.createTempDirectory("plain").resolve("demo-pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(plainDir.toFile())
        val plain = load(plainDir)
        val vm2 = dev.visualpakku.desktop.state.GitViewModel(plain.summary, git, account, AppEvents(), Operations()) {}
        runBlocking { withTimeout(5_000) { while (vm2.state.value !is dev.visualpakku.desktop.state.GitState.Ready) delay(20) } }
        val actions2 = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}),
            gitTab = { GitPanel(vm2, account.session.value, onLogin = {}) })
        render("git-connect.png", plain) { PackScreen(PackState.Success(plain), UpdatesState.NotChecked, emptySet(), actions2, initialTab = "GIT") }
        // another server by its address: HTTPS asks for a token, SSH uses the installed git
        render("git-other-server.png", plain) {
            PackScreen(PackState.Success(plain), UpdatesState.NotChecked, emptySet(), actions2, initialTab = "GIT")
            OtherRemoteDialog(vm2, current = null) {}
        }
        val friend = dev.visualpakku.core.git.GitHubRepo("friend/our-pack", "https://github.com/friend/our-pack.git", "https://github.com/friend/our-pack", true, null)
        val friendsPack = dev.visualpakku.core.git.RemotePack(false, "main", "Our Pack", theirMods = 52, myMods = 57, same = 49,
            onlyTheirs = listOf("Iris Shaders", "Zoomify", "Mod Menu"),
            onlyMine = listOf("Create", "Create: Steam 'n' Rails", "Farmer's Delight", "JEI", "Jade", "Xaero's Minimap", "Xaero's World Map", "Waystones"))
        render("git-link-choice.png", plain) {
            PackScreen(PackState.Success(plain), UpdatesState.NotChecked, emptySet(), actions2, initialTab = "GIT")
            LinkChoice(dev.visualpakku.desktop.state.LinkPlan.Choose(friend, friendsPack), {}, {}, {})
        }
        render("git-link-choice-readonly.png", plain) {
            LinkChoice(dev.visualpakku.desktop.state.LinkPlan.Choose(friend.copy(canPush = false), friendsPack), {}, {}, {})
        }
        vm2.dispose(); account.dispose()
    }

    /** Renders the graph for a real pack given via SCREENSHOT_PACK (read-only), e.g. a large imported pack. */
    @Test
    fun `graph of a large real pack`() {
        val dir = System.getenv("SCREENSHOT_PACK") ?: return
        if (!network) return
        val details = load(Path.of(dir))
        val (meta, graph) = runBlocking { metadata!!.metadata(details.projects) to metadata.dependencies(details.projects) }
        render("big-overview.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, meta, initialTab = "GRAPH", selection = PackSelection(graph, selected = null))
        }
        val issues = dev.visualpakku.core.issues.PackIssues.analyze(details, graph)
        issues.forEach { println("ISSUE ${it.severity} ${it.kind}: ${it.title} | ${it.detail.take(140)}") }
        render("big-issues.png", details) { IssuesScreen(details, issues, meta, {}, {}, {}) }
        val create = details.projects.firstOrNull { it.name.equals("Create", true) } ?: details.projects.maxBy { graph.of(it.id).size }
        render("big-focus.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, meta, initialTab = "GRAPH", selection = PackSelection(graph, selected = create.id))
        }
    }

    @Test
    fun `update manager`() {
        if (!network) return
        dev.visualpakku.core.pakku.PakkuBootstrap.configure(dev.visualpakku.core.config.AppConfig(null, Files.createTempDirectory("d")))
        val dir = Files.createTempDirectory("pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val lock = dir.resolve("pakku-lock.json").toFile()
        lock.writeText(lock.readText().replace(Regex("\"sodium-fabric-[^\"]+\\.jar\""), "\"sodium-OLD.jar\"")
            .replace(Regex("\"lithium-fabric-[^\"]+\\.jar\""), "\"lithium-OLD.jar\"").replace(Regex("\"spark-[^\"]+\\.jar\""), "\"spark-OLD.jar\""))
        val id = PackId.of(dir)
        val editor = PakkuPackEditor(repo)
        val spark = load(dir).projects.first { it.name == "spark" }
        runBlocking { editor.setPinned(id, spark.id, true) }
        val details = load(dir)
        val updates = runBlocking { (editor.checkUpdates(id) as Outcome.Ok).value }
        val meta = runBlocking { metadata!!.metadata(details.projects) }
        render("updates.png", details) {
            UpdatesScreen(details, UpdatesState.Checked(updates.associateBy { it.projectId }), meta, emptySet(), {}, {}, { _, _ -> }, {})
        }
    }

    private fun render(fileName: String, details: PackDetails, home: Boolean = false, changesCount: Int = 0,
                       topBarUpdate: @Composable () -> Unit = {}, height: Int = 860, width: Int = 1320, content: @Composable () -> Unit) {
        val scale = System.getProperty("screenshotScale")?.toFloat() ?: 1f
        val scene = ImageComposeScene(width = (width * scale).toInt(), height = (height * scale).toInt(), density = Density(scale)) {
          androidx.compose.runtime.CompositionLocalProvider(LocalMetadata provides metadata) {
            VisualPakkuTheme {
                Row(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    NavRail(PackListState.Success(listOf(PackListItem.Loaded(details.summary, lastOpened = 0L))), if (home) null else details.summary.id, {}, {}, {}, account = "devin")
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f).fillMaxSize()) {
                        TopBar(if (home) null else details.summary.name, changesCount, {}, {}, {}, {}, null, update = topBarUpdate, showSettings = false)
                        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                    }
                }
            }
          }
        }
        scene.render()
        if (network) Thread.sleep(2500) // let icons download and decode
        // step the clock like a display would, so animations that start after the first layout
        // (dialogs growing in, tab indicators) finish
        var t = 0L
        while (t < 1_400) { t += 50; scene.render(t * 1_000_000) }
        // ~0.45 s into the shine sweep of the changes button
        val image = scene.render(1_450_000_000)
        scene.close()
        val out = File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(fileName)
        out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        assertTrue(out.length() > 10_000)
    }

    @Test
    fun `import wizard modpack search`() {
        if (!network) return
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val vm = dev.visualpakku.desktop.state.ImportViewModel(
            dev.visualpakku.core.importing.PakkuImporter { false }, discovery = dev.visualpakku.core.instances.InstanceDiscovery(),
            defaultParentDir = Path.of("/Users/me/Visual Pakku"), hasCurseForgeKey = false, operations = Operations(),
            search = dev.visualpakku.core.search.PlatformSearch { null },
        ) {}
        render("import-sources.png", details, home = true) { ImportScreen(vm, null, {}, {}) }
        if (System.getenv("LOCAL_DISCOVERY") == "1") {
            vm.chooseInstanceSource()
            runBlocking { withTimeout(10_000) { while ((vm.step.value as? dev.visualpakku.desktop.state.ImportStep.ChooseInstance)?.instances == null) delay(50) } }
            render("import-instances.png", details, home = true) { ImportScreen(vm, null, {}, {}) }
            vm.back()
        }
        vm.chooseModpackSearch()
        runBlocking { withTimeout(15_000) { while ((vm.step.value as? dev.visualpakku.desktop.state.ImportStep.SearchModpacks)?.hits == null) delay(50) } }
        render("import-modpacks.png", details, home = true) { ImportScreen(vm, null, {}, {}) }
        val hit = (vm.step.value as dev.visualpakku.desktop.state.ImportStep.SearchModpacks).hits!!.first()
        vm.pickModpack(hit)
        runBlocking { withTimeout(15_000) { while ((vm.step.value as? dev.visualpakku.desktop.state.ImportStep.ChooseModpackVersion)?.versions == null) delay(50) } }
        render("import-modpack-versions.png", details, home = true) { ImportScreen(vm, null, {}, {}) }

        // Back goes step by step: versions -> search (results kept) -> sources
        vm.back()
        kotlin.test.assertTrue(vm.step.value is dev.visualpakku.desktop.state.ImportStep.SearchModpacks)
        kotlin.test.assertTrue((vm.step.value as dev.visualpakku.desktop.state.ImportStep.SearchModpacks).hits!!.isNotEmpty(), "results kept")
        vm.back()
        kotlin.test.assertEquals(dev.visualpakku.desktop.state.ImportStep.ChooseSource, vm.step.value)
        kotlin.test.assertFalse(vm.canGoBack)

        // preview with icons: import a modpack version
        vm.chooseModpackSearch()
        runBlocking { withTimeout(15_000) { while ((vm.step.value as? dev.visualpakku.desktop.state.ImportStep.SearchModpacks)?.hits == null) delay(50) } }
        val fo = (vm.step.value as dev.visualpakku.desktop.state.ImportStep.SearchModpacks).hits!!.first { it.slugs.values.contains("fabulously-optimized") }
        vm.pickModpack(fo)
        runBlocking { withTimeout(15_000) { while ((vm.step.value as? dev.visualpakku.desktop.state.ImportStep.ChooseModpackVersion)?.versions == null) delay(50) } }
        val v = (vm.step.value as dev.visualpakku.desktop.state.ImportStep.ChooseModpackVersion).versions!!.first { it.releaseType == "release" && "1.21.1" in it.gameVersions }
        dev.visualpakku.core.pakku.PakkuBootstrap.configure(dev.visualpakku.core.config.AppConfig(null, Files.createTempDirectory("d")))
        vm.pickModpackVersion(fo, v)
        runBlocking { withTimeout(60_000) { while (vm.step.value !is dev.visualpakku.desktop.state.ImportStep.Preview) delay(50) } }
        val pv = (vm.step.value as dev.visualpakku.desktop.state.ImportStep.Preview).preview
        val ids = pv.recognized.mapNotNull { it.platformIds[Platform.MODRINTH] }
        val icons = runBlocking { metadata!!.projectIcons(ids) }
        println("ICONS ids=${ids.size} withIcon=${icons.values.count { it != null }}")
        runBlocking { icons.values.filterNotNull().take(20).forEach { metadata!!.icon(it) } } // warm the icon cache
        render("import-preview-modpack.png", details, home = true) { ImportScreen(vm, null, {}, {}) }
        vm.back()
        kotlin.test.assertTrue(vm.step.value is dev.visualpakku.desktop.state.ImportStep.ChooseModpackVersion, "back from preview returns to versions")
        vm.dispose()
    }

    @Test
    fun `github sign-in choices`() {
        val details = demoWithLocalFile()
        val user = dev.visualpakku.core.git.GitHubUser("StaticFX", 1, null, null)
        val found = dev.visualpakku.desktop.state.FoundAccount(dev.visualpakku.core.git.FoundLogin(dev.visualpakku.core.git.LoginSource.GH_CLI, "gho_x"), user)
        render("github-login-found.png", details, home = true) {
            HomeScreen(PackListState.Success(emptyList()), emptyMap(), {}, {}, {})
            GitHubLoginDialog(dev.visualpakku.desktop.state.LoginState.Choosing(listOf(found), browserAvailable = false), {}, {}, {})
        }
        val cfg = dev.visualpakku.core.config.AppConfig("k", Path.of("/Users/me/Library/Application Support/Visual Pakku"), dev.visualpakku.core.config.AppConfig.KeySource.PAKKU_CLI)
        // the settings screen, one frame per tab; storage measures a real folder
        val data = Files.createTempDirectory("vp-data")
        listOf("cache" to 3_400_000, "jar-cache" to 52_000_000, "mod-updates" to 24_000, "browser-downloads" to 0).forEach { (d, bytes) ->
            data.resolve(d).also { it.toFile().mkdirs() }.let { if (bytes > 0) it.resolve("x.bin").toFile().writeBytes(ByteArray(bytes)) }
        }
        val caches = listOf("cache", "jar-cache", "mod-updates", "browser-downloads").map { dev.visualpakku.desktop.ui.CacheDir(it, "What's in $it.", data.resolve(it)) }
        dev.visualpakku.desktop.ui.SettingsTab.entries.forEach { tab ->
            renderFrames("settings-${tab.name.lowercase()}", listOf(600)) {
                dev.visualpakku.desktop.ui.SettingsScreen(
                    onClose = {}, onLanguage = {}, autoModUpdates = true, onAutoModUpdates = {},
                    updateState = dev.visualpakku.desktop.state.UpdateState.UpToDate, appAutoCheck = true, onAppAutoCheck = {}, onCheckApp = {},
                    githubLogin = "StaticFX", githubSource = "GitHub CLI", onGitHubLogin = {}, onGitHubLogout = {},
                    config = cfg, currentKey = "", onSaveKey = {}, onOpenUrl = {},
                    packDir = Path.of(System.getProperty("user.home"), "Visual Pakku"), onPickPackDir = {}, dataDir = data, caches = caches, onReveal = {},
                    logsDir = data.resolve("logs"), onOpenLog = {}, onShowTour = {}, initialTab = tab,
                    keybinds = dev.visualpakku.desktop.ui.MyKeybindsUi(sampleKeys, { _, _ -> }, {}, {}, setOf("key.chat", "key.jade.config"), emptyList(), {}, false),
                )
            }
        }
        // update banner states over the home page
        val update = dev.visualpakku.core.update.AvailableUpdate("1.2.0", "Visual Pakku 1.2.0",
            "## New\n- **Check an instance**: see which files are missing\n- **Git history** with a commit graph\n- Pack templates\n\n## Fixed\n- Crash when a launcher folder is missing",
            "https://github.com/StaticFX/visual-pakku/releases/tag/v1.2.0",
            dev.visualpakku.core.update.UpdateAsset("Visual-Pakku-1.2.0-mac-arm64.dmg", "https://example.invalid", 1, null))
        listOf(
            "update-available.png" to dev.visualpakku.desktop.state.UpdateState.Available(update),
            "update-downloading.png" to dev.visualpakku.desktop.state.UpdateState.Downloading(update, 0.42f),
            "update-ready.png" to dev.visualpakku.desktop.state.UpdateState.Ready(update, Path.of("/tmp/x.dmg")),
            "update-menu.png" to dev.visualpakku.desktop.state.UpdateState.Available(update),
        ).forEach { (file, state) ->
            render(file, details, home = true, topBarUpdate = {
                dev.visualpakku.desktop.ui.UpdateChip(state, canInstall = true, {}, {}, {}, {}, {}, initiallyOpen = file == "update-menu.png")
            }) {
                HomeScreen(PackListState.Success(emptyList()), emptyMap(), {}, {}, {})
            }
        }
        render("github-login-none.png", details, home = true) {
            HomeScreen(PackListState.Success(emptyList()), emptyMap(), {}, {}, {})
            GitHubLoginDialog(dev.visualpakku.desktop.state.LoginState.Choosing(emptyList(), browserAvailable = false), {}, {}, {})
        }
    }

    @Test
    fun `curseforge only files in the import preview`() {
        val details = demoWithLocalFile()
        val files = listOf("create-big-cannons-5.9.jar", "some-cf-only-lib-1.2.jar", "rare-addon-0.3.jar").map {
            dev.visualpakku.core.curseforge.BlockedFile(it.removeSuffix(".jar"), it, "https://www.curseforge.com/projects/1", null, 1)
        }
        listOf(false, true).forEach { auto ->
            render("import-cf-only-${if (auto) "auto" else "browser"}.png", details, home = true) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(40.dp)) {
                    CurseForgeOnly(files, auto, setOf("create-big-cannons-5.9.jar"), {}, {})
                }
            }
        }
    }

    /** Full window without top bar/footer, captured at several points in time (for animations). */
    private fun renderFrames(prefix: String, timesMs: List<Long>, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width = 1320, height = 860, density = Density(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalMetadata provides metadata) { VisualPakkuTheme { content() } }
        }
        val dir = File(System.getProperty("screenshotDir")).apply { mkdirs() }
        // step the frame clock like a real display (~60 fps would be slow to render; 20 fps is plenty)
        var t = 0L
        for (target in timesMs.sorted()) {
            while (t < target) { scene.render(t * 1_000_000); t += 50 }
            val image = scene.render(target * 1_000_000)
            dir.resolve("$prefix-${target}ms.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
        scene.close()
    }

    /** Saving after applying: the XP bar fills while saving, tops up and the check pops, then the instance step. */
    @Test
    fun `save version frames`() {
        val details = demoWithLocalFile()
        val staged = dev.visualpakku.core.changes.StagedChangeset("t",
            dev.visualpakku.core.changes.ChangesetDiff(emptyList(), listOf(Triple("Version", "0.1.0", "0.2.0")), emptyList()), emptyList(), emptyList())
        val git = dev.visualpakku.core.git.GitStatus(true, "main", "https://github.com/devin/willy.git")
        val saving = dev.visualpakku.desktop.state.ReviewState.Done(staged, git, "Add EMI", committing = "Saving and uploading …")
        val state = androidx.compose.runtime.mutableStateOf(saving)
        val scene = ImageComposeScene(width = 1320, height = 860, density = Density(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalMetadata provides metadata) { VisualPakkuTheme {
                ChangesScreen(details, emptyList(), state.value, true, {}, {}, {}, {}, {}, {}, {}, {}, {},
                    instanceName = "Willy Brandtmeister", launcher = dev.visualpakku.core.instances.LauncherKind.PRISM)
            } }
        }
        val dir = File(System.getProperty("screenshotDir")).apply { mkdirs() }
        val shots = setOf(1300L, 1700L, 2000L, 2300L, 2700L, 3200L, 4200L)
        var t = 0L
        while (t <= 4200L) {
            if (t == 1500L) state.value = saving.copy(committing = null, committed = true, pushed = true)
            val image = scene.render(t * 1_000_000)
            if (t in shots) dir.resolve("save-version-${t}ms.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            t += 50
            if (t > 1500L) Thread.sleep(60) // the step change waits on a real delay
        }
        scene.close()
    }

    /**
     * The container transform from the home page to a pack, frame by frame: the "Continue" card
     * becomes the pack's header card (bounds, icon and name fly), the rest fades through. As in the
     * app, the home page waits for the pack to load, so the transition starts with it loaded.
     */
    @Test
    fun `pack morph frames`() {
        val details = demoWithLocalFile()
        val list = PackListState.Success(listOf(PackListItem.Loaded(details.summary, System.currentTimeMillis() - 60_000)))
        var screen by androidx.compose.runtime.mutableStateOf(0)
        var state by androidx.compose.runtime.mutableStateOf<PackState>(PackState.Loading(details.summary.id))
        PackMorph.fromHero = true
        val scene = ImageComposeScene(width = 1320, height = 860, density = Density(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalMetadata provides metadata) {
                VisualPakkuTheme {
                    androidx.compose.animation.SharedTransitionLayout(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                            androidx.compose.animation.AnimatedContent(screen, transitionSpec = { with(Motion) { containerFadeThrough() } }) { s ->
                                androidx.compose.runtime.CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                                    if (s == 0) HomeScreen(list, emptyMap(), {}, {}, {})
                                    else PackScreen(state, UpdatesState.NotChecked, emptySet(), noActions, loadingName = details.summary.name)
                                }
                            }
                        }
                    }
                }
            }
        }
        val dir = File(System.getProperty("screenshotDir")).apply { mkdirs() }
        var t = 0L
        fun frame(ms: Long) = scene.render(ms * 1_000_000).also { t = ms }
        while (t < 600) frame(t + 16)
        dir.resolve("morph-0-home.png").writeBytes(frame(t + 16).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        val start = t
        state = PackState.Success(details)
        screen = 1
        val shots = listOf(60L, 140L, 220L, 320L, 480L)
        while (t < start + 500) {
            val image = frame(t + 16)
            shots.firstOrNull { it in (t - start - 15)..(t - start) }?.let { ms ->
                dir.resolve("morph-${ms}ms.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        // and back: the header card returns into the home page's card
        while (t < start + 900) frame(t + 16)
        val back = t
        screen = 0
        while (t < back + 500) {
            val image = frame(t + 16)
            listOf(140L, 220L).firstOrNull { it in (t - back - 15)..(t - back) }?.let { ms ->
                dir.resolve("morph-back-${ms}ms.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        scene.close()
        assertTrue(dir.resolve("morph-480ms.png").exists())
    }

    /** A project's dialog grows out of its row in the list (the row's bounds, as a click records them). */
    @Test
    fun `dialog morph frames`() {
        val details = demoWithLocalFile()
        val sodium = details.projects.first { it.name == "Sodium" }
        var selected by androidx.compose.runtime.mutableStateOf<String?>(null)
        val scene = ImageComposeScene(width = 1320, height = 860, density = Density(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalMetadata provides metadata) {
                VisualPakkuTheme {
                    Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                        PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions,
                            selection = PackSelection(selected = selected))
                    }
                }
            }
        }
        val dir = File(System.getProperty("screenshotDir")).apply { mkdirs() }
        var t = 0L
        fun frame(ms: Long) = scene.render(ms * 1_000_000).also { t = ms }
        while (t < 600) frame(t + 16)
        // the Sodium row, where a click would have recorded it
        MorphOrigin.record(androidx.compose.ui.geometry.Rect(32f, 650f, 1288f, 700f))
        selected = sodium.id
        val start = t
        while (t < start + 500) {
            val image = frame(t + 16)
            listOf(80L, 160L, 260L, 480L).firstOrNull { it in (t - start - 15)..(t - start) }?.let { ms ->
                dir.resolve("dialog-morph-${ms}ms.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        scene.close()
        assertTrue(dir.resolve("dialog-morph-480ms.png").exists())
    }

    @Test
    fun `config editor`() {
        val dir = Files.createTempDirectory("cfg").resolve("demo-pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        dir.resolve("config").toFile().mkdirs()
        Files.writeString(dir.resolve("config/sodium-options.json"), """
            {
              // Fog off makes far chunks easier to see.
              "use_fog": true,
              // How far chunks are rendered.
              "chunk_distance": 12,
              "quality": { "weather": "DEFAULT", "leaves": "FANCY" }
            }
        """.trimIndent())
        Files.writeString(dir.resolve("config/sodium-client.toml"), """
            [client]
            	#.
            	#Show item descriptions on Shift and controls on Ctrl.
            	enableTooltips = true
            	#.
            	#Display a tooltip when looking at overstressed components.
            	enableOverstressedTooltip = true
            	#.
            	#Log a stack-trace when rendering issues happen within a moving contraption.
            	explainRenderErrors = false
            	#.
            	#Higher density means more spawned particles.
            	# Default: 0.5
            	# Range: 0.0 ~ 1.0
            	fanParticleDensity = 0.5
        """.trimIndent())
        Files.writeString(dir.resolve("config/lithium.properties"), "#Lithium settings\nmixin.ai.pathing=true\nmixin.gen=false\n")
        Files.writeString(dir.resolve("config/jei-client.toml"), """
            [appearance]
            	#Show the recipe book button.
            	showRecipeBookButton = true
            	#Max columns of the ingredient list.
            	# Default: 9
            	# Range: 4 ~ 100
            	maxColumns = 12
            	#How the list is sorted.
            	#Allowed Values: ALPHABETICAL, MOD_NAME, TAG
            	sorting = "MOD_NAME"
            [search]
            	searchAdvancedTooltips = false
            	modNamePrefix = "@"
        """.trimIndent())
        val details = load(dir)
        val sodium = details.projects.first { it.name.contains("Sodium") }
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}))
        // several frames: the files are read in the background
        renderFrames("configs", listOf(3000)) {
            // one edit already in the change list: the file is marked, the editor says so
            val jei = Files.readString(dir.resolve("config/jei-client.toml"))
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions, initialTab = "CONFIGS",
                selection = PackSelection(configChanges = mapOf("config/jei-client.toml" to jei.replace("maxColumns = 12", "maxColumns = 20"))))
        }
        kotlin.test.assertTrue(dev.visualpakku.core.configs.ConfigCatalog.list(dir, details.projects).any { it.projectId == sodium.id })
    }

    @Test
    fun `add mods from GitHub`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val project = dev.visualpakku.core.search.GitHubProject("Fallen-Breath/tweakermore", "tweakermore", "Some client-side tweaks for Minecraft",
            "Fallen-Breath", null, "https://github.com/Fallen-Breath/tweakermore", listOf(
                dev.visualpakku.core.search.GitHubRelease("v3.33.2", "TweakerMore v3.33.2", false, null,
                    listOf("1.14.4", "1.16.5", "1.20.1", "1.21.1", "1.21.4").map { dev.visualpakku.core.search.GitHubAsset("tweakermore-v3.33.2-mc$it.jar", 1_234_000) }),
                dev.visualpakku.core.search.GitHubRelease("v3.33.3-beta.1", "v3.33.3-beta.1", true, null, listOf(dev.visualpakku.core.search.GitHubAsset("tweakermore-v3.33.3-beta.1-mc26.3.jar", 1_300_000))),
            ))
        val add = GitHubAdd({ Outcome.Ok(project to null) }, { _, _ -> })
        renderFrames("add-mods-sources", listOf(500)) {
            AddModsWizard({}, {}, {}, {}, gitHub = add, mcVersion = "1.21.1", loader = "fabric")
        }
        renderFrames("add-mods-github", listOf(800)) {
            AddModsWizard({}, {}, {}, {}, gitHub = add, mcVersion = "1.21.1", loader = "fabric", gitHubInput = "https://github.com/Fallen-Breath/tweakermore")
        }
        details.toString()
    }

    @Test
    fun `loader version in settings and banner`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        fun need(p: String, name: String, r: String) = dev.visualpakku.core.compat.LoaderNeeds.of(listOf(dev.visualpakku.core.compat.PackMod(p, name, listOf(
            dev.visualpakku.core.compat.ModInfo(p, "1", listOf(dev.visualpakku.core.compat.ModDependency("fabricloader", listOf(r), dev.visualpakku.core.compat.RangeSyntax.FABRIC, true)))))), "fabric")
        val info = dev.visualpakku.desktop.state.LoaderInfo("fabric", "0.16.14",
            need("sodium", "Sodium", ">=0.16.0") + need("create", "Create Fly", ">=0.17.0") + need("aero", "Aeronautics", ">=0.17.2"),
            listOf("0.17.3", "0.17.2", "0.17.0", "0.16.14", "0.16.10"))
        render("loader-settings.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, initialTab = "LOADER", selection = PackSelection(loader = info))
        }
        // the Loader tab on a NeoForge pack: its mark in the tab and the facts
        val neoDir = Files.createTempDirectory("neo").resolve("demo-pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(neoDir.toFile())
        neoDir.resolve("pakku-lock.json").toFile().let { f -> f.writeText(f.readText().replaceFirst("\"fabric\": \"0.16.14\"", "\"neoforge\": \"21.1.200\"")) }
        render("loader-tab-neoforge.png", load(neoDir)) {
            PackScreen(PackState.Success(load(neoDir)), UpdatesState.NotChecked, emptySet(), noActions, initialTab = "LOADER")
        }
        render("sources-banner.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions,
                selection = PackSelection(flow = dev.visualpakku.desktop.ui.PackFlowState(sourceMoves =
                    List(2) { SourceMove(SourceKind.LOCAL, Platform.MODRINTH) } + List(13) { SourceMove(SourceKind.CURSEFORGE, Platform.MODRINTH) })))
        }
        render("loader-banner.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions,
                selection = PackSelection(flow = dev.visualpakku.desktop.ui.PackFlowState(loaderUnmet = info.unmet, loader = info)))
        }
    }

    @Test
    fun `window modal from inside a small card`() {
        // opened from a small spot, it must still cover the whole window
        renderFrames("window-modal", listOf(500)) {
            Box(Modifier.padding(40.dp).size(300.dp, 120.dp).background(androidx.compose.ui.graphics.Color.DarkGray)) {
                WindowModal({}, width = 500.dp) {
                    androidx.compose.material3.Text("Willy Brandtmeister isn't up to date", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                    androidx.compose.material3.Text("It still needs 1 change from the pack.")
                    Row { BlockButton(onClick = {}) { androidx.compose.material3.Text("Sync first") } }
                }
            }
        }
    }

    @Test
    fun `first run guide`() {
        val home = Files.createTempDirectory("home")
        fun write(rel: String, text: String) = home.resolve(rel).also { it.parent.toFile().mkdirs(); it.toFile().writeText(text) }
        write("Library/Application Support/PrismLauncher/instances/Demo/instance.cfg", "name=Demo Pack (Prism)")
        write("Library/Application Support/PrismLauncher/instances/Demo/mmc-pack.json",
            "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.21.1\"},{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"0.16.14\"}]}")
        write("Library/Application Support/PrismLauncher/instances/Demo/minecraft/mods/my-own-mod.jar", "x")
        write("Library/Application Support/PrismLauncher/instances/Demo/minecraft/config/a.toml", "a=1")
        write("Library/Application Support/PrismLauncher/instances/Old/instance.cfg", "name=Create 1.20")
        write("Library/Application Support/PrismLauncher/instances/Old/mmc-pack.json",
            "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.20.1\"},{\"uid\":\"net.neoforged\",\"version\":\"20.1\"}]}")
        write("Documents/curseforge/minecraft/Instances/Willy/minecraftinstance.json", "{\"name\":\"Willy Brandtmeister\",\"gameVersion\":\"1.21.1\",\"baseModLoader\":{\"name\":\"neoforge-21.1.172\"}}")
        val discovery = dev.visualpakku.core.instances.InstanceDiscovery("Mac OS X", home) { null }
        val packs = Files.createTempDirectory("packs")
        dev.visualpakku.core.pakku.PakkuBootstrap.configure(dev.visualpakku.core.config.AppConfig(null, Files.createTempDirectory("d")))
        var imported = emptyList<PackId>()
        val vm = dev.visualpakku.desktop.state.OnboardingViewModel(discovery, dev.visualpakku.core.importing.PakkuImporter { false }, packs, Operations(), onImported = { imported = it })
        val user = dev.visualpakku.core.git.GitHubUser("StaticFX", 1, null, null)
        val found = dev.visualpakku.desktop.state.FoundAccount(dev.visualpakku.core.git.FoundLogin(dev.visualpakku.core.git.LoginSource.GH_CLI, "gho_x"), user)
        @Composable fun screen(step: Int, animate: Boolean) = OnboardingScreen(
            vm, null, null, dev.visualpakku.desktop.state.LoginState.Choosing(listOf(found), false), {}, {}, {}, {},
            initialStep = step, animate = animate,
        )

        // the opening animation, frame by frame
        renderFrames("onboarding-welcome", listOf(600, 1100, 1600, 2300, 3400)) { screen(0, true) }
        // the film plays once (50 s) and settles on the end card
        renderFrames("onboarding-tour", listOf(500, 2000, 4500, 8000, 11000, 15000, 19000, 23000, 27000, 33000, 40000, 47000, 51500)) { screen(1, true) }

        // first the question, nothing searched yet
        renderFrames("onboarding-consent", listOf(400)) { screen(2, false) }
        vm.searchAllowed = true
        vm.discover()
        runBlocking { withTimeout(5_000) { while (vm.instances.value == null) delay(20) } }
        runBlocking { withTimeout(5_000) { while (vm.selected.value.isEmpty()) delay(20) } }
        // the staged launcher scan, frame by frame (plays once per guide)
        val realLaunchers = dev.visualpakku.core.launchers.LauncherControl() // read-only: finds the installed apps and their icons
        renderFrames("onboarding-scan", listOf(600, 2500, 4500, 6500, 8000, 8700, 9100, 9500, 9800, 10400)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalLaunchers provides realLaunchers) { screen(2, true) }
        }
        vm.scanShown = true
        kotlin.test.assertEquals(3, vm.selected.value.size, "new instances with a Minecraft version start selected")
        vm.selectAll(false)
        vm.instances.value!!.filter { !it.name.startsWith("Create") }.forEach(vm::toggle)
        renderFrames("onboarding-instances", listOf(400)) { screen(2, false) }
        if (network) {
            vm.importSelected()
            kotlin.test.assertEquals(2, vm.selected.value.size, "one entry per instance")
            runBlocking { withTimeout(120_000) { while (vm.running.value || vm.progress.value.isEmpty()) delay(100) } }
            println("ONBOARDING progress=" + vm.progress.value.values + " imported=" + imported)
            kotlin.test.assertTrue(vm.progress.value.values.any { it is dev.visualpakku.desktop.state.InstanceImport.Done })
            renderFrames("onboarding-instances-done", listOf(400)) { screen(2, false) }
        }
        renderFrames("onboarding-accounts", listOf(400)) { screen(3, false) }
        renderFrames("onboarding-accounts-linked", listOf(700)) {
            OnboardingScreen(vm, "StaticFX", "GitHub CLI", dev.visualpakku.desktop.state.LoginState.Idle, {}, {}, {}, {}, initialStep = 3, animate = true)
        }
        renderFrames("onboarding-done", listOf(500, 3000)) { screen(4, true) }
        vm.dispose()
    }

    @Test
    fun `share and find sources`() {
        val details = demoWithLocalFile()
        val withShare = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}), onShare = {})
        render("share-header.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withShare) }
        val repo = dev.visualpakku.core.git.GitHubRepo("StaticFX/willy-brandtmeister", "https://github.com/StaticFX/willy-brandtmeister.git", "https://github.com/StaticFX/willy-brandtmeister", true, null)
        render("share-dialog.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withShare)
            ShareDialog("Willy Brandtmeister", repo.htmlUrl, repo, signedIn = true, onInvite = { null }, onOpenUrl = {}, onDismiss = {})
        }
        // a local file with a better source, and a pack with uncommitted work
        val local = details.projects.first { it.isLocal }
        val findings = listOf(
            dev.visualpakku.core.resync.ResyncFinding.LocalFileOnPlatform("a", "AE2 MEGA Things", local.id, local.fileName ?: "x.jar", setOf(Platform.CURSEFORGE), switchesTarget = true),
        )
        val sources = dev.visualpakku.core.resync.ResyncResult(findings, listOf("5 local files are CurseForge mods whose authors block other apps. They stay local files so sync and server packs keep working."))
        val dirty = dev.visualpakku.core.git.GitStatus(isRepo = true, branch = "main", remoteUrl = "https://github.com/me/demo.git",
            changes = mapOf("pakku-lock.json" to dev.visualpakku.core.git.FileChange.MODIFIED, "pakku.json" to dev.visualpakku.core.git.FileChange.MODIFIED), ahead = 1, hasUpstream = true)
        render("sources-and-git.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withShare,
                selection = PackSelection(gitStatus = dirty, sources = sources), initialFilter = dev.visualpakku.core.listing.ProjectFilter(text = local.name.take(4)))
        }
        val someIssues = listOf(dev.visualpakku.core.issues.PackIssue(dev.visualpakku.core.issues.IssueKind.MISSING_DEPENDENCY, dev.visualpakku.core.issues.IssueSeverity.ERROR, "x", "y", emptyList(), emptyList()))
        render("header-linked.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withShare,
                selection = PackSelection(issues = someIssues, gitStatus = dirty, launcherLink = LauncherLink(dev.visualpakku.core.instances.LauncherKind.PRISM, "Willy Brandtmeister", 3)))
        }
        val clean = dirty.copy(changes = emptyMap(), ahead = 0)
        render("git-clean-header.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), withShare,
                selection = PackSelection(gitStatus = clean, launcherLink = LauncherLink(dev.visualpakku.core.instances.LauncherKind.PRISM, "Demo Pack", 0)))
        }
        val vm = dev.visualpakku.desktop.state.ImportViewModel(
            dev.visualpakku.core.importing.PakkuImporter { false }, dev.visualpakku.core.git.PackGit(), null, dev.visualpakku.core.instances.InstanceDiscovery(),
            Path.of("/Users/me/Visual Pakku"), false, Operations(),
        ) {}
        vm.chooseGitHubSource()
        render("import-clone-link.png", details, home = true) { ImportScreen(vm, null, {}, {}) }
        vm.dispose()
    }

    @Test
    fun `language switch`() {
        val details = demoWithLocalFile()
        val pending = dev.visualpakku.desktop.state.Pending(sides = mapOf(details.projects.first { it.name == "Sodium" }.id to Side.BOTH))
        try {
            for (lang in dev.visualpakku.desktop.i18n.Language.entries) {
                dev.visualpakku.desktop.i18n.I18n.language = lang
                render("lang-${lang.code}.png", details, changesCount = 1) {
                    PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, selection = PackSelection(pending = pending))
                }
            }
        } finally {
            dev.visualpakku.desktop.i18n.I18n.language = dev.visualpakku.desktop.i18n.Language.EN
        }
    }

    @Test
    fun `home, cart, review and done`() {
        val details = demoWithLocalFile()
        val other = load(Path.of(System.getProperty("coreFixturesDir"), "multiplatform"))
        val now = System.currentTimeMillis()
        val list = PackListState.Success(listOf(
            PackListItem.Loaded(details.summary.copy(id = PackId("/packs/willy"), name = "Willy Brandtmeister", projectCount = 236, loaders = listOf(dev.visualpakku.core.model.Loader("neoforge", "21.1.262"))), now - 30_000),
            PackListItem.Loaded(details.summary, now - 86_400_000 * 3),
            PackListItem.Loaded(other.summary, null),
        ))
        render("home.png", details, home = true) {
            HomeScreen(list, mapOf(details.summary.id to 3), {}, {}, {},
                links = (list as? PackListState.Success)?.items.orEmpty().associate { it.id to HomeLink(dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER, "Willy Brandtmeister", null, launchesDirectly = false) }.filterKeys { it != dev.visualpakku.core.model.PackId("none") } + mapOf(details.summary.id to HomeLink(dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER, "Willy Brandtmeister", null, launchesDirectly = false)),
                onPlay = {}, updateCounts = (list as? PackListState.Success)?.items.orEmpty().associate { it.id to 38 })
        }
        render("pixel-icons.png", details, home = true) {
            androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.padding(40.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(40.dp)) {
                listOf(PixelIcons.GitHub, PixelIcons.CurseForge, PixelIcons.Modrinth).forEach { PixelSlot(300.dp) { PixelIcon(it, 256.dp, color = androidx.compose.ui.graphics.Color(0xFF5FD8DA)) } }
            }
        }


        val sodium = details.projects.first { it.name == "Sodium" }
        val modMenu = details.projects.first { it.name == "Mod Menu" }
        val emi = SearchHit("fRiHVvU7", "EMI", "", "", null, 0, mapOf(Platform.MODRINTH to "emi"), null, emptyList())
        val changes = listOf(
            dev.visualpakku.core.changes.Change.Add(emi, ProjectKind.MOD, key = "add:emi"),
            dev.visualpakku.core.changes.Change.SetSide(sodium.id, sodium.name, Side.BOTH),
            dev.visualpakku.core.changes.Change.Remove(modMenu.id, modMenu.name, setOf(modMenu.id, details.projects.first { it.name == "Text Placeholder API" }.id)),
        )
        render("cart.png", details, changesCount = 3) {
            ChangesScreen(details, changes, dev.visualpakku.desktop.state.ReviewState.Closed, true, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        val pending = dev.visualpakku.desktop.state.Pending(sides = mapOf(sodium.id to Side.BOTH), removed = setOf(modMenu.id))
        render("pending.png", details, changesCount = 3) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, selection = PackSelection(pending = pending))
        }

        if (network) {
            dev.visualpakku.core.pakku.PakkuBootstrap.configure(dev.visualpakku.core.config.AppConfig(null, Files.createTempDirectory("d")))
            val runner = dev.visualpakku.core.changes.ChangesetRunner(repo, PakkuPackEditor(repo), dev.visualpakku.core.pakku.PakkuProjectInstaller())
            val staged = runBlocking { (runner.stage(details.summary.id, changes) as Outcome.Ok).value }
            render("review.png", details, changesCount = 3) {
                ChangesScreen(details, changes, dev.visualpakku.desktop.state.ReviewState.Ready(staged), true, {}, {}, {}, {}, {}, {}, {}, {}, {},
                    updateNotices = listOf("Create High Skies 0.4.2 needs Create Aeronautics exactly 1.3.2; the update brings 1.3.3."))
            }
            val git = dev.visualpakku.core.git.GitStatus(true, "main", "https://github.com/devin/willy.git")
            render("done.png", details) {
                ChangesScreen(details, emptyList(), dev.visualpakku.desktop.state.ReviewState.Done(staged, git, "Add EMI, Sodium: client and server, Remove Mod Menu"),
                    true, {}, {}, {}, {}, {}, {}, {}, {}, {},
                    instanceName = "Willy Brandtmeister", launcher = dev.visualpakku.core.instances.LauncherKind.values().first())
            }
            renderFrames("done-anim", listOf(0L, 80L, 160L, 280L, 450L, 700L, 1200L)) {
                ChangesScreen(details, emptyList(), dev.visualpakku.desktop.state.ReviewState.Done(staged, git, "Add EMI"),
                    true, {}, {}, {}, {}, {}, {}, {}, {}, {},
                    instanceName = "Willy Brandtmeister", launcher = dev.visualpakku.core.instances.LauncherKind.values().first())
            }
            runner.discard(staged.token)
        }
    }

    @Test
    fun `before you play, stuck commits and ignored problems`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val I = dev.visualpakku.desktop.theme.Icons
        val todo = listOf(
            PlayTodo(I.Download, "3 new commits on GitHub", "Pull", onClick = {}),
            PlayTodo(I.GitCommitHorizontal, "2 files not committed", "Commit", tab = "GIT"),
            PlayTodo(I.ShoppingBasket, "4 changes not applied", "Review", onClick = {}),
            PlayTodo(I.Monitor, "Willy Brandtmeister (Prism Launcher) is 7 files behind", "Export", onClick = {}),
        )
        render("play-checklist.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, selection = PackSelection(todo = todo))
        }
        render("git-stuck-commits.png", details) {
            androidx.compose.foundation.layout.Column(Modifier.padding(28.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                val st = dev.visualpakku.core.git.GitStatus(isRepo = true, branch = "main", remoteUrl = "https://github.com/friend/our-pack.git", ahead = 2, behind = 3, hasUpstream = true)
                StuckCommits(dev.visualpakku.core.git.GitProblem.NO_PERMISSION to "", st.copy(behind = 0), false, {}, {}, "https://github.com/friend/our-pack")
                StuckCommits(null, st, false, {}, {}, null, onGetNewThenUpload = {}, onOverwrite = {})
                StuckCommits(dev.visualpakku.core.git.GitProblem.CONFLICT to "", st, false, {}, {}, null, onGetNewThenUpload = {}, onOverwrite = {})
            }
        }
        val p = details.projects
        val issues = listOf(
            dev.visualpakku.core.issues.PackIssue(dev.visualpakku.core.issues.IssueKind.MISSING_DEPENDENCY, dev.visualpakku.core.issues.IssueSeverity.ERROR,
                "Dimensional Sable is missing", "Required by Simulated: Alcubierre. The game won't start without it.", listOf(p[0].id), emptyList(), "a"),
        )
        val ignored = listOf(dev.visualpakku.core.issues.IgnoredIssue("x", "CoroUtil is missing", 1), dev.visualpakku.core.issues.IgnoredIssue("y", "Create Big Cannons: Going Ballistic is missing", 1))
        render("issues-ignored.png", details) {
            IssuesScreen(details, issues, emptyMap(), {}, {}, {}, ignored = ignored)
        }
        // downloads by hand: a Download per warning, Download all, the Downloads folder watched; one found already
        val manual = listOf(p[1], p[2]).map { e ->
            dev.visualpakku.core.issues.PackIssue(dev.visualpakku.core.issues.IssueKind.MANUAL_DOWNLOAD, dev.visualpakku.core.issues.IssueSeverity.WARNING,
                "${e.name} must be downloaded by hand", "Its author doesn't allow downloads through other apps. Download it on curseforge.com; Visual Pakku takes it from your Downloads folder.",
                listOf(e.id), listOf(dev.visualpakku.core.issues.IssueFix.Download(e.id, "https://example.invalid"), dev.visualpakku.core.issues.IssueFix.AddLocalFile()))
        }
        val files = manual.associate { it.key to dev.visualpakku.core.curseforge.BlockedFile(it.title, "x.jar", "https://example.invalid", null, 0) }
        val first = files.values.first()
        render("issues-manual.png", details) {
            IssuesScreen(details, manual, emptyMap(), {}, {}, {}, manualFiles = files, collect = { setOf(first) })
        }
    }

    @Test
    fun `git history`() {
        val git = dev.visualpakku.core.git.PackGit()
        val me = dev.visualpakku.core.git.PackGit.Identity("devin", "1+devin@users.noreply.github.com")
        val friend = dev.visualpakku.core.git.PackGit.Identity("Willy", "willy@example.com")
        val remote = Files.createTempDirectory("remote.git").also {
            org.eclipse.jgit.api.Git.init().setBare(true).setDirectory(it.toFile()).setInitialBranch("main").call().close()
        }.toUri().toString()
        val dir = Files.createTempDirectory("hist").resolve("demo-pack")
        Path.of(System.getProperty("samplesDir"), "demo-pack").toFile().copyRecursively(dir.toFile())
        val lock = dir.resolve("pakku-lock.json").toFile()
        fun lockEdit(f: (String) -> String) = lock.writeText(f(lock.readText()))
        runBlocking {
            git.initAndPush(dir, remote, "t", me)
            lockEdit { it.replaceFirst(Regex("\"sodium-fabric-[^\"]+\\.jar\""), "\"sodium-fabric-0.6.13+mc1.21.1.jar\"") }
            git.commit(dir, "Update Sodium", friend); git.push(dir, "t")
            git.createBranch(dir, "shaders"); git.checkout(dir, "shaders")
            lockEdit { it.replaceFirst("\"side\": \"BOTH\"", "\"side\": \"CLIENT\"") }
            dir.resolve("config").toFile().mkdirs(); dir.resolve("config/iris.properties").toFile().writeText("shaderPack=Complementary")
            git.commit(dir, "Shaders: client only + Iris config", me)
            git.checkout(dir, "main")
            dir.resolve("pakku.json").toFile().apply { writeText(readText().replace("Demo Pack", "Demo Pack SMP")) }
            git.commit(dir, "Rename the pack for the server", friend)
            git.mergeBranch(dir, "shaders", me)
            lockEdit { it.replaceFirst(Regex("\"lithium-fabric-[^\"]+\\.jar\""), "\"lithium-fabric-0.16.0+mc1.21.1.jar\"") }
            git.commit(dir, "Update Lithium\n\nFixes the chunk loading lag on the server.", me)
        }
        val details = load(dir)
        val settings = dev.visualpakku.core.config.SettingsStore(Files.createTempDirectory("s"))
        runBlocking { settings.write(dev.visualpakku.core.config.Settings(githubToken = "t", githubLogin = "devin", githubUserId = 1)) }
        val account = dev.visualpakku.desktop.state.GitHubAccount(settings, dev.visualpakku.core.git.GitHubClient { null }, AppEvents())
        val vm = dev.visualpakku.desktop.state.GitViewModel(details.summary, git, account, AppEvents(), Operations()) {}
        runBlocking { withTimeout(10_000) { while (vm.history.value == null) delay(20) } }
        val actions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}),
            gitTab = { GitPanel(vm, account.session.value, onLogin = {}) })
        render("git-history.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions, initialTab = "GIT") }
        val h = vm.history.value!!
        render("git-history-expanded.png", details) {
            GitHistory(h, Modifier.padding(28.dp), initiallyExpanded = h.first().id)
        }
        val lithium = h.first().changes.projects.first()
        val target = details.projects.first { it.id == lithium.entryId }
        render("git-history-open-mod.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), actions, initialTab = "GIT", selection = PackSelection(selected = target.id))
        }
        vm.dispose(); account.dispose()
    }

    @Test
    fun `curseforge in the browser`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val repo = dev.visualpakku.core.pakku.PakkuPackRepository()
        val settings = dev.visualpakku.core.config.SettingsStore(Files.createTempDirectory("s"))
        val account = dev.visualpakku.desktop.state.GitHubAccount(settings, dev.visualpakku.core.git.GitHubClient { null }, AppEvents())
        val changes = dev.visualpakku.desktop.state.ChangesViewModel(
            dev.visualpakku.core.changes.ChangesetRunner(repo, dev.visualpakku.core.pakku.PakkuPackEditor(repo), dev.visualpakku.core.pakku.PakkuProjectInstaller()),
            dev.visualpakku.core.git.PackGit(), account, AppEvents(),
        ) {}
        val downloads = Files.createTempDirectory("Downloads")
        val empty = dev.visualpakku.desktop.state.CurseForgeBrowseViewModel(details, changes, {}, Files.createTempDirectory("stage"), listOf(downloads))
        render("cf-browse-empty.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions)
            CurseForgeBrowseModal(empty, {}, {}, animate = false)
        }
        empty.dispose()

        val vm = dev.visualpakku.desktop.state.CurseForgeBrowseViewModel(details, changes, {}, Files.createTempDirectory("stage"), listOf(downloads))
        fun jar(name: String, entry: String) = java.util.zip.ZipOutputStream(Files.newOutputStream(downloads.resolve(name))).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry(entry)); z.write("modLoader=\"javafml\"\n[[mods]]\nmodId=\"x\"".toByteArray()); z.closeEntry()
        }
        Thread.sleep(50)
        jar("create-big-cannons-5.9.1.jar", "META-INF/neoforge.mods.toml")
        jar("zoomify-2.14.2+1.21.jar", "fabric.mod.json")
        if (network) java.net.URI("https://cdn.modrinth.com/data/AANobbMI/versions/Pb3OXVqC/sodium-neoforge-0.6.13%2Bmc1.21.1.jar").toURL().openStream().use {
            Files.copy(it, downloads.resolve("sodium-neoforge-0.6.13+mc1.21.1.jar"))
        }
        val expected = if (network) 3 else 2
        runBlocking {
            withTimeout(30_000) {
                while (vm.items.value.size < expected || vm.items.value.any { it.state is dev.visualpakku.desktop.state.BrowseState.Checking }) delay(100)
            }
        }
        vm.items.value.forEach { println("BROWSE ${it.fileName}: ${it.state::class.simpleName}") }
        render("cf-browse.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions)
            CurseForgeBrowseModal(vm, {}, {}, animate = false)
        }
        vm.dispose(); changes.dispose(); account.dispose()
    }

    @Test
    fun `instance check`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val dir = Files.createTempDirectory("inst")
        val repo = dev.visualpakku.core.pakku.PakkuPackRepository()
        val account = dev.visualpakku.desktop.state.GitHubAccount(dev.visualpakku.core.config.SettingsStore(Files.createTempDirectory("s")), dev.visualpakku.core.git.GitHubClient { null }, AppEvents())
        val changes = dev.visualpakku.desktop.state.ChangesViewModel(
            dev.visualpakku.core.changes.ChangesetRunner(repo, dev.visualpakku.core.pakku.PakkuPackEditor(repo), dev.visualpakku.core.pakku.PakkuProjectInstaller()),
            dev.visualpakku.core.git.PackGit(), account, AppEvents(),
        ) {}
        dir.resolve("mods").toFile().mkdirs()
        fun jar(name: String) = java.util.zip.ZipOutputStream(Files.newOutputStream(dir.resolve("mods/$name"))).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("META-INF/neoforge.mods.toml")); z.write("[[mods]]\nmodId=\"x\"".toByteArray()); z.closeEntry()
        }
        jar("compact_additions-2.3.0.jar"); jar("Terralith_1.21.x_v2.6.2.jar"); jar("old-minimap-2.0.jar")
        Files.writeString(dir.resolve("mods/emi_loot-0.7.10-1.21-neoforge.jar.disabled"), "x")
        val vm = dev.visualpakku.desktop.state.InstanceCheckViewModel(details.summary, dev.visualpakku.core.instances.InstanceDiscovery(), null, null,
            changes = changes, stagingDir = Files.createTempDirectory("adopt"))
        runBlocking { withTimeout(10_000) { while ((vm.step.value as? dev.visualpakku.desktop.state.CheckStep.Choose)?.instances == null) delay(20) } }
        render("instance-check-choose.png", details) { InstanceCheckScreen(vm, null, {}, {}, {}, {}) }

        fun f(label: String, file: String, st: dev.visualpakku.core.sync.CheckState, other: String? = null, browser: Boolean = false) =
            dev.visualpakku.core.sync.CheckedFile("mods/$file", label, dev.visualpakku.core.sync.SyncCategory.MOD, st, other, browser)
        val report = dev.visualpakku.core.sync.InstanceCheckReport("Willy Brandtmeister", dir, listOf(
            f("Tempad to Map: Xaero's Minimap & Tempad Addon", "tempadtomapx-0.1.1+neoforge-1.21.1.jar", dev.visualpakku.core.sync.CheckState.MISSING),
            f("Create Goggles", "creategoggles-1.21.1-6.1.1-[NEOFORGE].jar", dev.visualpakku.core.sync.CheckState.MISSING),
            f("Create: Colored", "create_colored-1.1.4+1.21.1.jar", dev.visualpakku.core.sync.CheckState.MISSING, browser = true),
            f("Terralith", "Terralith_1.21.1_v2.6.2_Neoforge.jar", dev.visualpakku.core.sync.CheckState.OTHER_VERSION, "Terralith_1.21.x_v2.6.2.jar"),
            f("Iris", "iris-neoforge-1.8.12+mc1.21.1.jar", dev.visualpakku.core.sync.CheckState.DISABLED),
        ) + (1..288).map { f("Mod $it", "mod-$it.jar", dev.visualpakku.core.sync.CheckState.OK) },
            listOf("mods/compact_additions-2.3.0.jar", "mods/old-minimap-2.0.jar", "mods/emi_loot-0.7.10-1.21-neoforge.jar.disabled"))
        val inst = dev.visualpakku.core.instances.GameInstance(dev.visualpakku.core.instances.LauncherKind.MODRINTH_APP, "Willy Brandtmeister", dir, dir)
        run {
            val field = vm.javaClass.getDeclaredField("_step").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<dev.visualpakku.desktop.state.CheckStep>).value =
                dev.visualpakku.desktop.state.CheckStep.Checking(dev.visualpakku.core.instances.GameInstance(dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER, "Willy Brandtmeister", dir, dir))
            render("instance-check-checking.png", details) { InstanceCheckScreen(vm, null, {}, {}, {}, {}) }
        }
        runBlocking {
            val field = vm.javaClass.getDeclaredField("_step").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<dev.visualpakku.desktop.state.CheckStep>).value = dev.visualpakku.desktop.state.CheckStep.Done(inst, report)
            vm.setSelected(listOf("mods/compact_additions-2.3.0.jar", "mods/old-minimap-2.0.jar"), true)
            vm.focus("mods/compact_additions-2.3.0.jar")
            withTimeout(20_000) { while ("mods/compact_additions-2.3.0.jar" !in vm.identified.value) delay(50) }
        }
        render("instance-check-report.png", details) { InstanceCheckScreen(vm, null, {}, {}, {}, {}) }

        // remove one untracked file for real: it goes to the backup, the check runs again, "Undo" appears
        vm.clearSelection()
        vm.removeFromInstance(listOf("mods/old-minimap-2.0.jar"))
        runBlocking { withTimeout(20_000) { while (vm.lastRemoval.value == null || vm.busy.value) delay(50) } }
        println("REMOVED ${vm.lastRemoval.value} exists=${Files.exists(dir.resolve("mods/old-minimap-2.0.jar"))}")
        render("instance-check-removed.png", details) { InstanceCheckScreen(vm, null, {}, {}, {}, {}) }
        vm.dispose(); changes.dispose(); account.dispose()
    }

    @Test
    fun `pack flow`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val L = dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER
        listOf(
            "flow-busy.png" to PackFlowState("Willy Brandtmeister", L, onlyInGame = 3, notInGame = 7, planned = 4, tracked = true, hasRemote = true, notSaved = 2, notShared = 1, incoming = 3),
            "flow-synced.png" to PackFlowState("Willy Brandtmeister", L, notInGame = 0, tracked = true, hasRemote = true),
            "flow-new.png" to PackFlowState(),
            "flow-extra.png" to PackFlowState("Willy Brandtmeister", L, onlyInGame = 12, notInGame = 0, tracked = true, hasRemote = true),
        ).forEach { (file, flow) ->
            for ((suffix, w) in listOf("" to 1320, "-1100" to 1100, "-800" to 800)) render(file.replace(".png", "$suffix.png"), details, height = if (file == "flow-busy.png") 1300 else 860, width = w) {
                PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions,
                    selection = PackSelection(flow = flow.copy(errors = if (file == "flow-busy.png") 1 else 0, updates = if (file == "flow-busy.png") 2 else 0,
                        duplicatesInGame = if (file == "flow-busy.png") 1 else 0,
                        instanceMc = flow.instanceName?.let { "1.21.1" }, instanceLoader = flow.instanceName?.let { "Fabric 0.16.14" }),
                        flowActions = PackFlowActions(onPlay = {}, onInstanceSettings = {}),
                        launcherLink = flow.instanceName?.let { name ->
                            val busyStates = "NEW UNCHANGED UPDATED UNCHANGED UNCHANGED CONFLICT NEW UNCHANGED".split(' ').map(dev.visualpakku.core.sync.ChangeKind::valueOf)
                            LauncherLink(L, name, flow.notInGame,
                                untracked = List(flow.onlyInGame) { "mods/extra-mod-${it + 1}.jar" }.take(3),
                                states = details.projects.mapIndexed { i, p -> p.id to if (file == "flow-busy.png") busyStates[i % busyStates.size] else dev.visualpakku.core.sync.ChangeKind.UNCHANGED }.toMap(),
                                removed = if (file == "flow-busy.png") listOf("mods/old-minimap-2.0.jar") else emptyList(),
                                duplicates = if (file == "flow-busy.png") listOf(dev.visualpakku.core.sync.InstanceDuplicate("extramod", listOf("mods/extra-mod-1.jar", "mods/extra-mod-2.jar"))) else emptyList())
                        }))
            }
        }
    }

    @Test
    fun `instance settings`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val root = Files.createTempDirectory("inst")
        val inst = dev.visualpakku.core.instances.GameInstance(dev.visualpakku.core.instances.LauncherKind.PRISM, "Willy Brandtmeister", root, root,
            "1.21.1", "fabric", "0.16.14")
        render("instance-settings.png", details) {
            androidx.compose.foundation.layout.Box(Modifier.padding(28.dp)) {
                InstanceSettings(inst, "1.21.1", dev.visualpakku.core.config.InstanceOptions(autoUpdate = true),
                    InstanceSettingsActions({}, {}, {}, {}))
            }
        }
        val st = dev.visualpakku.core.config.Settings(myKeybinds = sampleKeys + ("key.inventory" to "key.keyboard.tab") + ("key.chat" to "key.keyboard.enter"),
            packKeybinds = mapOf("demo" to dev.visualpakku.core.config.PackKeybinds(own = mapOf("key.create.rotate_menu" to "key.keyboard.r"))))
        dev.visualpakku.desktop.ui.KeyboardLayouts.init("DE") {}
        render("pack-keys.png", details) {
            dev.visualpakku.desktop.ui.PackKeysTab(dev.visualpakku.desktop.ui.PackKeysUi("demo", "Demo Pack", st, {}, inst,
                sampleKeys + ("key.create.rotate_menu" to "key.keyboard.left.alt") + ("key.jade.config" to "key.keyboard.keypad.0") + ("key.chat" to "key.keyboard.t") + ("key.journeymap.waypoint" to "key.keyboard.b") + ("key.create.toolbelt" to "key.keyboard.b"),
                dev.visualpakku.core.keybinds.KeybindSync.Report(changed = listOf(dev.visualpakku.core.keybinds.KeybindSync.Change("key.jump", "a", "b"))),
                {}, listOf(dev.visualpakku.desktop.ui.KeySourcePack("b", "Better MC")), { emptyMap() }, {}, busy = false,
                packDefaults = dev.visualpakku.desktop.ui.PackDefaultKeys(emptyMap(), "YOSBR", "config/yosbr/options.txt", "YOSBR"), onSaveToPack = {}, onFindMod = {}))
        }
    }

    private val sampleKeys = mapOf(
        "key.jump" to "key.keyboard.space", "key.inventory" to "key.keyboard.e", "key.sneak" to "key.keyboard.left.shift",
        "key.sprint" to "key.keyboard.left.control", "key.drop" to "key.keyboard.q", "key.swapOffhand" to "key.keyboard.f",
        "key.pickItem" to "key.mouse.middle", "key.journeymap.map" to "key.keyboard.j", "key.xaero_open_map" to "key.keyboard.m",
        "key.emi.toggle" to "key.keyboard.o:CONTROL", "key.zoomify.zoom" to "key.keyboard.c", "key.sodium.options" to "key.keyboard.unknown",
    )

    @Test
    fun `add mods wizard`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        // with GitHub, as in the app
        val gitHub = GitHubAdd({ error("not looked up in this shot") }, { _, _ -> })
        render("add-mods.png", details) { AddModsWizard({}, {}, {}, {}, gitHub = gitHub) }
        render("add-mods-curseforge.png", details) { AddModsWizard({}, {}, {}, {}, startOnCurseForge = true) }
    }

    @Test
    fun `pixel app icons`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val all = listOf("ArrowLeft" to dev.visualpakku.desktop.theme.Icons.ArrowLeft, "ArrowRight" to dev.visualpakku.desktop.theme.Icons.ArrowRight, "ArrowUp" to dev.visualpakku.desktop.theme.Icons.ArrowUp, "Box" to dev.visualpakku.desktop.theme.Icons.Box, "Check" to dev.visualpakku.desktop.theme.Icons.Check, "ChevronDown" to dev.visualpakku.desktop.theme.Icons.ChevronDown, "ChevronRight" to dev.visualpakku.desktop.theme.Icons.ChevronRight, "CircleCheck" to dev.visualpakku.desktop.theme.Icons.CircleCheck, "CircleHelp" to dev.visualpakku.desktop.theme.Icons.CircleHelp, "CircleX" to dev.visualpakku.desktop.theme.Icons.CircleX, "Clock" to dev.visualpakku.desktop.theme.Icons.Clock, "Download" to dev.visualpakku.desktop.theme.Icons.Download, "Ellipsis" to dev.visualpakku.desktop.theme.Icons.Ellipsis, "ExternalLink" to dev.visualpakku.desktop.theme.Icons.ExternalLink, "Eye" to dev.visualpakku.desktop.theme.Icons.Eye, "FileDiff" to dev.visualpakku.desktop.theme.Icons.FileDiff, "FilePlus" to dev.visualpakku.desktop.theme.Icons.FilePlus, "FolderInput" to dev.visualpakku.desktop.theme.Icons.FolderInput, "FolderOpen" to dev.visualpakku.desktop.theme.Icons.FolderOpen, "GitBranch" to dev.visualpakku.desktop.theme.Icons.GitBranch, "GitCommitHorizontal" to dev.visualpakku.desktop.theme.Icons.GitCommitHorizontal, "GitMerge" to dev.visualpakku.desktop.theme.Icons.GitMerge, "HardDriveDownload" to dev.visualpakku.desktop.theme.Icons.HardDriveDownload, "House" to dev.visualpakku.desktop.theme.Icons.House, "Languages" to dev.visualpakku.desktop.theme.Icons.Languages, "Layers" to dev.visualpakku.desktop.theme.Icons.Layers, "Link2" to dev.visualpakku.desktop.theme.Icons.Link2, "ListChecks" to dev.visualpakku.desktop.theme.Icons.ListChecks, "LoaderCircle" to dev.visualpakku.desktop.theme.Icons.LoaderCircle, "Monitor" to dev.visualpakku.desktop.theme.Icons.Monitor, "Package" to dev.visualpakku.desktop.theme.Icons.Package, "Pickaxe" to dev.visualpakku.desktop.theme.Icons.Pickaxe, "Pin" to dev.visualpakku.desktop.theme.Icons.Pin, "PinOff" to dev.visualpakku.desktop.theme.Icons.PinOff, "Play" to dev.visualpakku.desktop.theme.Icons.Play, "Plus" to dev.visualpakku.desktop.theme.Icons.Plus, "RefreshCw" to dev.visualpakku.desktop.theme.Icons.RefreshCw, "Search" to dev.visualpakku.desktop.theme.Icons.Search, "Server" to dev.visualpakku.desktop.theme.Icons.Server, "Settings" to dev.visualpakku.desktop.theme.Icons.Settings, "ShoppingBasket" to dev.visualpakku.desktop.theme.Icons.ShoppingBasket, "Sparkles" to dev.visualpakku.desktop.theme.Icons.Sparkles, "Trash2" to dev.visualpakku.desktop.theme.Icons.Trash2, "TriangleAlert" to dev.visualpakku.desktop.theme.Icons.TriangleAlert, "Undo2" to dev.visualpakku.desktop.theme.Icons.Undo2, "Upload" to dev.visualpakku.desktop.theme.Icons.Upload, "X" to dev.visualpakku.desktop.theme.Icons.X)
        render("app-icons.png", details, home = true) {
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(24.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                all.forEach { (n, i) ->
                    androidx.compose.foundation.layout.Column(Modifier.width(110.dp)) {
                        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            AppIcon(i, size = 16.dp); AppIcon(i, size = 32.dp)
                        }
                        androidx.compose.material3.Text(n, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }

    @Test
    fun `toasts`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        fun data(msg: String, action: String?) = object : androidx.compose.material3.SnackbarData {
            override val visuals = object : androidx.compose.material3.SnackbarVisuals {
                override val message = msg; override val actionLabel = action
                override val withDismissAction = true; override val duration = androidx.compose.material3.SnackbarDuration.Short
            }
            override fun performAction() {}
            override fun dismiss() {}
        }
        render("toasts.png", details) {
            androidx.compose.foundation.layout.Column(Modifier.padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                AppToast(data("3 updates added to your changes.", null))
                AppToast(data("Couldn't update Willy Brandtmeister: the folder is not writable.", "Show log"))
            }
        }
    }

    @Test
    fun `pakku settings of a mod`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val sodium = details.projects.first { it.slugs[Platform.MODRINTH] == "sodium" }
        val editor = dev.visualpakku.core.pakku.PakkuPackEditor(repo)
        val view = runBlocking { (editor.projectInPakku(details.summary.id, sodium.id) as dev.visualpakku.core.Outcome.Ok).value }
        val a = PakkuSettingsActions(view, null, view.settings.copy(pinned = true, subpath = "optional"), {}, {})
        render("pakku-settings.png", details, height = 1000) {
            androidx.compose.foundation.layout.Row {
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                ProjectDetailPanel(sodium, details, null, null, {}, {}, {}, pakku = a)
            }
        }
    }

    @Test
    fun `mod page, curseforge confirm, link and edit`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val sodium = details.projects.first { it.slugs[Platform.MODRINTH] == "sodium" }
        if (System.getenv("NETWORK_TESTS") == "1") {
            val page = runBlocking { (dev.visualpakku.core.meta.ModrinthPage.load("sodium") as dev.visualpakku.core.Outcome.Ok).value }
            render("mod-page.png", details) { ModrinthPageModal("sodium", "Sodium", preloaded = page) {} }
        }
        render("curseforge-confirm.png", details) { CurseForgeOpenConfirm("Just Enough Items", "https://www.curseforge.com/minecraft/mc-mods/jei") {} }
        render("link-project.png", details) { LinkProjectDialog(sodium, Platform.CURSEFORGE, false, { _, _ -> null }, {}, {}) }
        render("link-project-modrinth.png", details) { LinkProjectDialog(sodium, Platform.MODRINTH, false, { _, _ -> null }, {}, {}) }
        val editor = dev.visualpakku.core.pakku.PakkuPackEditor(repo)
        val view = runBlocking { (editor.projectInPakku(details.summary.id, sodium.id) as dev.visualpakku.core.Outcome.Ok).value }
        render("edit-project.png", details) {
            PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions,
                selection = PackSelection(selected = sodium.id, pakkuSettings = { PakkuSettingsActions(view, null, null, {}, {}) }))
        }
    }

    @Test
    fun `fix duplicates`() {
        val details = load(Path.of(System.getProperty("samplesDir"), "demo-pack"))
        val game = Files.createTempDirectory("game")
        val mods = Files.createDirectories(game.resolve("mods"))
        listOf("sodium-fabric-0.6.13+mc1.21.1.jar", "sodium-fabric-0.6.9+mc1.21.1.jar", "xaeros-minimap-24.0.jar", "Xaeros_Minimap_25.1.0_Fabric.jar")
            .forEachIndexed { i, n -> Files.write(mods.resolve(n), ByteArray(200_000 * (i + 1))) }
        val dupes = listOf(
            dev.visualpakku.core.sync.InstanceDuplicate("sodium", listOf("mods/sodium-fabric-0.6.13+mc1.21.1.jar", "mods/sodium-fabric-0.6.9+mc1.21.1.jar")),
            dev.visualpakku.core.sync.InstanceDuplicate("xaerominimap", listOf("mods/Xaeros_Minimap_25.1.0_Fabric.jar", "mods/xaeros-minimap-24.0.jar")),
        )
        render("fix-duplicates.png", details) { DuplicateFixModal(dupes, game, setOf("mods/sodium-fabric-0.6.13+mc1.21.1.jar"), { null }, {}) }
    }

    @Test
    fun `Studio - home, workspace and modules`() {
        val details = demoWithLocalFile()
        val dir = details.summary.id.path
        // a BCC config that's out of date, so the identity tool has something to sync
        dir.resolve("config").toFile().mkdirs()
        dir.resolve("config/bcc-common.toml").toFile().writeText("[general]\n\tmodpackName = \"CHANGE_ME\"\n\tmodpackVersion = \"CHANGE_ME\"\n")
        // the real module host: built-in modules, their requirements in this pack, a running session
        val env = dev.visualpakku.desktop.studio.StudioEnv().apply {
            this.details = details
            effectiveText = { rel -> dir.resolve(rel).toFile().takeIf { it.isFile }?.readText() }
            stage = {}; unstage = {}; showChanges = {}; openUrl = {}; notify = { _, _ -> }
            itemIndex = { dev.visualpakku.core.studio.items.ItemIndex.EMPTY }
            addMod = { dev.visualpakku.studio.api.AddModResult.Added }
            availability = { reqs -> dev.visualpakku.core.studio.StudioCatalog.availability(reqs, details.summary, details.projects, emptyMap()) }
        }
        val all = dev.visualpakku.desktop.studio.BuiltInModules.all
        val entries = dev.visualpakku.desktop.studio.ModuleRules.entries(all, dev.visualpakku.desktop.studio.BuiltInModules.ids, details, emptyMap(), dev.visualpakku.desktop.studio.BuiltInModules.ids)
        val session = dev.visualpakku.desktop.studio.ModuleSession()
        session.sync(entries) { e -> dev.visualpakku.desktop.studio.HostModuleContext(e.module.descriptor, env, session.services, session.scopeFor(e.id)) }
        val releases = dev.visualpakku.desktop.ui.studio.ReleaseActions(
            listOf(dev.visualpakku.core.studio.release.Release("1.0.0", "v1.0.0", 1_764_000_000_000, "### Added\n- Sodium\n- Lithium")),
            dev.visualpakku.core.studio.release.ReleaseChanges(listOf("Iris"), listOf("Lithium"), listOf("Sodium"), 3), 1,
            release = { _, _ -> null }, openInLibrary = {})
        val host = dev.visualpakku.desktop.ui.studio.StudioHost(entries, session, onAddMod = { dev.visualpakku.studio.api.AddModResult.Added }, releases = releases)
        val sel = PackSelection(studio = host)
        render("studio-home.png", details) {
            dev.visualpakku.desktop.ui.studio.StudioHome(listOf(dev.visualpakku.desktop.state.PackListItem.Loaded(details.summary, 0L)), emptyList(), {}, {}, {}, {})
        }
        render("build-mods.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), selection = sel) }
        dir.resolve("options.txt").toFile().writeText("version:3955\nrenderDistance:12\nguiScale:3\nresourcePacks:[\"vanilla\",\"file/Faithful 32x.zip\"]\nkey_key.jump:key.keyboard.space\nkey_key.sprint:key.keyboard.left.control\nkey_key.zoomify.zoom:key.keyboard.left.control\nkey_key.inventory:key.keyboard.e\n")
        render("build-defaults.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:defaults", selection = sel) }
        dir.resolve("visualpakku").toFile().mkdirs()
        dir.resolve("visualpakku/kubejs-rules.json").toFile().writeText(dev.visualpakku.core.studio.kubejs.KubeRules(
            recipes = listOf(dev.visualpakku.core.studio.kubejs.RecipeRule.Remove(dev.visualpakku.core.studio.kubejs.RecipeFilter(output = "minecraft:hopper")),
                dev.visualpakku.core.studio.kubejs.RecipeRule.Shaped("minecraft:hopper", 1, listOf("A A", "ABA", " A "), mapOf("A" to "minecraft:iron_ingot", "B" to "#c:chests"))),
            tags = listOf(dev.visualpakku.core.studio.kubejs.TagEdit("c:ingots/copper", add = listOf("create:copper_sheet"))),
            hidden = listOf("create:copper_sheet")).encode())
        render("build-kubejs.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:kubejs", selection = sel) }
        val q = dir.resolve("config/ftbquests/quests").toFile().also { it.resolve("chapters").mkdirs(); it.resolve("lang").mkdirs() }
        q.resolve("data.snbt").writeText("{\n\tversion: 13\n}\n")
        q.resolve("chapters/getting_started.snbt").writeText("{\n\tfilename: \"getting_started\"\n\tid: \"511D73FD41D418AB\"\n\torder_index: 0\n\tquests: [\n" +
            listOf(Triple("29B8A7C58BE20CB8", -3.0 to 0.0, null), Triple("00989B14B024EF72", -1.5 to 0.0, "29B8A7C58BE20CB8"),
                Triple("1A2B3C4D5E6F7081", 0.0 to -1.0, "00989B14B024EF72"), Triple("2A2B3C4D5E6F7082", 0.0 to 1.0, "00989B14B024EF72")).joinToString("") { (id, xy, dep) ->
                "\t\t{\n" + (dep?.let { "\t\t\tdependencies: [\"$it\"]\n" } ?: "") + "\t\t\tid: \"$id\"\n\t\t\ttasks: [{\n\t\t\t\tid: \"${id.reversed()}\"\n\t\t\t\titem: \"minecraft:oak_log\"\n\t\t\t\ttype: \"item\"\n\t\t\t}]\n\t\t\tx: ${xy.first}d\n\t\t\ty: ${xy.second}d\n\t\t}\n"
            } + "\t]\n}\n")
        q.resolve("lang/en_us.snbt").writeText("{\n\tchapter.511D73FD41D418AB.title: \"&aGetting Started\"\n\tquest.00989B14B024EF72.title: \"Crafting Table\"\n\tquest.1A2B3C4D5E6F7081.title: \"Tools\"\n\tquest.29B8A7C58BE20CB8.title: \"Wood\"\n\tquest.2A2B3C4D5E6F7082.title: \"Shelter\"\n}\n")
        render("build-quests.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:ftbquests", selection = sel) }
        render("studio-dashboard.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = null, selection = sel) }
        render("studio-releases.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:__releases", selection = sel) }
        render("studio-modules.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:__modules", selection = sel) }
        render("build-identity.png", details) { PackScreen(PackState.Success(details), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:identity", selection = sel) }

        // the same pack with KubeJS and FTB Quests in it: the editors unlocked
        fun mod(id: String, platform: Platform, slug: String) = dev.visualpakku.core.model.ProjectEntry(id, id, mapOf(platform to slug), ProjectKind.MOD, Side.BOTH, emptySet(), "$id.jar", null, false, emptySet(), emptySet())
        val full = details.copy(projects = details.projects + mod("kubejs", Platform.MODRINTH, "kubejs") + mod("ftbquests", Platform.CURSEFORGE, "ftb-quests-forge") + mod("jei", Platform.MODRINTH, "jei"))
        val items = dev.visualpakku.core.studio.items.ItemIndex(setOf("minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:diamond", "minecraft:stick", "minecraft:oak_planks",
            "minecraft:hopper", "minecraft:chest", "minecraft:redstone", "minecraft:copper_ingot", "minecraft:diamond_pickaxe", "minecraft:iron_pickaxe", "create:andesite_casing",
            "create:cogwheel", "create:copper_sheet", "create:shaft", "create:brass_ingot"), setOf("c:chests", "c:ingots/copper"))
        val env2 = dev.visualpakku.desktop.studio.StudioEnv().apply {
            this.details = full
            effectiveText = { rel -> dir.resolve(rel).toFile().takeIf { it.isFile }?.readText() }
            stage = {}; unstage = {}; showChanges = {}; openUrl = {}; notify = { _, _ -> }
            itemIndex = { items }
            addMod = { dev.visualpakku.studio.api.AddModResult.Added }
            availability = { reqs -> dev.visualpakku.core.studio.StudioCatalog.availability(reqs, full.summary, full.projects, emptyMap()) }
        }
        val entries2 = dev.visualpakku.desktop.studio.ModuleRules.entries(all, dev.visualpakku.desktop.studio.BuiltInModules.ids, full, emptyMap(), dev.visualpakku.desktop.studio.BuiltInModules.ids)
        val session2 = dev.visualpakku.desktop.studio.ModuleSession()
        session2.sync(entries2) { e -> dev.visualpakku.desktop.studio.HostModuleContext(e.module.descriptor, env2, session2.services, session2.scopeFor(e.id)) }
        val sel2 = PackSelection(studio = dev.visualpakku.desktop.ui.studio.StudioHost(entries2, session2, onAddMod = { dev.visualpakku.studio.api.AddModResult.Added }, releases = releases))
        render("editor-recipes.png", full) { PackScreen(PackState.Success(full), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:kubejs", selection = sel2) }
        render("editor-quests.png", full) { PackScreen(PackState.Success(full), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = "studio:ftbquests", selection = sel2) }
        render("editor-pack.png", full) { PackScreen(PackState.Success(full), UpdatesState.NotChecked, emptySet(), noActions, emptyMap(), initialTab = null, selection = sel2) }
    }
}
