package dev.visualpakku.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.importing.ImportRequest
import dev.visualpakku.core.importing.PakkuImporter
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.state.PackState
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.test.Test

/**
 * The README's screenshots, from real public Modrinth modpacks (not anyone's own pack), at 2x.
 *
 *   README_PACKS=<dir with <slug>.mrpack and <slug>.png> ./gradlew :desktop:test --tests '*ReadmeScreenshots*'
 *
 * Writes the PNGs into docs/screenshots. Skipped without README_PACKS.
 */
class ReadmeScreenshots {
    private val packsDir = System.getenv("README_PACKS")?.let(Path::of)
    private val repo = PakkuPackRepository()
    private val metadata by lazy { dev.visualpakku.core.meta.ModrinthMetadataService(packsDir!!.resolve("meta")) }
    private val out = File(System.getProperty("readmeShotsDir") ?: "docs/screenshots").apply { mkdirs() }
    private val noActions = PackScreenActions({}, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, {}, project = ProjectActions({ _, _ -> }, {}, {}, onPin = { _, _ -> }))

    /** Imports `<slug>.mrpack` once (kept for reruns), with its configs and the project's icon. */
    private fun imported(slug: String): PackDetails = runBlocking {
        val dir = packsDir!!.resolve("imported").resolve(slug)
        if (!dir.resolve("pakku.json").exists()) {
            PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
            val importer = PakkuImporter(hasCurseForgeKey = { false })
            val preview = (importer.analyzeFile(packsDir.resolve("$slug.mrpack")) as Outcome.Ok).value
            println("$slug: ${preview.recognized.size} projects, ${preview.localFiles.size} local, folders ${preview.folders.map { it.name }}")
            val id = importer.import(ImportRequest(preview.token, dir.parent.also { Files.createDirectories(it) }, slug, preview.suggestedName,
                preview.folders.map { it.name }.toSet()))
            check(id is Outcome.Ok) { "import $slug: $id" }
            dev.visualpakku.core.library.PackIcon.set(dir, packsDir.resolve("$slug.png"))
        }
        (repo.loadDetails(PackId.of(dir)) as Outcome.Ok).value
    }

