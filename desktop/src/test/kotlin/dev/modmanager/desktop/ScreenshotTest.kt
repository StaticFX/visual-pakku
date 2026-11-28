package dev.modmanager.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.modmanager.core.Outcome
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
    private val noActions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, ProjectActions({ _, _ -> }, {}, {}))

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
        render("main.png", details) { PackScreen(PackState.Success(details), updates, emptySet(), noActions) }
        // only the interesting cards: updated, local, server-only
        val subset = details.copy(projects = details.projects.filter { it.isLocal || it.id == sodium.id || it.side == Side.SERVER })
        render("cards.png", subset) { PackScreen(PackState.Success(subset), updates, emptySet(), noActions) }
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

    private fun render(fileName: String, details: PackDetails, content: @Composable () -> Unit) {
        val listState = PackListState.Success(listOf(PackListItem.Loaded(details.summary)))
        val scene = ImageComposeScene(width = 1320, height = 860, density = Density(1f)) {
            ModManagerTheme {
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) {
                        Sidebar(listState, details.summary.id, {}, {}, {}, {}, {}, curseForgeEnabled = false)
                        content()
                    }
                }
            }
        }
        val image = scene.render()
        scene.close()
        val out = File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(fileName)
        out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        assertTrue(out.length() > 10_000)
    }
}