    @Test
    fun `readme screenshots`() {
        if (packsDir == null) return
        val main = imported("better-mc-fabric-bmc2")
        val others = listOf(imported("cobbleverse"), imported("vanilla-perfected"))
        val meta = runBlocking { metadata.metadata(main.projects) }
        val now = System.currentTimeMillis()

        val list = PackListState.Success(listOf(
            PackListItem.Loaded(main.summary, now - 40 * 60_000),
            PackListItem.Loaded(others[0].summary, now - 86_400_000L * 2),
            PackListItem.Loaded(others[1].summary, now - 86_400_000L * 9),
        ))
        rail = list
        shot("home.png", null) {
            HomeScreen(list, mapOf(main.summary.id to 2), {}, {}, {},
                links = mapOf(main.summary.id to HomeLink(dev.visualpakku.core.instances.LauncherKind.PRISM, "Better MC", null, launchesDirectly = true),
                    others[0].summary.id to HomeLink(dev.visualpakku.core.instances.LauncherKind.MODRINTH_APP, "COBBLEVERSE", null, launchesDirectly = false)),
                onPlay = {}, updateCounts = mapOf(main.summary.id to 12))
        }
        selected = main.summary.id
        shot("pack.png", main.summary.name) {
            PackScreen(PackState.Success(main), UpdatesState.NotChecked, emptySet(), noActions, meta)
        }
        shot("configs.png", main.summary.name, settleMs = 4000) {
            PackScreen(PackState.Success(main), UpdatesState.NotChecked, emptySet(), noActions, meta, initialTab = "CONFIGS",
                selection = PackSelection(initialConfigFocus = main.projects.first { it.name == "Farmer's Delight Refabricated" }.id))
        }
        val graph = runBlocking { metadata.dependencies(main.projects) }
        // a mod with a few libraries around it reads better than all 335 at once
        val focus = System.getenv("README_GRAPH_FOCUS")?.let { n -> main.projects.first { it.name == n } }
            ?: main.projects.maxBy { p -> graph.of(p.id).count { it.installedEntryId != null } }
        println("graph focus: ${focus.name} (${graph.of(focus.id).size} dependencies)")
        shot("graph.png", main.summary.name, settleMs = 4000) {
            PackScreen(PackState.Success(main), UpdatesState.NotChecked, emptySet(), noActions, meta, initialTab = "GRAPH",
                selection = PackSelection(graph, selected = null, initialGraphFocus = focus.id))
        }
        // an upload that would put mods online whose own license doesn't allow sharing (example files)
        shot("upload-check.png", main.summary.name) {
            PackScreen(PackState.Success(main), UpdatesState.NotChecked, emptySet(), noActions, meta)
            UploadCheckDialog(dev.visualpakku.core.share.UploadGuard.Request(main.summary.id.path, "https://github.com/steve/better-mc.git",
                dev.visualpakku.core.share.RepoVisibility(dev.visualpakku.core.share.Visibility.PUBLIC), dev.visualpakku.core.share.UploadDecision.BLOCK,
                listOf(
                    dev.visualpakku.core.share.SharedFile(".pakku/overrides/mods/examplemod-1.0.jar", "a", dev.visualpakku.core.share.Sharing.NotShareable("All Rights Reserved")),
                    dev.visualpakku.core.share.SharedFile(".pakku/overrides/mods/exampleassets-2.3.jar", "b", dev.visualpakku.core.share.Sharing.NotShareable(null)),
                ))) {}
        }
        // Debug: an instance whose game crashed (a real NeoForge crash report, example mod jars), the likely cause named
        run {
            val game = Files.createTempDirectory("instance")
            val mods = Files.createDirectories(game.resolve("mods"))
            jar(mods, "reeses.jar", "reeses_sodium_options", "Reese's Sodium Options")
            jar(mods, "soapi.jar", "sodiumoptionsapi", "Sodium Options API")
            jar(mods, "sodium.jar", "sodium", "Sodium")
            Files.createDirectories(game.resolve("crash-reports")).resolve("crash-2026-12-05_13.37.22-fml.txt").toFile()
                .writeText(javaClass.getResource("/neoforge-loading.txt")!!.readText())
            Files.createDirectories(game.resolve("logs")).resolve("latest.log").toFile().writeText("[14:05:20] [main/INFO]: Loading Minecraft\n")
            val inst = dev.visualpakku.core.instances.GameInstance(dev.visualpakku.core.instances.LauncherKind.PRISM, main.summary.name, game, game)
            shot("debug.png", main.summary.name, settleMs = 5000) {
                val switcher = rememberModSwitcher(inst, 0) {}
                CompositionLocalProvider(LocalModSwitcher provides switcher) { switcher?.let { DebugScreen(it, main, {}, {}, {}, {}) } }
            }
        }
        // the change list's review step: a mod added, one made client-only, one removed, a config edited
        run {
            val emf = main.projects.first { it.name.contains("Entity Model Features") }
            val gone = main.projects.first { it.name == "Advanced Netherite" }
            val jade = dev.visualpakku.core.model.SearchHit("nvQzSEkH", "Jade 🔍", "", "", null, 0,
                mapOf(dev.visualpakku.core.model.Platform.MODRINTH to "jade"), null, emptyList())
            val changes = listOf(
                dev.visualpakku.core.changes.Change.Add(jade, dev.visualpakku.core.model.ProjectKind.MOD, key = "add:jade"),
                dev.visualpakku.core.changes.Change.SetSide(emf.id, emf.name, dev.visualpakku.core.model.Side.BOTH),
                dev.visualpakku.core.changes.Change.Remove(gone.id, gone.name, setOf(gone.id)),
            )
            val runner = dev.visualpakku.core.changes.ChangesetRunner(repo, dev.visualpakku.core.pakku.PakkuPackEditor(repo), dev.visualpakku.core.pakku.PakkuProjectInstaller())
            val staged = runBlocking { (runner.stage(main.summary.id, changes) as Outcome.Ok).value }
            shot("review.png", main.summary.name) {
                ChangesScreen(main, changes, dev.visualpakku.desktop.state.ReviewState.Ready(staged), true, {}, {}, {}, {}, {}, {}, {}, {}, {})
            }
            runner.discard(staged.token)
        }
    }

    /** A mod jar with just enough metadata for its id and name. */
    private fun jar(dir: Path, file: String, id: String, name: String) {
        java.util.zip.ZipOutputStream(Files.newOutputStream(dir.resolve(file))).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("META-INF/neoforge.mods.toml"))
            z.write("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"$id\"\nversion=\"1.0\"\ndisplayName=\"$name\"\n".toByteArray())
            z.closeEntry()
        }
    }

    /** The packs in the rail, and which one is open. */
    private var rail: PackListState = PackListState.Success(emptyList())
    private var selected: PackId? = null

    /** One screen at 2x, with the app's rail, top bar and footer, after icons had time to load. */
    private fun shot(name: String, packName: String?, settleMs: Long = 3000, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width = 2640, height = 1720, density = Density(2f)) {
            CompositionLocalProvider(LocalMetadata provides metadata) {
                VisualPakkuTheme {
                    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        NavRail(rail, if (packName == null) null else selected, {}, {}, {})
                        Column(Modifier.weight(1f).fillMaxSize()) {
                            TopBar(packName, 0, {}, {}, {}, {}, null, showSettings = false)
                            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                            Footer(onOpenUrl = {})
                        }
                    }
                }
            }
        }
        var t = 0L
        while (t < settleMs) { scene.render(t * 1_000_000); t += 100; Thread.sleep(40) }
        val image = scene.render(settleMs * 1_000_000)
        scene.close()
        out.resolve(name).writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("wrote ${out.resolve(name)}")
    }
}
