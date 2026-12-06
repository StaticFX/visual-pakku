package dev.visualpakku.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.visualpakku.core.MetadataService
import dev.visualpakku.core.PackEditor
import dev.visualpakku.core.ProjectInstaller
import dev.visualpakku.core.ProjectSearch
import dev.visualpakku.core.meta.ModrinthMetadataService
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import dev.visualpakku.core.search.PlatformSearch
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.catalog.HttpVersionCatalog
import dev.visualpakku.core.catalog.VersionCatalog
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.export.PackExporter
import dev.visualpakku.core.importing.PakkuImporter
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.sync.InstanceSyncer
import dev.visualpakku.core.library.PackLibrary
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.desktop.state.AppEvents
import dev.visualpakku.desktop.state.NewPackViewModel
import dev.visualpakku.desktop.state.Operations
import dev.visualpakku.desktop.state.PackDialog
import dev.visualpakku.desktop.state.PackListViewModel
import dev.visualpakku.desktop.state.PackState
import dev.visualpakku.desktop.state.PackViewModel
import dev.visualpakku.desktop.state.PackChecks
import dev.visualpakku.core.checks.PackCheckCache
import dev.visualpakku.core.checks.PackFingerprint
import dev.visualpakku.core.share.RepoVisibility
import dev.visualpakku.core.share.ShareAcknowledgements
import dev.visualpakku.core.share.UploadGuard
import dev.visualpakku.core.share.Visibility
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.desktop.state.ChangesViewModel
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.changes.ChangesetRunner
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.desktop.i18n.I18n
import dev.visualpakku.desktop.i18n.Language
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import dev.visualpakku.desktop.state.SearchViewModel
import dev.visualpakku.desktop.state.SyncViewModel
import dev.visualpakku.desktop.state.ExportViewModel
import dev.visualpakku.desktop.state.ImportViewModel
import dev.visualpakku.desktop.state.OnboardingViewModel
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.*
import dev.visualpakku.desktop.ui.studio.StudioHome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.nio.file.Path
import kotlin.io.path.createDirectories
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.window.WindowPosition
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.changes.ChangeStore
import dev.visualpakku.core.changes.ProjectChange
import dev.visualpakku.core.compat.PackCompat
import dev.visualpakku.core.config.AppDirs
import dev.visualpakku.core.config.InstanceOptions
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.git.GitCli
import dev.visualpakku.core.git.GitHubClient
import dev.visualpakku.core.curseforge.CurseForgeAppData
import dev.visualpakku.core.git.GitHubRepo
import dev.visualpakku.core.git.GitStatus
import dev.visualpakku.core.git.PackGit
import dev.visualpakku.core.importing.ModpackBrowser
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.issues.IgnoredIssues
import dev.visualpakku.core.issues.IssueFix
import dev.visualpakku.core.issues.IssueKind
import dev.visualpakku.core.issues.IssueSeverity
import dev.visualpakku.core.issues.PackIssue
import dev.visualpakku.core.issues.PackIssues
import dev.visualpakku.core.issues.PendingPreview
import dev.visualpakku.core.launchers.LauncherControl
import dev.visualpakku.core.launchers.LauncherState
import dev.visualpakku.core.library.ModUpdateCache
import dev.visualpakku.core.library.PackIcon
import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.local.ModMetadata
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchQuery
import dev.visualpakku.core.resync.PackResync
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import dev.visualpakku.core.search.GitHubReleases
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.core.sync.FileHashCache
import dev.visualpakku.core.sync.InstanceDuplicates
import dev.visualpakku.core.sync.InstanceEdits
import dev.visualpakku.core.update.Updater
import dev.visualpakku.desktop.state.CompatState
import dev.visualpakku.desktop.state.CurseForgeBrowseViewModel
import dev.visualpakku.desktop.state.GitHubAccount
import dev.visualpakku.desktop.state.GitHubSession
import dev.visualpakku.desktop.state.GitViewModel
import dev.visualpakku.desktop.state.InstanceCheckViewModel
import dev.visualpakku.desktop.state.LoginState
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.state.UpdateViewModel
import dev.visualpakku.desktop.state.UpdatesState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.ui.AppToast
import dev.visualpakku.desktop.ui.CacheDir
import dev.visualpakku.desktop.ui.CurseForgeBrowseModal
import dev.visualpakku.desktop.ui.DuplicateFixModal
import dev.visualpakku.desktop.ui.FolderPicker
import dev.visualpakku.desktop.ui.HomeLink
import dev.visualpakku.desktop.ui.InstanceCheckScreen
import dev.visualpakku.desktop.ui.InstanceSettings
import dev.visualpakku.desktop.ui.InstanceSettingsActions
import dev.visualpakku.desktop.ui.LocalCompat
import dev.visualpakku.desktop.ui.LocalGoHome
import dev.visualpakku.desktop.ui.LocalLaunchers
import dev.visualpakku.desktop.ui.LocalNavAnimatedScope
import dev.visualpakku.desktop.ui.LocalOpenUpdates
import dev.visualpakku.desktop.ui.LocalOpenUrl
import dev.visualpakku.desktop.ui.LocalSharedTransitionScope
import dev.visualpakku.desktop.ui.PackFlowActions
import dev.visualpakku.desktop.ui.PackFlowState
import dev.visualpakku.desktop.ui.PackMorph
import dev.visualpakku.desktop.ui.PakkuSettingsActions
import dev.visualpakku.desktop.ui.PlayTodo
import dev.visualpakku.desktop.ui.SaveVersionScreen
import dev.visualpakku.desktop.ui.SettingsScreen
import dev.visualpakku.desktop.ui.SourceSearch
import dev.visualpakku.desktop.ui.UpdateChip
import dev.visualpakku.desktop.ui.describeIssue
import dev.visualpakku.desktop.ui.rankSources
import dev.visualpakku.desktop.ui.sourceQueries
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Taskbar
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.net.ssl.SSLContext
import javax.swing.JOptionPane
import kotlin.system.exitProcess
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/** Wires core services. The desktop module only sees core's interfaces and models. */
class AppContainer(initial: AppConfig = AppConfig.load()) {
    private val _config = MutableStateFlow(initial)
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    init { PakkuBootstrap.configure(initial) }

    val settings = SettingsStore(initial.dataDir)
    val repository: PackRepository = PakkuPackRepository()
    val editor: PackEditor = PakkuPackEditor(repository)
    val catalog: VersionCatalog = HttpVersionCatalog()
    val search: ProjectSearch = PlatformSearch { _config.value.curseForgeApiKey }
    val installer: ProjectInstaller = PakkuProjectInstaller { _config.value.hasCurseForgeKey }
    val manualDownloads = ManualDownloads(initial.dataDir.resolve("curseforge-downloads"))
    val resync = PackResync({ InstanceDiscovery().curseForgeInstanceDirs() }, search, manualDownloads) { _config.value.hasCurseForgeKey }
    val metadata: MetadataService = ModrinthMetadataService(initial.dataDir.resolve("cache"))
    val discovery = InstanceDiscovery()
    /** CurseForge files the user downloaded in the browser (authors who block other apps). */
    val launchers = LauncherControl()
    /** Updating an instance also puts the user's keybinds (and the pack's own) into it. */
    val syncer = InstanceSyncer(manualDownloads, launchers) { id -> settings.read().keybindsFor(id) }
    val exporter = PackExporter()
    val importer = PakkuImporter(manualDownloads) { _config.value.hasCurseForgeKey }
    val modpacks = ModpackBrowser { _config.value.curseForgeApiKey }
    /** Keeps packs based on a public modpack up to date with it. */
    val baseUpdater = dev.visualpakku.core.base.BaseUpdater(modpacks, repository, initial.dataDir.resolve("base-updates")) { _config.value.hasCurseForgeKey }
    /** Tokens (GitHub, other Git servers) in the operating system's password store. */
    val secrets: SecretStore = SecretStore.forThisComputer(initial.dataDir)
    /** Every pack's change list, kept between starts. */
    val changeStore = ChangeStore(initial.dataDir.resolve("changes.json"))
    /** The installed git, looked for once (it runs a process); null if there's none. Used for SSH remotes. */
    val gitCli: GitCli? by lazy { GitCli.detect() }
    /** The signed-in GitHub token (set once the account is there), to ask whether a repository is private. */
    var githubToken: () -> String? = { null }
    /** Files that state they can't be shared don't go to public repositories; private ones need the user's confirmation. */
    val uploadGuard = UploadGuard(::visibilityOf, ShareAcknowledgements(initial.dataDir.resolve("share-confirmations.jsonl")))
    val packGit = PackGit(cli = { gitCli }, uploadGuard = uploadGuard, optedOut = ::optedOutOnCurseForge)

    /** Asked on every upload, never remembered: a repository can turn public any time. */
    private suspend fun visibilityOf(url: String): RepoVisibility {
        val host = GitHubAccount.hostOf(url)
        val full = GitHubClient.fullNameOf(url)
        if (host != "github.com" || full == null) return RepoVisibility(Visibility.UNKNOWN,
            tr("Visual Pakku can't tell whether repositories on ${host ?: "this server"} are public, so it treats this one as public.",
                "Visual Pakku kann nicht erkennen, ob Repositories auf ${host ?: "diesem Server"} öffentlich sind, und behandelt dieses wie ein öffentliches."))
        return when (val r = github.isPrivate(githubToken(), full)) {
            is Outcome.Ok -> RepoVisibility(if (r.value) Visibility.PRIVATE else Visibility.PUBLIC)
            is Outcome.Failure -> RepoVisibility(Visibility.UNKNOWN,
                tr("GitHub didn't say whether $full is public (${r.error.message}), so it's treated as public.",
                    "GitHub hat nicht beantwortet, ob $full öffentlich ist (${r.error.message}), deshalb wird es wie ein öffentliches behandelt."))
        }
    }

    /** CurseForge app data per file SHA-1, read at most once a minute. */
    @Volatile private var curseForgeIndex: Pair<Long, Map<String, CurseForgeAppData.Addon>>? = null
    private fun optedOutOnCurseForge(sha1: String): Boolean? {
        val now = System.currentTimeMillis()
        val idx = curseForgeIndex?.takeIf { now - it.first < 60_000 }?.second
            ?: CurseForgeAppData.index(discovery.curseForgeInstanceDirs()).also { curseForgeIndex = now to it }
        return idx[sha1.lowercase()]?.allowModDistribution?.not()
    }
    val github = GitHubClient { AppConfig.githubClientId(dataDir = initial.dataDir) }
    val library = PackLibrary(initial.dataDir)
    /** The last mod update check per pack. */
    val modUpdates = ModUpdateCache(initial.dataDir.resolve("mod-updates"))
    /** Jars of packs and their updates, read to see which updates break other mods. */
    /** Checksums of unchanged files are remembered across starts, so opening a pack doesn't re-read every jar. */
    val hashCache = FileHashCache(initial.dataDir.resolve("hash-cache").resolve("sha1.tsv"))
        .also { FileHashCache.shared = it }
    val packCompat = PackCompat(initial.dataDir.resolve("jar-cache"), infoDir = initial.dataDir.resolve("mod-info"))
    /** The background checks' results per pack (better sources, problems, the linked instance). */
    val checkCache = PackCheckCache(initial.dataDir.resolve("pack-checks"))
    /** Every pack's checks, run in the background from the start on. */
    val checks = PackChecks(checkCache, modUpdates,
        analyzeSources = { id -> resync.analyze(id) }, projectsOf = resync::projectsOf, restoreProjects = resync::restore,
        checkUpdatesNow = { id -> editor.checkUpdates(id) }, autoCheckUpdates = { settings.read().autoCheckModUpdates },
        warm = { id -> warm(id) })

    /** The pack's problems as the Problems screen shows them: files downloaded by hand and ignored problems left out. */
    suspend fun packIssues(d: PackDetails, g: DependencyGraph, downloadJars: Boolean = false,
                           updated: Map<String, dev.visualpakku.core.compat.PackMod> = emptyMap()): List<PackIssue> = withContext(Dispatchers.Default) {
        // what the mod files require, from the linked instance's jars (or downloaded ones): finds what the platforms don't list
        val gameDir = settings.read().syncTargets[d.summary.id.value]?.let { root -> withContext(Dispatchers.IO) { discovery.inspect(Path.of(root)) }?.gameDir }
        val fromJars = runCatching { packCompat.packMods(d.summary.id.path, gameDir, downloadJars) }.getOrNull()
            ?.let { PackIssues.fromJars(d, it, g, updated) }.orEmpty()
        (PackIssues.analyze(d, g) + fromJars).filterNot { i ->
            i.kind == IssueKind.MANUAL_DOWNLOAD && i.entryIds.singleOrNull()?.let(d::projectById)
                ?.let { ManualDownloads.forProject(it) }?.let { manualDownloads.cached(it) } != null
        }
    }

    fun storeProblems(id: PackId, issues: List<PackIssue>) {
        val ignored = IgnoredIssues.read(id.path).map { it.key }.toSet()
        val shown = issues.filterNot { it.key in ignored }
        checkCache.writeProblems(id, PackCheckCache.Problems(PackFingerprint.of(id.path),
            shown.count { it.severity == IssueSeverity.ERROR }, shown.count { it.severity == IssueSeverity.WARNING }))
    }

    /** What the linked instance is compared at: the pack, the instance's folders, whether configs go along. */
    /**
     * Puts [packId]'s keybinds into [inst] now (the old options.txt goes to the instance's backups).
     * Never while the game runs from it: Minecraft writes its settings when it closes.
     */
    fun applyKeybinds(packId: String, inst: GameInstance): dev.visualpakku.core.keybinds.KeybindSync.Report {
        if (launchers.gameRunning(inst)) return dev.visualpakku.core.keybinds.KeybindSync.Report(skipped = tr(
            "Minecraft is running from ${inst.name}. Close the game first, then apply again.",
            "Minecraft läuft gerade aus ${inst.name}. Schließe zuerst das Spiel, dann erneut anwenden."))
        // one backup folder per day: many small changes keep the day's first options.txt
        val day = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
        return dev.visualpakku.core.keybinds.KeybindSync.apply(inst.gameDir, settings.read().keybindsFor(packId), inst.loader,
            inst.gameDir.resolve(".visualpakku/backup/keys-$day"))
    }

    /** [applyKeybinds] for every linked instance; one line on how it went. */
    fun applyKeybindsEverywhere(): String {
        var done = 0
        val skipped = mutableListOf<String>()
        for ((packId, root) in settings.read().syncTargets) {
            val inst = discovery.inspect(Path.of(root)) ?: continue
            val r = runCatching { applyKeybinds(packId, inst) }.getOrElse { CoreLog.caught(it); skipped += inst.name; continue }
            when {
                r.skipped != null -> skipped += inst.name
                r.wrote -> done++
            }
        }
        return buildString {
            append(if (done == 0) tr("Every game config already has its keybinds.", "Jede Spiel-Config hat ihre Keybinds schon.")
                else trn(done, "Keybinds written to 1 game config.", "Keybinds written to $done game configs.", "Keybinds in 1 Spiel-Config geschrieben.", "Keybinds in $done Spiel-Configs geschrieben."))
            if (skipped.isNotEmpty()) append(tr(" Skipped (game running or no game config yet): ", " Übersprungen (Spiel läuft oder noch keine Spiel-Config): ") + skipped.joinToString(", "))
        }
    }

    fun instanceFingerprint(id: PackId, gameDir: Path, syncConfigs: Boolean): String {
        fun stamp(p: Path) = runCatching { Files.getLastModifiedTime(p).toMillis() }.getOrDefault(0L)
        return PackFingerprint.of(id.path) + "|" + gameDir + "|" + listOf("", "mods", "resourcepacks", "shaderpacks", "config")
            .joinToString(",") { stamp(gameDir.resolve(it)).toString() } + "|" + syncConfigs
    }

    /** The local part of a pack's checks: mod info and icons, problems, the linked instance. */
    private suspend fun warm(id: PackId) {
        val d = (repository.loadDetails(id) as? Outcome.Ok)?.value ?: return
        val meta = metadata.metadata(d.projects)
        val graph = metadata.dependencies(d.projects)
        storeProblems(id, packIssues(d, graph))
        // icons are kept on disk for good: only new ones are downloaded, one after the other
        meta.values.mapNotNull { it.iconUrl }.distinct().forEach { metadata.icon(it) }
        val s = settings.read()
        val root = s.syncTargets[id.value]
        if (root == null) { checkCache.writeInstance(id, null); checks.changed(); return }
        val inst = withContext(Dispatchers.IO) { discovery.inspect(Path.of(root)) } ?: run { checks.changed(); return }
        val configs = s.instanceOptions[id.value]?.syncConfigs ?: true
        val fp = instanceFingerprint(id, inst.gameDir, configs)
        if (checkCache.read(id).instance?.fingerprint != fp) {
            (syncer.plan(d.summary, inst, configs) as? Outcome.Ok)?.value?.let { plan ->
                syncer.discard(plan.token)
                val onlyInGame = plan.unmanaged.count { f -> f.substringAfterLast('.').lowercase() in setOf("jar", "zip") }
                checkCache.writeInstance(id, PackCheckCache.Instance(fp, inst.name, plan.pendingCount, onlyInGame))
            }
        }
        checks.changed()
    }
    val events = AppEvents()
    val operations = Operations()
    val updater = Updater()
    /** Downloaded installers; cleared at the next start (by then the update is installed or abandoned). */
    val updateDir: Path = initial.dataDir.resolve("updates").also { dir ->
        runCatching { if (Files.isDirectory(dir)) Files.list(dir).use { s -> s.forEach { Files.deleteIfExists(it) } } }
    }

    fun defaultPackDir(): Path = settings.read().defaultPackDir?.let(Path::of)
        ?: Path.of(System.getProperty("user.home"), "Visual Pakku")

    suspend fun saveCurseForgeKey(key: String) {
        settings.write(settings.read().copy(curseForgeApiKey = key.ifBlank { null }))
        val reloaded = AppConfig.load(dataDir = _config.value.dataDir)
        PakkuBootstrap.configure(reloaded)
        _config.value = reloaded
    }
}

fun main(args: Array<String>) {
    // Before AWT starts: the name macOS shows in the menu bar and dock (also when not packaged).
    System.setProperty("apple.awt.application.name", "Visual Pakku")
    // Started in the background (e.g. by a script while you're in a game): as an "UI element" macOS
    // doesn't activate the app, so it can't take focus. Must be set before AWT starts.
    if (System.getenv("VISUALPAKKU_BACKGROUND") == "1") System.setProperty("apple.awt.UIElement", "true")
    AppDirs.migrateLegacy()
    AppLog.install(AppDirs.dataDir())
    UiStallWatchdog.start()
    val container = try {
        AppContainer().also { if ("--smoke-test" in args) smokeTest() }
    } catch (e: Throwable) {
        startupFailed(e)
    }
    // Dock/taskbar icon also when running unpackaged (gradle run); packaged builds get it from the installer.
    val appIcon = Thread.currentThread().contextClassLoader.getResourceAsStream("icons/app-512.png")?.use { ImageIO.read(it) }
    runCatching { if (appIcon != null && Taskbar.isTaskbarSupported()) Taskbar.getTaskbar().iconImage = appIcon }
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Visual Pakku",
            icon = appIcon?.let { BitmapPainter(it.toComposeImageBitmap()) },
            // a bit larger, centred on the screen, never bigger than nine tenths of it
            state = rememberWindowState(
                position = WindowPosition(Alignment.Center),
                size = run {
                    val screen = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
                    val w = screen?.let { minOf(1480, (it.width * 0.9).toInt()) } ?: 1480
                    val h = screen?.let { minOf(960, (it.height * 0.9).toInt()) } ?: 960
                    DpSize(w.dp, h.dp)
                },
            ),
        ) {
            // Native window background: without it, resizes and screen transitions flash white.
            LaunchedEffect(Unit) { window.background = AppTheme.windowBackground }
            // smaller than this the pack screen gets cramped; below it the layout still adapts down to it
            LaunchedEffect(Unit) { window.minimumSize = Dimension(960, 640) }
            // Started in the background (e.g. from a script while you're working): don't grab focus.
            if (System.getenv("VISUALPAKKU_BACKGROUND") == "1") {
                remember { window.isAutoRequestFocus = false }
                // tells a launcher script the window is up, so it can hand focus back right then
                LaunchedEffect(Unit) { delay(300); println("VISUALPAKKU_WINDOW_SHOWN"); System.out.flush() }
            }
            App(container, window, onQuit = ::exitApplication)
        }
    }
}

/**
 * `--smoke-test`: start everything up to the first frame (config, Pakku, Skia's native library,
 * fonts), then exit 0. The release workflow runs the packaged app this way on every OS.
 */
private fun smokeTest(): Nothing {
    val surface = Surface.makeRasterN32Premul(16, 16)
    surface.canvas.drawRect(Rect.makeWH(8f, 8f), Paint())
    surface.close()
    // JGit round trip (init, commit, clone): needs modules like java.management in the bundled runtime
    PackGit.selfTest()
    // TLS and the HTTP clients used for Modrinth, CurseForge and GitHub
    SSLContext.getDefault().createSSLEngine()
    HttpClient.newHttpClient()
    println("SMOKE TEST OK (Visual Pakku ${dev.visualpakku.core.update.AppVersion.current})")
    System.out.flush()
    exitProcess(0)
}

/** The app couldn't start: log it and tell the user where the log is, instead of vanishing. */
private fun startupFailed(e: Throwable): Nothing {
    System.err.println("Startup failed:")
    e.printStackTrace()
    System.err.flush()
    if (!GraphicsEnvironment.isHeadless()) runCatching {
        JOptionPane.showMessageDialog(
            null,
            "Visual Pakku couldn't start:\n${e.javaClass.simpleName}: ${e.message}\n\nDetails are in the log:\n${AppLog.file ?: "(no log file)"}",
            "Visual Pakku", JOptionPane.ERROR_MESSAGE,
        )
    }
    exitProcess(1)
}

@Composable
fun App(container: AppContainer, window: ComposeWindow, onQuit: () -> Unit = {}) {
    // Language from settings (English first).
    remember { I18n.language = Language.entries.firstOrNull { it.code == container.settings.read().language } ?: Language.EN }

    val account = remember { GitHubAccount(container.settings, container.github, container.events, container.secrets) }
    container.githubToken = { account.session.value?.token }
    // GitHub releases (Add mods → GitHub) are read with the signed-in token, for its higher rate limit
    val gitHubSession by account.session.collectAsState()
    LaunchedEffect(gitHubSession?.token) { PakkuBootstrap.gitHubToken(gitHubSession?.token) }
    val gitHubReleases = remember { GitHubReleases { account.session.value?.token } }
    val packList = remember { PackListViewModel(container.repository, container.library, container.events) }
    lateinit var packRef: PackViewModel
    val changes = remember {
        ChangesViewModel(
            ChangesetRunner(container.repository, container.editor, container.installer, container.resync, container.baseUpdater), container.packGit, account, container.events,
            onApplied = { packRef.reloadAfterApply() },
            store = container.changeStore,
        )
    }
    val pack = remember {
        PackViewModel(container.repository, container.editor, container.metadata, container.installer, changes, container.events, container.operations,
            onSummaryChanged = { packList.reload() },
            updateCache = container.modUpdates, autoCheckUpdates = { container.settings.read().autoCheckModUpdates }, checks = container.checks,
            packCompat = container.packCompat,
            gameDirFor = { id -> container.settings.read().syncTargets[id.value]?.let { root -> withContext(Dispatchers.IO) { container.discovery.inspect(Path.of(root)) }?.gameDir } },
            manualDownloads = container.manualDownloads, catalog = container.catalog)
    }
    packRef = pack
    val loaderInfo by pack.loader.collectAsState()
    val appUpdate = remember { UpdateViewModel(container.updater, container.settings, container.updateDir) }
    LaunchedEffect(Unit) { appUpdate.checkOnStartup() }
    DisposableEffect(Unit) { onDispose { appUpdate.dispose() } }
    val updateState by appUpdate.state.collectAsState()
    val updateAutoCheck by appUpdate.autoCheck.collectAsState()
    DisposableEffect(Unit) { onDispose { packList.dispose(); pack.dispose(); changes.dispose(); account.dispose() } }

    val config by container.config.collectAsState()
    val listState by packList.state.collectAsState()
    val selected by packList.selected.collectAsState()
    val packState by pack.state.collectAsState()
    val updates by pack.updates.collectAsState()
    val busy by pack.busy.collectAsState()
    val packDialog by pack.dialog.collectAsState()
    val compatState by pack.compat.collectAsState()
    val meta by pack.meta.collectAsState()
    val deps by pack.deps.collectAsState()
    val selectedProject by pack.selected.collectAsState()
    val pakkuView by pack.pakku.collectAsState()
    val allChanges by changes.changes.collectAsState()
    val review by changes.review.collectAsState()
    val githubSession by account.session.collectAsState()
    val loginState by account.login.collectAsState()
    val currentDetails = (packState as? PackState.Success)?.details
    val packChanges = selected?.let { allChanges[it] }.orEmpty()
    // When each project was added, from the pack's git history (reloaded after changes and commits).
    val addedDates by produceState(emptyMap<String, Long>(), selected, packState, review::class) {
        value = selected?.let { (container.packGit.addedDates(it.path) as? Outcome.Ok)?.value }.orEmpty()
    }

    // The pack's git state: header chip ("3 uncommitted changes") and Share. Polled, so commits elsewhere show up too.
    var packGitStatus by remember { mutableStateOf<GitStatus?>(null) }
    // Local status every 5 s; every 3 min (and when the pack opens) also a fetch, so "new commits on
    // GitHub" shows up. Fetching only updates remote-tracking refs, never the pack's files.
    var gitRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(selected, packState, review::class, gitRefresh) {
        packGitStatus = null
        var lastFetch = 0L
        while (selected != null) {
            val now = System.currentTimeMillis()
            // the sign-in for this pack's server (never the GitHub token for another server)
            val remoteSession = packGitStatus?.remoteUrl?.let { account.sessionFor(it) }
            val fetch = remoteSession != null && now - lastFetch > 3 * 60_000
            val r = container.packGit.status(selected!!.path, fetch = fetch, token = remoteSession?.token)
            if (fetch) lastFetch = now
            packGitStatus = (r as? Outcome.Ok)?.value ?: packGitStatus
            // first round: we only now know whether there is a remote, so fetch right away
            if (lastFetch == 0L && packGitStatus?.remoteUrl?.let { account.sessionFor(it) } != null) continue
            delay(5_000)
        }
    }
    val packRemote = packGitStatus?.remoteUrl
    val tokenHosts by account.hosts.collectAsState()
    /** The sign-in for the selected pack's remote: GitHub's, or the token saved for its server. */
    val packSession = remember(githubSession, tokenHosts, packRemote) { account.sessionFor(packRemote) }
    // Better sources for local files / projects, looked up in the background when a pack opens or changes.
    // The library's background checks found them already (stored, also from the last run): shown at once,
    // then the running or a new check (only when the stored one is old or about an older pack).
    var sourcesPack by remember { mutableStateOf<PackId?>(null) }
    val packSources by produceState<ResyncResult?>(null, selected, packState) {
        if (sourcesPack != selected) { value = null; sourcesPack = selected }
        val id = selected ?: return@produceState
        if (packState !is PackState.Success) return@produceState
        // reads and hashes files: off the UI thread, or opening a pack stutters
        value = withContext(Dispatchers.IO) { container.checks.stored(id) }
        container.checks.sourcesFor(id).await()?.let { value = it }
    }
    // the library starts checking every pack once the window is up, the last opened first
    LaunchedEffect(Unit) { container.checks.startAll(container.library.entries().map { it.id }) }
    val linkSourcesIn: (PackId, List<ResyncFinding>) -> Unit = { id, list ->
        run {
            list.forEach { f ->
                changes.add(id, Change.Resync(f.key, resyncLabel(f),
                    projectId = when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId; is ResyncFinding.AlsoOnPlatform -> f.projectId }))
            }
            container.events.toast(trn(list.size, "1 link added to the planned changes.", "${list.size} links added to the planned changes.",
                "1 Verknüpfung zu den geplanten Änderungen hinzugefügt.", "${list.size} Verknüpfungen zu den geplanten Änderungen hinzugefügt."))
        }
    }
    val linkSources: (List<ResyncFinding>) -> Unit = { list -> selected?.let { linkSourcesIn(it, list) } }
    // an upload stopped on files that don't allow sharing, "Link to a source": what was found for them
    var uploadLinkReview by remember { mutableStateOf<Pair<PackId, List<ResyncFinding>>?>(null) }
    val uploadLinkRequest by container.uploadGuard.linkRequest.collectAsState()
    LaunchedEffect(uploadLinkRequest) {
        val (dir, paths) = uploadLinkRequest ?: return@LaunchedEffect
        container.uploadGuard.linkHandled()
        val id = PackId.of(dir)
        val ids = paths.map { LocalFiles.ID_PREFIX + it }.toSet()
        val found = container.checks.sourcesFor(id).await()?.findings.orEmpty()
            .filter { it is ResyncFinding.LocalFileOnPlatform && it.localId in ids }
        if (found.isEmpty()) container.events.toast(tr("No source found for these files yet. Right-click one in the list and pick \"Find on external sources\".",
            "Für diese Dateien wurde noch keine Quelle gefunden. Klicke eine in der Liste rechts an und wähle \"In externen Quellen suchen\"."))
        else uploadLinkReview = id to found
    }

    // Issues are recomputed whenever pack data or the dependency graph changes.
    // ignored problems are kept in the pack (shared via git)
    var ignoredIssues by remember(selected, packState) { mutableStateOf(selected?.let { IgnoredIssues.read(it.path) }.orEmpty()) }
    // analysed in the background (it walks the whole pack), not during composition
    // bumped when a file downloaded by hand was taken from the Downloads folder: its warning goes away
    var manualCollected by remember { mutableStateOf(0) }
    val compatUpdated = (pack.compat.collectAsState().value as? dev.visualpakku.desktop.state.CompatState.Ready)?.report?.updated.orEmpty()
    val allIssues by produceState<List<PackIssue>?>(null, packState, deps, manualCollected, compatUpdated) {
        val d = currentDetails; val g = deps
        // "download by hand" is done once its file is in the cache (the instance update and exports use it)
        value = if (d != null && g != null) container.packIssues(d, g, downloadJars = true, updated = compatUpdated).also { list ->
            withContext(Dispatchers.IO) { container.storeProblems(d.summary.id, list) }; container.checks.changed()
        } else null
    }
    val issues = remember(allIssues, ignoredIssues) { allIssues?.let { list -> val keys = ignoredIssues.map { it.key }.toSet(); list.filterNot { it.key in keys } } }
    val issueScope = rememberCoroutineScope()
    val ignoreIssue: (PackIssue) -> Unit = { issue ->
        selected?.let { id -> issueScope.launch { ignoredIssues = IgnoredIssues.ignore(id.path, issue) } }
    }
    val restoreIssue: (String) -> Unit = { key ->
        selected?.let { id -> issueScope.launch { ignoredIssues = IgnoredIssues.restore(id.path, key) } }
    }
    // What the staged side changes and removals would break (or fix), computed locally and live.
    val stagedPending = remember(allChanges, selected) { changes.pending(selected) }
    val pendingIssues = remember(packState, deps, stagedPending) {
        currentDetails?.let { d -> deps?.let { g -> PendingPreview.delta(d, g, stagedPending.sides, stagedPending.removed) } }
    }
    val pending = remember(stagedPending, pendingIssues) {
        stagedPending.copy(problemIds = pendingIssues?.introduced?.flatMap { it.entryIds }?.toSet().orEmpty())
    }

    var searchVm by remember { mutableStateOf<SearchViewModel?>(null) }
    var syncVm by remember { mutableStateOf<SyncViewModel?>(null) }
    var launcherExportVm by remember { mutableStateOf<dev.visualpakku.desktop.state.LauncherExportViewModel?>(null) }
    // the modpack the open pack is based on, and its newer versions (null while checking)
    var baseUpdateVm by remember { mutableStateOf<dev.visualpakku.desktop.state.BaseUpdateViewModel?>(null) }
    var packBase by remember { mutableStateOf<dev.visualpakku.core.base.BaseModpack?>(null) }
    var baseNewer by remember { mutableStateOf<List<dev.visualpakku.core.importing.ModpackVersion>?>(null) }
    var baseError by remember { mutableStateOf<String?>(null) }
    var baseCheck by remember { mutableStateOf(0) }
    // Studio: the maker's side, its own area; the packs bound to it are worked on there
    var studioArea by remember { mutableStateOf(false) }
    // Studio is parked behind a feature flag: without it no pack is a Studio project or release
    val studioOn = dev.visualpakku.core.config.Features.studio
    var studioProjects by remember { mutableStateOf(if (studioOn) container.settings.read().studioProjects.toSet() else emptySet()) }
    val roleScope = rememberCoroutineScope()
    val bindStudio: (PackId, Boolean) -> Unit = { id, on ->
        studioProjects = if (on) studioProjects + id.value else studioProjects - id.value
        val now = studioProjects.toList()
        roleScope.launch(Dispatchers.IO) { container.settings.write(container.settings.read().copy(studioProjects = now)) }
    }
    // each Studio project's release folder (what the library shows), and the open project's releases
    var studioReleases by remember { mutableStateOf(if (studioOn) container.settings.read().studioReleases else emptyMap()) }
    val releasePaths = studioReleases.values.toSet()
    var releaseTick by remember { mutableStateOf(0) }
    var studioDashTick by remember { mutableStateOf(0) }
    // a pack created or imported from Studio is bound to it and opened there
    var bindNextToStudio by remember { mutableStateOf(false) }
    val inStudio = studioArea && selected?.value in studioProjects
    // the open project's modules: which are on (kept in the pack), the session running them, and what they see
    var projectModules by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(selected, inStudio) {
        projectModules = if (!inStudio) null else selected?.let { id ->
            withContext(Dispatchers.IO) { dev.visualpakku.desktop.studio.StudioProjectFile.read(id.path).modules?.toSet() ?: dev.visualpakku.desktop.studio.BuiltInModules.ids }
        }
    }
    val studioEnv = remember { dev.visualpakku.desktop.studio.StudioEnv() }
    // module edits written into each project this session (for undo), and how testing went
    val studioEdits = remember { mutableStateMapOf<String, dev.visualpakku.desktop.studio.StudioEdits>() }
    var testState by remember { mutableStateOf<dev.visualpakku.desktop.ui.studio.TestState>(dev.visualpakku.desktop.ui.studio.TestState.Idle) }
    LaunchedEffect(selected) { testState = dev.visualpakku.desktop.ui.studio.TestState.Idle }
    val releaseInfo by produceState<Pair<List<dev.visualpakku.core.studio.release.Release>, dev.visualpakku.core.studio.release.ReleaseChanges>?>(null, selected, inStudio, packState, releaseTick) {
        value = if (!inStudio) null else selected?.let { id ->
            withContext(Dispatchers.IO) {
                val rs = dev.visualpakku.core.studio.release.StudioReleases.releases(id.path)
                rs to dev.visualpakku.core.studio.release.StudioReleases.changesSince(id.path, rs.firstOrNull()?.tag)
            }
        }
    }
    val moduleSession = remember(selected, inStudio) { dev.visualpakku.desktop.studio.ModuleSession() }
    DisposableEffect(moduleSession) { onDispose { moduleSession.dispose() } }
    LaunchedEffect(selected, packState) {
        val d = (packState as? PackState.Success)?.details
        packBase = d?.let { withContext(Dispatchers.IO) { dev.visualpakku.core.base.BaseStore.read(it.summary.id.path) } }
    }
    LaunchedEffect(packBase?.projectId, packBase?.versionId, baseCheck) {
        baseNewer = null; baseError = null
        val b = packBase ?: return@LaunchedEffect
        when (val r = container.baseUpdater.newerVersions(b)) {
            is Outcome.Ok -> baseNewer = r.value
            is Outcome.Failure -> baseError = r.error.message
        }
    }
    val baseEntries = remember(packBase, currentDetails) {
        val b = packBase; val d = currentDetails
        if (b == null || d == null) emptySet() else dev.visualpakku.core.base.BaseStore.entriesFromBase(b, d.projects)
    }
    // how the pack differs from its modpack (null while working it out)
    val baseDrift by produceState<dev.visualpakku.core.base.BaseDrift?>(null, packBase, currentDetails) {
        val b = packBase; val d = currentDetails
        value = if (b == null || d == null) null else withContext(Dispatchers.IO) { dev.visualpakku.core.base.BaseStore.drift(b, d) }
    }
    // still exactly the modpack and not confirmed: changes wait for "Customize the pack". Changes are
    // held while that's still being worked out; the lock is only drawn once it's certain (no flicker).
    val notCustomized = packBase?.customized == false && packChanges.none { it !is Change.UpdateBase && it !is Change.EditInfo }
    val baseLocked = notCustomized && baseDrift?.isEmpty == true
    val holdChanges = notCustomized && baseDrift?.isEmpty != false
    // released from Studio: the library's copy is read-only (changes are made in Studio)
    SideEffect { changes.isLocked = { id -> (id == selected && holdChanges) || id.value in releasePaths } }
    var customizeAsk by remember { mutableStateOf(false) }
    var unlockTick by remember { mutableStateOf(0) }
    val baseScope = rememberCoroutineScope()
    val confirmCustomize: () -> Unit = {
        val b = packBase; val id = selected
        if (b != null && id != null) {
            val updated = b.copy(customized = true)
            packBase = updated
            unlockTick++
            baseScope.launch(Dispatchers.IO) { dev.visualpakku.core.base.BaseStore.write(id.path, updated) }
        }
        customizeAsk = false
        changes.releaseHeld()
    }
    // The launcher instance this pack was exported to last, and how many changes it's missing.
    var launcherLink by remember { mutableStateOf<LauncherLink?>(null) }
    var linkedInstance by remember { mutableStateOf<GameInstance?>(null) }
    // bumped when the pack is linked to another instance, to compare with that one
    var linkVersion by remember { mutableStateOf(0) }
    // how the linked instance is kept up to date (its settings page)
    var instanceOptions by remember { mutableStateOf(InstanceOptions()) }
    var duplicatesOpen by remember { mutableStateOf(false) }
    // the linked instance's mods, switchable from the mod list; read again after each comparison
    val modSwitcher = rememberModSwitcher(linkedInstance, launcherLink,
        gameRunning = { container.launchers.gameRunning(it) },
        launch = { i -> (container.launchers.launch(i) as? Outcome.Ok)?.value ?: false }) { m -> container.events.toast(m) }
    LaunchedEffect(selected, packState, syncVm == null, launcherExportVm == null, linkVersion) {
        launcherLink = null
        val d = (packState as? PackState.Success)?.details ?: run { linkedInstance = null; return@LaunchedEffect }
        if (syncVm != null || launcherExportVm != null) return@LaunchedEffect
        val settingsNow = container.settings.read()
        instanceOptions = settingsNow.instanceOptions[d.summary.id.value] ?: InstanceOptions()
        val root = settingsNow.syncTargets[d.summary.id.value] ?: run { linkedInstance = null; return@LaunchedEffect }
        val inst = withContext(Dispatchers.IO) { container.discovery.inspect(Path.of(root)) } ?: run { linkedInstance = null; return@LaunchedEffect }
        // what the last comparison found, while it's about this pack and instance as they are: no "…" first
        val instanceKey = withContext(Dispatchers.IO) { container.instanceFingerprint(d.summary.id, inst.gameDir, instanceOptions.syncConfigs) }
        val known = withContext(Dispatchers.IO) { container.checkCache.read(d.summary.id).instance }?.takeIf { it.fingerprint == instanceKey }
        launcherLink = LauncherLink(inst.launcher, inst.name, known?.pending)
        linkedInstance = inst
        var plan = (container.syncer.plan(d.summary, inst, instanceOptions.syncConfigs) as? Outcome.Ok)?.value ?: return@LaunchedEffect
        // automatic update: only when nothing in the instance was changed by hand and nothing is open
        // never on its own: setting a newer loader version back
        if (instanceOptions.autoUpdate && plan.pendingCount > 0 && plan.blockedReason == null && plan.loader?.downgrade != true &&
            plan.changes.none { it.kind == ChangeKind.CONFLICT || it.kind == ChangeKind.MANUAL } &&
            withContext(Dispatchers.IO) { container.launchers.state(inst.launcher) } != LauncherState.RUNNING) {
            val n = plan.pendingCount
            when (val r = container.syncer.apply(plan.token)) {
                is Outcome.Ok -> {
                    container.events.toast(trn(n, "Updated ${inst.name}: 1 change", "Updated ${inst.name}: $n changes",
                        "${inst.name} aktualisiert: 1 Änderung", "${inst.name} aktualisiert: $n Änderungen"))
                    plan = (container.syncer.plan(d.summary, inst, instanceOptions.syncConfigs) as? Outcome.Ok)?.value ?: return@LaunchedEffect
                }
                is Outcome.Failure -> container.events.toast(tr("Couldn't update ${inst.name}: ", "${inst.name} konnte nicht aktualisiert werden: ") + r.error.message)
            }
        }
        container.syncer.discard(plan.token)
        withContext(Dispatchers.IO) {
            container.checkCache.writeInstance(d.summary.id, PackCheckCache.Instance(
                container.instanceFingerprint(d.summary.id, inst.gameDir, instanceOptions.syncConfigs), inst.name, plan.pendingCount,
                plan.unmanaged.count { f -> f.substringAfterLast('.').lowercase() in setOf("jar", "zip") }))
        }
        val states = buildMap {
            plan.changes.forEach { c ->
                if (c.kind == ChangeKind.REMOVED) return@forEach
                c.desired?.group?.let { put(it, c.kind) }
                put("file:" + c.relPath.substringAfterLast('/'), c.kind)
            }
        }
        launcherLink = LauncherLink(inst.launcher, inst.name, plan.pendingCount,
            untracked = plan.unmanaged.filter { f -> f.substringAfterLast('.').lowercase() in setOf("jar", "zip") },
            states = states, removed = plan.changes.filter { it.kind == ChangeKind.REMOVED }.map { it.relPath },
            duplicates = withContext(Dispatchers.IO) { InstanceDuplicates.find(inst.gameDir) },
            loader = plan.loader)
    }
    var importVm by remember { mutableStateOf<ImportViewModel?>(null) }
    var updatesOpen by remember { mutableStateOf(false) }
    /** What the update manager opens with selected (null: every stable update). */
    var updatesInitial by remember { mutableStateOf<Set<String>?>(null) }
    var issuesOpen by remember { mutableStateOf(false) }
    var debugOpen by remember { mutableStateOf(false) }
    var changesOpen by remember { mutableStateOf(false) }
    var saveOpen by remember { mutableStateOf(false) }
    // the pack tab to land on when the pack screen comes back (e.g. History after a rejected upload)
    var packTab by remember { mutableStateOf<String?>(null) }
    // "Check an instance": which files of the pack are missing in a launcher instance
    var checkVm by remember { mutableStateOf<InstanceCheckViewModel?>(null) }
    val closeScreens: () -> Unit = {
        checkVm?.dispose(); checkVm = null
        searchVm?.dispose(); searchVm = null
        syncVm?.dispose(); syncVm = null
        launcherExportVm?.dispose(); launcherExportVm = null
        baseUpdateVm?.dispose(); baseUpdateVm = null
        importVm?.dispose(); importVm = null
        updatesOpen = false; issuesOpen = false; debugOpen = false; changesOpen = false; saveOpen = false; packTab = null
    }
    // "Open Debug" from the mod list while a search runs
    LaunchedEffect(modSwitcher) { modSwitcher?.openDebug = { closeScreens(); debugOpen = true } }
    val reveal: (Path) -> Unit = { dir ->
        runCatching { revealFolder(dir) }
            .onFailure { container.events.toast(tr("Could not open the folder: ", "Ordner konnte nicht geöffnet werden: ") + it.message) }
    }
    val running by container.operations.running.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // keybinds: the user's own and every pack's (Settings › Keybinds, each pack's Keys tab)
    var keySettings by remember { mutableStateOf(container.settings.read()) }
    remember {
        KeyboardLayouts.init(keySettings.keyboardLayout) { l ->
            scope.launch { container.settings.write(container.settings.read().copy(keyboardLayout = l?.name)) }
        }
    }
    var keysBusy by remember { mutableStateOf(false) }
    // bumped when instances may have new keys (re-read them); edits are counted to put them in shortly after
    var keysVersion by remember { mutableStateOf(0) }
    var keyEdits by remember { mutableStateOf(0) }
    val keysLock = remember { kotlinx.coroutines.sync.Mutex() }
    suspend fun editKeys(f: (dev.visualpakku.core.config.Settings) -> dev.visualpakku.core.config.Settings) = keysLock.withLock {
        val next = f(container.settings.read())
        container.settings.write(next)
        keySettings = next
    }
    val updateKeys: ((dev.visualpakku.core.config.Settings) -> dev.visualpakku.core.config.Settings) -> Unit = { f ->
        scope.launch { editKeys(f); keyEdits++ }
    }
    // a change goes into the linked instances once the clicking stops (never while a game runs: skipped)
    LaunchedEffect(keyEdits) {
        if (keyEdits == 0) return@LaunchedEffect
        delay(800)
        runCatching { withContext(Dispatchers.IO) { container.applyKeybindsEverywhere() } }.onFailure { CoreLog.caught(it) }
        keysVersion++
    }
    val runKeys: (suspend () -> String?) -> Unit = { work ->
        if (!keysBusy) {
            keysBusy = true
            scope.launch {
                val msg = runCatching { withContext(Dispatchers.IO) { work() } }.getOrElse { CoreLog.caught(it); it.message }
                keysBusy = false; keysVersion++
                msg?.let { container.events.toast(it) }
            }
        }
    }
    // web pages only: links come from mod authors and pack files, and other schemes open other apps
    val openBrowser: (String) -> Unit = { url ->
        runCatching { URI(url.trim()) }.getOrNull()?.takeIf { it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrBlank() }
            ?.let { uri -> runCatching { Desktop.getDesktop().browse(uri) } }
    }
    val startLogin: () -> Unit = { account.startLogin() }
    var newPack by remember { mutableStateOf<NewPackViewModel?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    // the tab Settings opens on (the pack's keybinds link opens Keybinds)
    var settingsTab by remember { mutableStateOf(SettingsTab.GENERAL) }
    // First-run guide (opening animation, tour, instance import, GitHub). Can be shown again from Settings.
    var onboardingOpen by remember { mutableStateOf(!container.settings.read().setupDismissed) }
    var onboardingVm by remember { mutableStateOf<OnboardingViewModel?>(null) }
    if (onboardingOpen && onboardingVm == null) {
        val dir = container.defaultPackDir()
        onboardingVm = OnboardingViewModel(container.discovery, container.importer, dir, container.operations, { ids -> packList.addAll(ids) },
            existingPackNames = (listState as? PackListState.Success)?.items?.mapNotNull { (it as? PackListItem.Loaded)?.summary?.name }?.toSet().orEmpty(),
            onPackDirChanged = { d -> scope.launch { container.settings.write(container.settings.read().copy(defaultPackDir = d.toString())) } })
    }
    val finishOnboarding: () -> Unit = {
        account.cancelLogin()
        onboardingOpen = false
        onboardingVm?.dispose(); onboardingVm = null
        scope.launch { container.settings.write(container.settings.read().copy(setupDismissed = true)) }
    }
    var localFile by remember { mutableStateOf<Path?>(null) }
    var shareOpen by remember { mutableStateOf(false) }

    // the home page waits for a pack it opens only so long
    val homeShown = remember { mutableStateOf(true) }
    var holdExpiredFor by remember { mutableStateOf<PackId?>(null) }
    LaunchedEffect(selected) { delay(250); holdExpiredFor = selected }
    LaunchedEffect(selected) {
        // Switching packs closes pack-specific screens.
        searchVm?.dispose(); searchVm = null
        syncVm?.dispose(); syncVm = null
        launcherExportVm?.dispose(); launcherExportVm = null
        baseUpdateVm?.dispose(); baseUpdateVm = null
        updatesOpen = false; issuesOpen = false; debugOpen = false; changesOpen = false; saveOpen = false; packTab = null
        pack.show(selected)
    }
    LaunchedEffect(Unit) {
        container.events.messages.collect { t ->
            if (!t.isError) snackbar.showSnackbar(t.message)
            else {
                val result = snackbar.showSnackbar(t.message, actionLabel = tr("Show log", "Log anzeigen"), withDismissAction = true,
                    duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) openLog()
            }
        }
    }

    // back home, the pack's card is the "Continue" hero (it was just opened): the morph returns there
    val goHome: () -> Unit = { closeScreens(); settingsOpen = false; studioArea = false; PackMorph.fromHero = true; packList.select(null) }
    val openPack: (PackId) -> Unit = { id -> closeScreens(); studioArea = false; packList.select(id) }
    // Studio's home, and a project opened in Studio
    val openStudio: () -> Unit = { closeScreens(); settingsOpen = false; studioArea = true; packList.select(null) }
    val openStudioProject: (PackId) -> Unit = { id -> closeScreens(); studioArea = true; packList.select(id) }
    /**
     * Releases a Studio project: the modules' release hooks (e.g. the version into BCC) and the
     * version go into a commit with a tag, and the release folder (what the library shows) becomes
     * exactly that version. Returns why it didn't work, or null.
     */
    /**
     * ▶ Test: brings the working copy into the test instance (Studio's version wins over anything
     * changed there) and starts it. Returns how it went; [progress] reports the steps.
     */
    suspend fun testInInstance(d: dev.visualpakku.core.model.PackDetails, inst: GameInstance,
                               progress: (dev.visualpakku.desktop.ui.studio.TestState) -> Unit): dev.visualpakku.desktop.ui.studio.TestState {
        progress(dev.visualpakku.desktop.ui.studio.TestState.Working(tr("Updating ${inst.name} …", "Aktualisiere ${inst.name} …")))
        val plan = when (val p = container.syncer.plan(d.summary, inst)) {
            is Outcome.Failure -> return dev.visualpakku.desktop.ui.studio.TestState.Failed(p.error.message)
            is Outcome.Ok -> p.value
        }
        plan.blockedReason?.let { return dev.visualpakku.desktop.ui.studio.TestState.Failed(it) }
        plan.closeFirst?.let { k -> return dev.visualpakku.desktop.ui.studio.TestState.Failed(tr("Close ${k.name.lowercase().replaceFirstChar { it.uppercase() }} first, then test again.", "Schließe zuerst ${k.name.lowercase().replaceFirstChar { it.uppercase() }} und teste dann erneut.")) }
        val changed = plan.changes.count { it.kind != dev.visualpakku.core.sync.ChangeKind.UNCHANGED }
        val conflicts = plan.changes.filter { it.kind == dev.visualpakku.core.sync.ChangeKind.CONFLICT }.map { it.relPath }.toSet()
        if (changed > 0) when (val r = container.syncer.apply(plan.token, overwriteConflicts = conflicts) { done, total ->
            if (total > 0) progress(dev.visualpakku.desktop.ui.studio.TestState.Working(tr("Downloading … ${done * 100 / total} %", "Lade … ${done * 100 / total} %")))
        }) {
            is Outcome.Failure -> return dev.visualpakku.desktop.ui.studio.TestState.Failed(r.error.message)
            is Outcome.Ok -> if (r.value.errors.isNotEmpty()) return dev.visualpakku.desktop.ui.studio.TestState.Failed(r.value.errors.first())
        }
        progress(dev.visualpakku.desktop.ui.studio.TestState.Working(tr("Starting ${inst.name} …", "Starte ${inst.name} …")))
        linkVersion++
        return when (val r = withContext(Dispatchers.IO) { container.launchers.launch(inst) }) {
            is Outcome.Failure -> dev.visualpakku.desktop.ui.studio.TestState.Failed(r.error.message)
            is Outcome.Ok -> dev.visualpakku.desktop.ui.studio.TestState.Done(System.currentTimeMillis(),
                (if (changed == 0) tr("Already up to date", "Schon aktuell") else trn(changed, "1 file updated", "$changed files updated", "1 Datei aktualisiert", "$changed Dateien aktualisiert")) +
                    if (r.value) tr(", game starting", ", Spiel startet") else tr(", press Play in ${inst.launcher.displayName}", ", drücke Spielen in ${inst.launcher.displayName}"))
        }
    }

    val releaseProject: suspend (dev.visualpakku.core.model.PackDetails, String, String) -> String? = { d, version, notes ->
        val dir = d.summary.id.path
        val who = container.packGit.cliIdentity() ?: githubSession?.identity ?: dev.visualpakku.core.git.PackGit.Identity("Visual Pakku", "visual-pakku@localhost")
        val readOnly = object : dev.visualpakku.studio.api.PackFiles {
            override fun read(path: String) = changes.effectiveText(d.summary.id, path)
            override fun list(dir: String) = emptyList<String>()
            override fun stage(label: String, files: Map<String, String?>, overrides: Map<String, String>, summary: String?) {}
            override val staged: Map<String, String?>? = null
            override fun discard() {}
        }
        val hookFiles = moduleSession.running.mapNotNull { it.releaseHook }
            .fold(emptyMap<String, String?>()) { acc, h -> acc + runCatching { h.onRelease(version, readOnly) }.getOrDefault(emptyMap()) }
        val target = studioReleases[d.summary.id.value]?.let { Path.of(it) } ?: run {
            val base = config.dataDir.resolve("studio-releases")
            var p = base.resolve(dir.fileName.toString()); var i = 2
            while (Files.exists(p)) p = base.resolve("${dir.fileName}-${i++}")
            p
        }
        when (val r = dev.visualpakku.core.studio.release.StudioReleases.release(dir, version, notes, who, hookFiles, target)) {
            is Outcome.Ok -> {
                studioReleases = studioReleases + (d.summary.id.value to target.toString())
                val now = studioReleases
                withContext(Dispatchers.IO) { container.settings.write(container.settings.read().copy(studioReleases = now)) }
                packList.addAll(listOf(PackId.of(target)))
                pack.refresh(); releaseTick++; gitRefresh++
                container.events.toast(tr("${d.summary.name} $version is released: the library has it now.", "${d.summary.name} $version ist veröffentlicht: Die Bibliothek hat sie jetzt."))
                null
            }
            is Outcome.Failure -> r.error.message
        }
    }
    val openFolder: () -> Unit = {
        FolderPicker.pick(tr("Open Pakku pack folder", "Pakku-Pack-Ordner öffnen"), window)?.let(packList::openFolder)
    }
    val openNewPack: () -> Unit = {
        newPack?.dispose()
        val dir = container.defaultPackDir()
        runCatching { dir.createDirectories() }
        newPack = NewPackViewModel(container.catalog, container.editor, dir, config.hasCurseForgeKey) { id ->
            newPack?.dispose(); newPack = null
            if (bindNextToStudio) { bindStudio(id, true); bindNextToStudio = false; studioArea = true }
            packList.addCreated(id)
            container.events.toast(tr("Pack created.", "Pack angelegt."))
        }
    }
    val openImport: () -> Unit = {
        closeScreens()
        val dir = container.defaultPackDir()
        runCatching { dir.createDirectories() }
        importVm = ImportViewModel(
            container.importer, container.packGit, account, container.discovery, dir, config.hasCurseForgeKey, container.operations,
            search = container.search, browser = container.modpacks, manual = container.manualDownloads,
        ) { id ->
            importVm?.dispose(); importVm = null
            if (bindNextToStudio) { bindStudio(id, true); bindNextToStudio = false; studioArea = true }
            packList.addCreated(id)
            container.events.toast(tr("Pack imported.", "Pack importiert."))
        }
    }
    fun openExport(picker: Boolean) {
        currentDetails?.let { d ->
            closeScreens()
            if (picker) {
                launcherExportVm = dev.visualpakku.desktop.state.LauncherExportViewModel(d.summary, container.discovery, container.syncer, container.settings,
                    container.operations, container.exporter, container.launchers, config.dataDir.resolve("exports"))
                return@let
            }
            syncVm = SyncViewModel(d.summary, container.discovery, container.syncer, container.settings, container.operations,
                exporter = container.exporter, launchers = container.launchers, exportsDir = config.dataDir.resolve("exports"),
                startWithPicker = picker)
        }
    }
    val openSync: () -> Unit = { openExport(false) }
    fun openInstanceCheck(startWith: GameInstance? = null) {
        currentDetails?.let { d ->
            closeScreens()
            checkVm = InstanceCheckViewModel(d.summary, container.discovery, container.manualDownloads,
                container.settings.read().syncTargets[d.summary.id.value]?.let { Path.of(it) },
                startWith = startWith, changes = changes, stagingDir = config.dataDir.resolve("adopted-files"),
                launchers = container.launchers, events = container.events)
        }
    }
    val exportTo: (GameInstance) -> Unit = { inst ->
        currentDetails?.let { d ->
            closeScreens()
            syncVm = SyncViewModel(d.summary, container.discovery, container.syncer, container.settings, container.operations,
                exporter = container.exporter, launchers = container.launchers, exportsDir = config.dataDir.resolve("exports"), target = inst)
        }
    }
    // Jars/zips dropped on the window go to "Add local file" while a pack is open.
    val dropTarget by rememberUpdatedState<(Path) -> Unit> { file -> if (currentDetails != null && importVm == null) localFile = file }
    DisposableEffect(window) {
        val w = window
        val previous = w?.dropTarget
        w?.dropTarget = object : DropTarget() {
            override fun drop(e: DropTargetDropEvent) {
                runCatching {
                    e.acceptDrop(DnDConstants.ACTION_COPY)
                    @Suppress("UNCHECKED_CAST")
                    val files = e.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                    files.firstOrNull { it.extension.lowercase() in setOf("jar", "zip") }?.let { dropTarget(it.toPath()) }
                    e.dropComplete(true)
                }.onFailure { e.dropComplete(false) }
            }
        }
        onDispose { w?.dropTarget = previous }
    }
    val exportVm = remember(currentDetails?.summary) {
        currentDetails?.summary?.let { ExportViewModel(it, container.exporter, container.settings, container.operations) }
    }
    DisposableEffect(exportVm) { onDispose { exportVm?.dispose() } }
    val gitVm = remember(currentDetails?.summary?.id) {
        currentDetails?.summary?.let {
            GitViewModel(it, container.packGit, account, container.events, container.operations) { pack.refresh() }
        }
    }
    DisposableEffect(gitVm) { onDispose { gitVm?.dispose() } }
    LaunchedEffect(currentDetails) { gitVm?.refresh(fetch = false) }
    // the search for a broken mod preselects what's new since a version
    val gitHistory = gitVm?.history?.collectAsState()?.value
    LaunchedEffect(modSwitcher, gitHistory) { modSwitcher?.versions = gitHistory.orEmpty().filter { it.onCurrentBranch } }
    LaunchedEffect(modSwitcher, currentDetails?.summary?.id) {
        modSwitcher?.filesAt = currentDetails?.summary?.id?.path?.let { dir -> { id: String -> (container.packGit.filesAt(dir, id) as? Outcome.Ok)?.value } }
    }

    val toggleAdd: (SearchHit, ProjectKind) -> Unit = { hit, kind ->
        selected?.let { id ->
            val key = "add:${hit.key}"
            if (changes.has(id, key)) changes.remove(id, key)
            else {
                changes.add(id, Change.Add(hit, kind, key = key))
                // held back while the pack is locked to its modpack: the confirmation comes first
                if (changes.has(id, key)) container.events.toast(tr("${hit.name} added to the planned changes.", "${hit.name} zu den geplanten Änderungen hinzugefügt."))
            }
        }
    }

    fun openSearch(query: String) {
        currentDetails?.let { d ->
            closeScreens()
            searchVm = SearchViewModel(
                d, container.search, container.installer, config.hasCurseForgeKey,
                container.events, container.operations, onAdded = { pack.refresh() }, toggleInCart = toggleAdd, initialQuery = query,
                graphState = pack.deps,
            )
        }
    }
    /** A project from the git history: its page in the pack, or a search when it isn't in the pack anymore. */
    // "Search CurseForge in the browser" session for the open pack
    var cfBrowse by remember { mutableStateOf<CurseForgeBrowseViewModel?>(null) }
    val openCurseForgeBrowse: () -> Unit = {
        currentDetails?.let { d ->
            cfBrowse?.dispose()
            cfBrowse = CurseForgeBrowseViewModel(d, changes, openBrowser, config.dataDir.resolve("browser-downloads"), resync = container.resync)
                .also { it.openCurseForge() }
        }
    }
    val openChangedProject: (ProjectChange) -> Unit = { c ->
        val d = currentDetails
        val inPack = d?.let { details ->
            c.entryId?.takeIf { details.projectById(it) != null }
                ?: details.projects.firstOrNull { p -> (c.slug != null && c.slug in p.slugs.values) || p.name.equals(c.name, ignoreCase = true) }?.id
        }
        if (inPack != null) pack.select(inPack) else openSearch(c.slug ?: c.name)
    }

    // moves a pack's folder to the trash and takes it off the list (pack settings and the home's right-click menu)
    val deletePack: (PackId) -> Unit = { id ->
        val ok = runCatching { Desktop.getDesktop().moveToTrash(id.path.toFile()) }.getOrDefault(false)
        if (ok) { packList.remove(id); container.events.toast(tr("Pack moved to the trash.", "Pack in den Papierkorb verschoben.")) }
        else container.events.toast(tr("Couldn't move the pack to the trash. Delete the folder by hand.", "Das Pack konnte nicht in den Papierkorb verschoben werden. Bitte den Ordner von Hand löschen."))
    }
    val actions = PackScreenActions(
        onRetry = { pack.refresh(); packList.reload() },
        onOpenFolder = openFolder,
        onCheckUpdates = pack::checkUpdates,
        onApplyUpdates = pack::applyUpdates,
        onAddLocalFile = {
            FolderPicker.pickFile(tr("Choose a mod, resource pack or shader file", "Mod-, Resource-Pack- oder Shader-Datei wählen"), window, setOf("jar", "zip"))
                ?.let { localFile = it }
        },
        onSaveInfo = pack::updateInfo,
        onRevealFolder = { currentDetails?.summary?.id?.path?.let(reveal) },
        onRemoveFromList = { selected?.let(packList::remove) },
        onExportElsewhere = { openExport(true) },
        onDeletePack = { selected?.let(deletePack) },
        onOpenSearch = { openSearch("") },
        onOpenUpdates = { closeScreens(); updatesInitial = null; updatesOpen = true },
        onOpenIssues = { closeScreens(); issuesOpen = true },
        onOpenSync = openSync,
        exportTab = { exportVm?.let { ExportPanel(it, window, reveal) } },
        onBrowseCurseForge = openCurseForgeBrowse,
        gitHub = GitHubAdd(gitHubReleases::lookup) { hit, kind ->
            selected?.let { id ->
                changes.add(id, Change.Add(hit, kind, key = "add:${hit.key}"))
                container.events.toast(tr("${hit.name} added to the planned changes.", "${hit.name} zu den geplanten Änderungen hinzugefügt."))
            }
        },
        onFindOnCurseForge = { q ->
            currentDetails?.let { d ->
                cfBrowse?.dispose()
                cfBrowse = CurseForgeBrowseViewModel(d, changes, openBrowser, config.dataDir.resolve("browser-downloads"), resync = container.resync)
                    .also { it.openCurseForge(q) }
            }
        },
        onSearchFor = { q -> openSearch(q) },
        onCheckInstance = { openInstanceCheck() },
        gitTab = { gitVm?.let { GitPanel(it, packSession, startLogin, onOpenProject = openChangedProject,
            linkedInstance = linkedInstance?.let { i -> "${i.launcher.displayName}: ${i.name}" }, onSyncLauncher = openSync) } },
        instanceTab = {
            InstanceSettings(linkedInstance, currentDetails?.summary?.mcVersions?.firstOrNull(), instanceOptions,
                InstanceSettingsActions(
                    onOptions = { o ->
                        instanceOptions = o
                        selected?.let { id -> scope.launch {
                            container.settings.write(container.settings.read().let { st -> st.copy(instanceOptions = st.instanceOptions + (id.value to o)) })
                            linkVersion++
                        } }
                    },
                    onLinkAnother = { openInstanceCheck() },
                    onUnlink = {
                        selected?.let { id -> scope.launch {
                            container.settings.write(container.settings.read().let { st -> st.copy(syncTargets = st.syncTargets - id.value, instanceOptions = st.instanceOptions - id.value) })
                            linkedInstance = null; launcherLink = null; linkVersion++
                            container.events.toast(tr("Unlinked. The instance stays in the launcher as it is.", "Verknüpfung gelöst. Die Instanz bleibt im Launcher, wie sie ist."))
                        } }
                    },
                    onReveal = reveal,
                    onInstallElsewhere = { openExport(true) },
                    onCompareOther = { openInstanceCheck() },
                ),
            )
        },
        keysTab = {
            selected?.let { id ->
                val inst = linkedInstance
                // the instance's keys now, and what putting ours in would change
                val state by produceState<Pair<Map<String, String>?, dev.visualpakku.core.keybinds.KeybindSync.Report?>>(null to null, inst, keySettings, keysVersion, linkVersion) {
                    value = inst?.let { i -> withContext(Dispatchers.IO) {
                        dev.visualpakku.core.keybinds.KeybindSync.read(i.gameDir) to
                            dev.visualpakku.core.keybinds.KeybindSync.preview(i.gameDir, keySettings.keybindsFor(id.value), i.loader)
                    } } ?: (null to null)
                }
                // the keybinds the pack ships to every player (YOSBR / Default Options), after the planned changes
                val d = currentDetails
                val shipped = remember(id, packChanges, d) { ShippedKeybinds.of(id, d, { rel -> changes.effectiveText(id, rel) }) { files, summary, override ->
                    changes.add(id, dev.visualpakku.core.changes.Change.EditFiles(tool = "keybinds", label = tr("Keybinds for every player", "Keybinds für alle Spieler"),
                        files = files, overrides = mapOf(override), summary = summary))
                    container.events.toast(tr("Planned: $summary. Apply it in the planned changes.", "Geplant: $summary. Übernimm es in den geplanten Änderungen."))
                } }
                PackKeysTab(PackKeysUi(
                    packId = id.value, packName = currentDetails?.summary?.name ?: id.value, settings = keySettings, update = updateKeys,
                    instance = inst, instanceBinds = state.first, preview = state.second,
                    onApply = { inst?.let { i -> runKeys {
                        val r = container.applyKeybinds(id.value, i)
                        keybindSummary(r) ?: tr("The game config already has these keybinds.", "Die Spiel-Config hat diese Keybinds schon.")
                    } } },
                    otherPacks = (listState as? PackListState.Success)?.items.orEmpty()
                        .mapNotNull { (it as? PackListItem.Loaded)?.summary }.filter { it.id != id }
                        .map { KeySourcePack(it.id.value, it.name) },
                    keysOf = { other -> withContext(Dispatchers.IO) {
                        // the other pack's game keys, with the keys it set on top
                        val st = container.settings.read()
                        val game = st.syncTargets[other]?.let { root -> container.discovery.inspect(Path.of(root)) }
                            ?.let { dev.visualpakku.core.keybinds.KeybindSync.read(it.gameDir) }.orEmpty()
                        game + st.keybindsFor(other)
                    } },
                    onOpenMyKeybinds = { settingsTab = SettingsTab.KEYBINDS; settingsOpen = true },
                    busy = keysBusy,
                    packDefaults = shipped.keys,
                    onSaveToPack = { binds -> runCatching { shipped.save(binds, inst) }.onFailure { container.events.toast(it.message ?: it.toString()) } },
                    onFindMod = { name -> openSearch(name) },
                    notify = { m -> container.events.toast(m) },
                ))
            }
        },
        onNewPack = { openNewPack() },
        onImport = { openImport() },
        onChangeIcon = {
            selected?.let { id ->
                FolderPicker.pickFile(tr("Choose a pack icon", "Pack-Icon wählen"), window, setOf("png", "jpg", "jpeg", "gif", "webp"))?.let { img ->
                    runCatching { PackIcon.set(id.path, img) }
                        .onSuccess { PackIcons.changed() }
                        .onFailure { container.events.toast(tr("Couldn't set the icon: ", "Icon konnte nicht gesetzt werden: ") + it.message) }
                }
            }
        },
        onSaveVersion = { closeScreens(); saveOpen = true },
        onShare = packRemote?.let { remote -> GitHubClient.fullNameOf(remote)?.let { { shareOpen = true } } },
        onRemoveIcon = { selected?.let { PackIcon.remove(it.path); PackIcons.changed() } },
        project = ProjectActions(
            onSideChange = pack::setSide,
            onRemove = pack::requestRemoval,
            onUpdate = { entry: ProjectEntry -> pack.applyUpdates(setOf(entry.id)) },
            onSelect = { entry: ProjectEntry -> pack.select(if (selectedProject == entry.id) null else entry.id) },
            onLinkSource = { f -> linkSources(listOf(f)) },
            onPin = { entry: ProjectEntry, pinned: Boolean -> pack.setPinned(entry.id, pinned) },
            onChooseVersion = pack::chooseVersion,
        ),
    )
    /** One place for all one-click issue fixes (Problems screen and Changes). */
    fun applyFix(d: PackDetails, fix: IssueFix) {
        when (fix) {
            is IssueFix.Remove -> d.projectById(fix.entryId)?.let(pack::requestRemoval)
            is IssueFix.AddDependency -> pack.addDependency(fix.edge)
            is IssueFix.AddLocalFile -> actions.onAddLocalFile()
            is IssueFix.Download -> openBrowser(fix.url)
            is IssueFix.ViewProject -> openSearch(fix.edge.slug ?: fix.edge.name)
            is IssueFix.Search -> openSearch(fix.query)
            is IssueFix.Update -> pack.applyUpdates(setOf(fix.entryId))
            is IssueFix.ChooseVersion -> d.projectById(fix.entryId)?.let(pack::chooseVersion)
            is IssueFix.Inspect -> { closeScreens(); pack.select(fix.entryId) }
            is IssueFix.SetSide -> d.projectById(fix.entryId)?.let { pack.setSide(it, fix.side) }
        }
    }

    // "Before you play": what's still open for the selected pack
    val gitAction: (String, suspend (GitHubSession, Path) -> Outcome<*>) -> Unit = { label, run ->
        val s = packSession
        val id = selected
        if (s == null) container.events.toast(tr("Sign in with GitHub in Settings first, or save a token for this server.", "Bitte zuerst in den Einstellungen mit GitHub anmelden oder einen Token für diesen Server hinterlegen."))
        else if (id != null) scope.launch {
            when (val r = container.operations.track(label) { run(s, id.path) }) {
                is Outcome.Ok -> { (r.value as? String)?.let(container.events::toast); pack.refresh() }
                is Outcome.Failure -> container.events.error(r.error.message +
                    if (r.error is CoreError.Git) tr(" The History tab has options.", " Optionen im Verlauf-Tab.") else "")
            }
            gitRefresh++
        }
    }
    val playTodo = buildList {
        packGitStatus?.let { g ->
            if (g.behind > 0) add(PlayTodo(Icons.Download,
                trn(g.behind, "1 new version on GitHub", "${g.behind} new versions on GitHub", "1 neue Version auf GitHub", "${g.behind} neue Versionen auf GitHub"),
                tr("Get them", "Holen"), onClick = { gitAction(tr("Getting the new versions", "Hole die neuen Versionen")) { s, dir -> container.packGit.pull(dir, s.token, s.identity) } }))
            if (g.changes.isNotEmpty()) add(PlayTodo(Icons.GitCommitHorizontal,
                trn(g.changes.size, "1 unsaved change", "${g.changes.size} unsaved changes", "1 ungesicherte Änderung", "${g.changes.size} ungesicherte Änderungen"),
                tr("Save version", "Version sichern"), tab = "GIT"))
            if (g.ahead > 0 && g.behind == 0) add(PlayTodo(Icons.Upload,
                trn(g.ahead, "1 version not uploaded", "${g.ahead} versions not uploaded", "1 Version nicht hochgeladen", "${g.ahead} Versionen nicht hochgeladen"),
                tr("Upload", "Hochladen"), onClick = { gitAction(tr("Uploading", "Lade hoch")) { s, dir -> container.packGit.push(dir, s.token) } }))
            if (g.ahead > 0 && g.behind > 0) add(PlayTodo(Icons.TriangleAlert,
                tr("Your versions and the ones online don't fit together", "Deine Versionen und die online passen nicht zusammen"), tr("Review", "Prüfen"), tab = "GIT"))
        }
        if (packChanges.isNotEmpty()) add(PlayTodo(Icons.ShoppingBasket,
            trn(packChanges.size, "1 planned change", "${packChanges.size} planned changes", "1 geplante Änderung", "${packChanges.size} geplante Änderungen"),
            tr("Review", "Prüfen"), onClick = { closeScreens(); changesOpen = true }))
        launcherLink?.let { link ->
            if (link.untracked.isNotEmpty()) add(PlayTodo(Icons.FilePlus,
                trn(link.untracked.size, "1 file in ${link.instanceName} isn't in the pack", "${link.untracked.size} files in ${link.instanceName} aren't in the pack",
                    "1 Datei in ${link.instanceName} ist nicht im Pack", "${link.untracked.size} Dateien in ${link.instanceName} sind nicht im Pack"),
                tr("Review", "Prüfen"), onClick = { openInstanceCheck(linkedInstance) }))
            val n = (link.pending ?: 0) - (if (link.loader != null) 1 else 0)
            link.loader?.let { l ->
                add(PlayTodo(Icons.Monitor,
                    tr("${link.instanceName} runs ${l.displayName} ${l.from ?: "?"}, the pack has ${l.to}",
                        "${link.instanceName} nutzt ${l.displayName} ${l.from ?: "?"}, das Pack hat ${l.to}"),
                    tr("Review", "Prüfen"), onClick = openSync))
            }
            if (n > 0) add(PlayTodo(Icons.Monitor,
                trn(n, "${link.instanceName} needs 1 change from the pack", "${link.instanceName} needs $n changes from the pack",
                    "${link.instanceName} braucht 1 Änderung aus dem Pack", "${link.instanceName} braucht $n Änderungen aus dem Pack"),
                tr("Update instance", "Instanz aktualisieren"), onClick = openSync))
        }
    }

    VisualPakkuTheme {
      CompositionLocalProvider(LocalMetadata provides container.metadata, LocalOpenUrl provides openBrowser,
        LocalLaunchers provides container.launchers,
        LocalGoHome provides goHome) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
          Row(Modifier.fillMaxSize()) {
            // a Studio project is an editor: it takes the whole window (its title bar leads back)
            val editorMode = inStudio && currentDetails != null && importVm == null && !changesOpen && !saveOpen && checkVm == null && syncVm == null &&
                launcherExportVm == null && baseUpdateVm == null && searchVm == null && !updatesOpen && !issuesOpen
            if (!editorMode) NavRail(listState, selected, onHome = goHome, onOpen = { id -> if (studioArea) openStudioProject(id) else openPack(id) }, onSettings = { settingsOpen = true },
                studio = studioArea, onStudio = if (studioOn) openStudio else null, studioProjects = studioProjects)
            Column(Modifier.weight(1f).fillMaxSize()) {
                if (!editorMode) TopBar(
                    packName = if (importVm == null) currentDetails?.summary?.name else null,
                    changesCount = packChanges.size,
                    onHome = if (studioArea) openStudio else goHome,
                    // in Studio the project's crumb leads back to its dashboard
                    onPack = { closeScreens(); if (inStudio) studioDashTick++ },
                    onChanges = { closeScreens(); changesOpen = true },
                    onSettings = { settingsOpen = true },
                    studio = studioArea,
                    debug = { if (!studioArea && importVm == null && currentDetails != null) modSwitcher?.let { sw ->
                        DebugChip(sw, open = debugOpen) { if (debugOpen) debugOpen = false else { closeScreens(); debugOpen = true } }
                    } },
                    accountLabel = githubSession?.login,
                    showSettings = false,
                    // on the pack's own page the status line shows what's planned
                    update = {
                        UpdateChip(updateState, appUpdate.canInstall,
                            onStart = appUpdate::start, onCancel = appUpdate::cancelDownload,
                            onRestart = { appUpdate.install(onQuit) }, onSkip = appUpdate::skip, onOpenUrl = openBrowser)
                    },
                )
                // Opening a pack from the home page: the home page stays a moment (at most ~250 ms)
                // until the pack is loaded, so its card morphs into the real header, not a placeholder.
                val packReady = (packState as? PackState.Success)?.details?.summary?.id == selected ||
                    (packState as? PackState.Error)?.id == selected
                val holdHome = selected != null && homeShown.value && !packReady && holdExpiredFor != selected && importVm == null
                // Each screen carries its own state object so the outgoing screen keeps rendering while it animates out.
                val screen: Any = importVm ?: when {
                    selected == null || holdHome -> if (studioArea) StudioHomeKey else HomeKey
                    changesOpen -> ChangesKey
                    saveOpen && gitVm != null -> SaveKey
                    else -> checkVm ?: syncVm ?: launcherExportVm ?: baseUpdateVm ?: searchVm ?: when {
                        updatesOpen && currentDetails != null -> UpdatesKey
                        issuesOpen && currentDetails != null -> IssuesKey
                        debugOpen && currentDetails != null && modSwitcher != null -> DebugKey
                        else -> MainScreen
                    }
                }
                // Home ↔ pack is a container transform (the card becomes the pack's header); deeper
                // screens slide in and out as a fade-through.
                SharedTransitionLayout(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                SideEffect { homeShown.value = screen == HomeKey }
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        with(Motion) {
                            if (setOf(depth(initialState), depth(targetState)) == setOf(0, 1)) containerFadeThrough()
                            else slide(forward = depth(targetState) >= depth(initialState))
                        }
                    },
                    contentKey = { it::class },
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                ) { s ->
                  CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    when (s) {
                        StudioHomeKey -> {
                            val loaded = (listState as? PackListState.Success)?.items.orEmpty().filterIsInstance<PackListItem.Loaded>()
                            StudioHome(
                                projects = loaded.filter { it.id.value in studioProjects }.sortedByDescending { it.lastOpened ?: 0L },
                                others = loaded.filter { it.id.value !in studioProjects },
                                onOpen = openStudioProject,
                                onNew = { bindNextToStudio = true; openNewPack() },
                                onImport = { bindNextToStudio = true; openImport() },
                                onBind = { id -> bindStudio(id, true); openStudioProject(id) },
                            )
                        }
                        HomeKey -> {
                            // which instance each pack plays in
                            val homeInstances by produceState(emptyMap<PackId, GameInstance>(), listState, linkVersion) {
                                value = withContext(Dispatchers.IO) {
                                    container.settings.read().syncTargets.mapNotNull { (id, root) ->
                                        container.discovery.inspect(Path.of(root))?.let { PackId(id) to it }
                                    }.toMap()
                                }
                            }
                            // updates found by each pack's last check
                            val checksVersion by container.checks.version.collectAsState()
                            val checkedSources by container.checks.sources.collectAsState()
                            val homeSources = remember(checkedSources, allChanges) {
                                checkedSources.mapValues { (id, r) ->
                                    val linking = allChanges[id].orEmpty().filterIsInstance<Change.Resync>().mapNotNull { it.projectId }.toSet()
                                    r.findings.count { f -> (when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId; is ResyncFinding.AlsoOnPlatform -> f.projectId }) !in linking }
                                }.filterValues { it > 0 }
                            }
                            val homeUpdates by produceState(emptyMap<PackId, Int>(), listState, updates, checksVersion) {
                                value = withContext(Dispatchers.IO) {
                                    (listState as? PackListState.Success)?.items.orEmpty()
                                        .mapNotNull { it -> container.modUpdates.read(it.id)?.updates?.size?.takeIf { n -> n > 0 }?.let { n -> it.id to n } }.toMap()
                                }
                            }
                            // which modpack each pack is based on
                            val homeBases by produceState(emptyMap<PackId, String>(), listState) {
                                value = withContext(Dispatchers.IO) {
                                    (listState as? PackListState.Success)?.items.orEmpty()
                                        .mapNotNull { i -> dev.visualpakku.core.base.BaseStore.read(i.id.path)?.let { i.id to it.name } }.toMap()
                                }
                            }
                            HomeScreen(
                                (listState as? PackListState.Success)?.let { s -> PackListState.Success(s.items.filter { it.id.value !in studioProjects }) } ?: listState,
                                allChanges.mapValues { it.value.size },
                                fromStudio = studioReleases.entries.associate { (project, release) -> PackId(release) to PackId(project) },
                                onEditInStudio = openStudioProject,
                                onOpen = openPack, onRemove = packList::remove, onCreate = openImport,
                                links = homeInstances.mapValues { (_, i) -> HomeLink(i.launcher, i.name, i.iconPath,
                                    launchesDirectly = container.launchers.canLaunchInstance(i.launcher)) },
                                updateCounts = homeUpdates, sourceCounts = homeSources, bases = homeBases,
                                onReveal = { id -> reveal(id.path) }, onDelete = deletePack,
                                onPlay = { id ->
                                    homeInstances[id]?.let { inst -> scope.launch(Dispatchers.IO) {
                                        when (val r = container.launchers.launch(inst)) {
                                            is Outcome.Ok -> container.events.toast(
                                                if (r.value) tr("Starting ${inst.name} …", "Starte ${inst.name} …")
                                                else tr("${inst.launcher.displayName} is opening. Press Play on ${inst.name} there.", "${inst.launcher.displayName} öffnet sich. Drücke dort bei ${inst.name} auf Spielen."))
                                            is Outcome.Failure -> container.events.toast(r.error.message)
                                        }
                                    } }
                                },
                            )
                        }
                        is ImportViewModel -> ImportScreen(s, window, onClose = closeScreens, onOpenPakkuFolder = { closeScreens(); openFolder() },
                            onNewPack = { closeScreens(); openNewPack() })
                        is SyncViewModel -> SyncScreen(s, window, onClose = closeScreens, onReveal = reveal, onOpenUrl = openBrowser)
                        is dev.visualpakku.desktop.state.BaseUpdateViewModel -> BaseUpdateScreen(s, currentDetails?.summary?.name ?: "", onClose = closeScreens)
                        is dev.visualpakku.desktop.state.LauncherExportViewModel -> LauncherExportScreen(s, window,
                            onClose = { closeScreens(); linkVersion++ }, onReveal = reveal,
                            onLinkExisting = { openInstanceCheck() },
                            onFinishDownloads = { inst -> linkVersion++; exportTo(inst) })
                        is InstanceCheckViewModel -> InstanceCheckScreen(s, window,
                            onFix = exportTo, onReveal = reveal,
                            onReview = { closeScreens(); changesOpen = true },
                            onClose = closeScreens,
                            onLink = { inst ->
                                currentDetails?.let { d ->
                                    scope.launch {
                                        container.settings.write(container.settings.read().let { st -> st.copy(syncTargets = st.syncTargets + (d.summary.id.value to inst.root.toString())) })
                                        linkVersion++
                                        container.events.toast(tr("${inst.name} is now linked to this pack.", "${inst.name} ist jetzt mit diesem Pack verknüpft."))
                                    }
                                }
                            })
                        is SearchViewModel -> SearchScreen(s, onClose = closeScreens, inCart = { hit -> pending.addedSlugs.any { it in hit.slugs.values.map(String::lowercase) } },
                            onBrowseCurseForge = openCurseForgeBrowse)
                        SaveKey -> gitVm?.let { vm ->
                            SaveVersionScreen(
                                vm, currentDetails?.summary?.name.orEmpty(), canUpload = packSession != null || GitCli.isSsh(packRemote),
                                instanceName = launcherLink?.instanceName, launcher = launcherLink?.launcher, instanceNeeds = launcherLink?.pending,
                                onSync = { saveOpen = false; openSync() }, onOpenHistory = { saveOpen = false; packTab = "GIT" },
                                onClose = { saveOpen = false },
                            )
                        }
                        ChangesKey -> currentDetails?.let { d ->
                            ChangesScreen(
                                d, packChanges, review, canPush = packSession != null || GitCli.isSsh(packRemote),
                                onRemove = { key -> changes.remove(d.summary.id, key) },
                                onClear = { changes.clear(d.summary.id) },
                                onReview = { changes.startReview(d.summary.id) },
                                onApply = changes::apply,
                                onCommitMessage = changes::setCommitMessage,
                                onCommit = changes::commit,
                                onBackToCart = changes::backToCart,
                                onSync = { changes.close(); openSync() },
                                onClose = { changes.close(); changesOpen = false },
                                onGetNewThenUpload = changes::getNewThenUpload,
                                instanceName = launcherLink?.instanceName, launcher = launcherLink?.launcher,
                                issueDelta = pendingIssues,
                                onFix = { fix -> applyFix(d, fix) },
                                updateNotices = run {
                                    // planned updates read against the jars of the pack
                                    val report = (compatState as? CompatState.Ready)?.report
                                    val ids = packChanges.filterIsInstance<Change.Update>().map { it.projectId }.toSet()
                                    report?.check(ids.filter { it in report.updated }.toSet())?.map { describeIssue(it, ids) }.orEmpty()
                                },
                            )
                        }
                        DebugKey -> currentDetails?.let { d -> modSwitcher?.let { sw ->
                            CompositionLocalProvider(LocalModSwitcher provides sw) {
                                var guide by remember { mutableStateOf(!container.settings.read().debugGuideDismissed) }
                                DebugScreen(sw, d, onClose = { debugOpen = false }, onChangeVersion = pack::chooseVersion,
                                    guide = guide, onCloseGuide = { guide = false; scope.launch(Dispatchers.IO) { container.settings.write(container.settings.read().copy(debugGuideDismissed = true)) } },
                                    onReveal = { f -> runCatching { revealFile(f) }.onFailure { container.events.toast(tr("Could not open the folder: ", "Ordner konnte nicht geöffnet werden: ") + it.message) } },
                                    onOpenFile = { f -> scope.launch(Dispatchers.IO) { runCatching { Desktop.getDesktop().open(f.toFile()) }
                                        .onFailure { container.events.toast(tr("Could not open the file: ", "Datei konnte nicht geöffnet werden: ") + it.message) } } })
                            }
                        } }
                        IssuesKey -> currentDetails?.let { d ->
                            IssuesScreen(
                                d, issues, meta,
                                onFix = { fix -> applyFix(d, fix) },
                                onInspect = { id -> issuesOpen = false; pack.select(id) },
                                onClose = { issuesOpen = false },
                                // only those still occurring; the rest stay in the file but aren't worth showing
                                ignored = ignoredIssues.filter { ig -> allIssues.orEmpty().any { it.key == ig.key } },
                                onIgnore = ignoreIssue, onRestore = restoreIssue,
                                // files to download by hand, per issue; the Downloads folder is watched for them while this is open
                                manualFiles = issues.orEmpty().filter { it.kind == IssueKind.MANUAL_DOWNLOAD }.mapNotNull { i ->
                                    i.entryIds.singleOrNull()?.let(d::projectById)?.let { ManualDownloads.forProject(it) }?.let { i.key to it }
                                }.toMap(),
                                collect = { files -> withContext(Dispatchers.IO) { container.manualDownloads.collect(files) } },
                                onCollected = { manualCollected++ },
                            )
                        }
                        UpdatesKey -> currentDetails?.let { d ->
                            UpdatesScreen(d, updates, meta, busy, onCheck = pack::checkUpdates,
                                // into the planned changes, and show them
                                onApply = { ids -> pack.applyUpdatesAnyway(ids); closeScreens(); changesOpen = true },
                                onPin = pack::setPinned, onClose = { updatesOpen = false; updatesInitial = null },
                                initial = updatesInitial, compat = compatState)
                        }
                        else -> {
                        val studioJarIds by produceState(emptyMap<String, Set<String>>(), selected, currentDetails) {
                            value = selected?.let { withContext(Dispatchers.IO) { container.packCompat.knownModIds(it.path) } }.orEmpty()
                        }
                        // the item index per pack, read once per session
                        val studioItems = remember { java.util.concurrent.ConcurrentHashMap<String, dev.visualpakku.core.studio.items.ItemIndex>() }
                        val addStudioMod: suspend (dev.visualpakku.core.studio.ModRequirement) -> dev.visualpakku.studio.api.AddModResult = add@{ req ->
                            val d = currentDetails ?: return@add dev.visualpakku.studio.api.AddModResult.NotFound(tr("No pack is open.", "Kein Pack ist offen."))
                            val mc = d.summary.mcVersions.firstOrNull()
                            val loader = d.summary.loaders.firstOrNull()?.name
                            // CurseForge-only without a key: the browser is the only way
                            if (req.modrinth == null && !config.hasCurseForgeKey) return@add dev.visualpakku.studio.api.AddModResult.NeedsCurseForgeKey(
                                "https://www.curseforge.com/minecraft/mc-mods/${req.curseforge ?: req.name}")
                            val platforms = buildSet { if (req.modrinth != null) add(Platform.MODRINTH); if (req.curseforge != null && config.hasCurseForgeKey) add(Platform.CURSEFORGE) }
                            val slugs = setOfNotNull(req.modrinth, req.curseforge)
                            suspend fun find(forPack: Boolean) = (container.search.search(dev.visualpakku.core.model.SearchQuery(
                                req.modrinth ?: req.curseforge ?: req.name, ProjectKind.MOD, mc.takeIf { forPack }, loader.takeIf { forPack }), platforms) as? Outcome.Ok)
                                ?.value?.hits?.firstOrNull { h -> h.slugs.values.any { s -> slugs.any { it.equals(s, ignoreCase = true) } } }
                            val hit = find(forPack = true)
                            when {
                                hit != null -> {
                                    changes.add(d.summary.id, Change.Add(hit, ProjectKind.MOD, key = "add:${hit.key}"))
                                    dev.visualpakku.studio.api.AddModResult.Added
                                }
                                find(forPack = false) != null -> dev.visualpakku.studio.api.AddModResult.NotFound(
                                    tr("${req.name} has no version for Minecraft ${mc ?: "?"} with ${d.summary.loaders.firstOrNull()?.displayName ?: "this loader"} yet.",
                                        "${req.name} hat noch keine Version für Minecraft ${mc ?: "?"} mit ${d.summary.loaders.firstOrNull()?.displayName ?: "diesem Loader"}."))
                                else -> dev.visualpakku.studio.api.AddModResult.NotFound(tr("${req.name} wasn't found.", "${req.name} wurde nicht gefunden."))
                            }
                        }
                        val studioHost = currentDetails?.takeIf { inStudio && projectModules != null }?.let { d ->
                            val env = studioEnv
                            env.details = d; env.changes = packChanges; env.jarModIds = studioJarIds; env.instanceDir = linkedInstance?.gameDir
                            env.effectiveText = { rel -> changes.effectiveText(d.summary.id, rel) }
                            val edits = studioEdits.getOrPut(d.summary.id.value) { dev.visualpakku.desktop.studio.StudioEdits(d.summary.id.path) }
                            // Studio works on a working copy: module edits go straight into its files (undo is in the toolbar);
                            // mods and loader still go through the planned changes and their checks
                            env.stage = { c ->
                                if (c is Change.EditFiles) {
                                    runCatching { edits.apply(c) }.onFailure { container.events.error(it.message ?: it.toString()) }
                                    pack.refresh(); releaseTick++; gitRefresh++
                                } else changes.add(d.summary.id, c)
                            }
                            env.unstage = { key -> changes.remove(d.summary.id, key) }
                            env.itemIndex = {
                                studioItems[d.summary.id.value] ?: container.packCompat.itemIndex(d.summary.id.path, linkedInstance?.gameDir, d.summary.mcVersions.firstOrNull())
                                    .also { studioItems[d.summary.id.value] = it }
                            }
                            env.addMod = addStudioMod
                            env.openUrl = openBrowser
                            env.notify = { m, error -> if (error) container.events.error(m) else container.events.toast(m) }
                            env.showChanges = { closeScreens(); changesOpen = true }
                            env.availability = { reqs -> dev.visualpakku.core.studio.StudioCatalog.availability(reqs, d.summary, d.projects, studioJarIds) }
                            val enabled = projectModules!!
                            val entries = dev.visualpakku.desktop.studio.ModuleRules.entries(
                                dev.visualpakku.desktop.studio.BuiltInModules.all, dev.visualpakku.desktop.studio.BuiltInModules.ids, d, studioJarIds, enabled)
                            // the ready modules run (in dependency order); turned off or locked ones are stopped
                            moduleSession.sync(entries) { e ->
                                dev.visualpakku.desktop.studio.HostModuleContext(e.module.descriptor, env, moduleSession.services, moduleSession.scopeFor(e.id))
                            }
                            dev.visualpakku.desktop.ui.studio.StudioHost(
                                entries = entries, session = moduleSession,
                                releases = releaseInfo?.let { (rs, ch) -> dev.visualpakku.desktop.ui.studio.ReleaseActions(rs, ch, packChanges.size,
                                    release = { version, notes -> releaseProject(d, version, notes) },
                                    openInLibrary = studioReleases[d.summary.id.value]?.let { p -> { openPack(PackId(p)) } },
                                    packName = d.summary.name, reviewPlanned = { closeScreens(); changesOpen = true }) },
                                dashboardTick = studioDashTick,
                                onClose = openStudio,
                                test = dev.visualpakku.desktop.ui.studio.StudioTest(
                                    instance = linkedInstance?.let { "${it.launcher.displayName.substringBefore(' ')}: ${it.name}" },
                                    state = testState,
                                    run = { linkedInstance?.let { inst -> scope.launch { testState = testInInstance(d, inst) { testState = it } } } },
                                    setUp = { openExport(true) },
                                ),
                                edits = edits.history.toList(),
                                onUndo = {
                                    edits.undo()?.let { label -> container.events.toast(tr("Undone: $label", "Rückgängig: $label")) }
                                    pack.refresh(); releaseTick++; gitRefresh++
                                },
                                planned = packChanges.size,
                                problems = issues?.size ?: 0,
                                onProblems = { closeScreens(); issuesOpen = true },
                                staged = { id -> env.staged(id) != null },
                                unstage = { id -> changes.remove(d.summary.id, "files:$id") },
                                showChanges = { closeScreens(); changesOpen = true },
                                onToggle = { id, on ->
                                    val next = if (on) enabled + id else enabled - id
                                    projectModules = next
                                    roleScope.launch(Dispatchers.IO) {
                                        dev.visualpakku.desktop.studio.StudioProjectFile.write(d.summary.id.path, dev.visualpakku.desktop.studio.StudioProjectFile(next.sorted()))
                                    }
                                },
                                onAddMod = addStudioMod,
                                onOpenInLibrary = { selected?.let(openPack) },
                                onLeave = { selected?.let { id -> bindStudio(id, false); openStudio() } },
                            )
                        }
                        CompositionLocalProvider(LocalCompat provides compatState,
                            LocalOpenUpdates provides { ids: Set<String> -> pack.applyUpdates(ids) },
                            LocalModpackLinking provides ModpackLinking(
                                search = { q ->
                                    val platforms = buildSet { add(Platform.MODRINTH); if (config.hasCurseForgeKey) add(Platform.CURSEFORGE) }
                                    (container.search.search(dev.visualpakku.core.model.SearchQuery(q, ProjectKind.MODPACK, null, null), platforms) as? Outcome.Ok)?.value?.hits.orEmpty()
                                },
                                versions = { hit -> (container.modpacks.versions(hit) as? Outcome.Ok)?.value.orEmpty() },
                                link = { hit, v ->
                                    val id = selected
                                    if (id == null) tr("No pack is open.", "Kein Pack ist offen.")
                                    else when (val r = container.baseUpdater.link(id, dev.visualpakku.core.importing.BaseSource(
                                        v.platform, hit.key.removePrefix("cf:"), hit.slugs[v.platform], hit.name, hit.iconUrl, v.id, v.versionNumber), v)) {
                                        is Outcome.Ok -> {
                                            packBase = r.value
                                            container.events.toast(tr("Linked to ${hit.name} ${v.versionNumber}.", "Mit ${hit.name} ${v.versionNumber} verknüpft."))
                                            null
                                        }
                                        is Outcome.Failure -> r.error.message
                                    }
                                },
                            ),
                            LocalModSwitcher provides modSwitcher,
                            LocalBase provides packBase?.let { b ->
                                BaseView(
                                    b.name, b.versionNumber, b.iconUrl, baseEntries, baseNewer, baseError,
                                    pageUrl = if (b.platformEnum == Platform.CURSEFORGE) b.slug?.let { "https://www.curseforge.com/minecraft/modpacks/$it" }
                                        else "https://modrinth.com/modpack/${b.slug ?: b.projectId}",
                                    planned = packChanges.filterIsInstance<Change.UpdateBase>().firstOrNull()?.versionNumber,
                                    drift = baseDrift, locked = baseLocked, onCustomize = { customizeAsk = true }, unlockTick = unlockTick,
                                    onReview = {
                                        val id = selected; val newer = baseNewer
                                        if (id != null && !newer.isNullOrEmpty()) {
                                            closeScreens()
                                            baseUpdateVm = dev.visualpakku.desktop.state.BaseUpdateViewModel(id, b, newer, container.baseUpdater, container.operations) { change ->
                                                changes.add(id, change); closeScreens(); changesOpen = true
                                            }
                                        }
                                    },
                                    onCheck = { baseCheck++ },
                                    onOpenPage = { (if (b.platformEnum == Platform.CURSEFORGE) b.slug?.let { "https://www.curseforge.com/minecraft/modpacks/$it" } else "https://modrinth.com/modpack/${b.slug ?: b.projectId}")?.let(openBrowser) },
                                    onUnlink = {
                                        selected?.let { id -> scope.launch(Dispatchers.IO) { dev.visualpakku.core.base.BaseStore.remove(id.path) } }
                                        packBase = null
                                        container.events.toast(tr("Unlinked from ${b.name}. Its mods stay in the pack.", "Von ${b.name} gelöst. Seine Mods bleiben im Pack."))
                                    },
                                )
                            }) { PackScreen(
                            packState, updates, busy, actions, meta, initialTab = packTab,
                            selection = PackSelection(deps, issues, selectedProject, pack::select, pack::addDependency, pending,
                                pendingIssues = pendingIssues, onShowChanges = { closeScreens(); changesOpen = true }, addedDates = addedDates,
                                gitStatus = packGitStatus, sources = packSources, onLinkSources = linkSources, launcherLink = launcherLink,
                                todo = playTodo,
                                flow = PackFlowState(
                                    instanceName = launcherLink?.instanceName, launcher = launcherLink?.launcher,
                                    onlyInGame = launcherLink?.untracked?.size ?: 0, notInGame = launcherLink?.pending,
                                    onlyInGameAreMods = launcherLink?.untracked.orEmpty().all { it.startsWith("mods/") },
                                    instanceMc = linkedInstance?.mcVersion, instanceIcon = linkedInstance?.iconPath,
                                    duplicatesInGame = launcherLink?.duplicates?.size ?: 0,
                                    loaderChange = launcherLink?.loader,
                                    // mods the loader version is too old for (none once a fitting version is planned)
                                    loaderUnmet = loaderInfo?.let { li ->
                                        val planned = packChanges.filterIsInstance<Change.SetLoader>().firstOrNull()?.to
                                        if (planned != null) li.unmetBy(planned) else li.unmet
                                    }.orEmpty(),
                                    loader = loaderInfo,
                                    launchesDirectly = linkedInstance?.let { container.launchers.canLaunchInstance(it.launcher) } ?: true,
                                    instanceLoader = linkedInstance?.let { i -> listOfNotNull(i.loader?.replaceFirstChar { it.uppercase() }, i.loaderVersion).joinToString(" ").ifBlank { null } },
                                    planned = packChanges.size, plannedProblems = pendingIssues?.introduced?.size ?: 0,
                                    tracked = packGitStatus?.isRepo == true, hasRemote = packGitStatus?.remoteUrl != null,
                                    notSaved = packGitStatus?.changes?.size ?: 0, notShared = packGitStatus?.ahead ?: 0, incoming = packGitStatus?.behind ?: 0,
                                    errors = issues.orEmpty().count { it.severity == IssueSeverity.ERROR },
                                    warnings = issues.orEmpty().count { it.severity == IssueSeverity.WARNING },
                                    updates = (updates as? UpdatesState.Checked)?.available?.size,
                                    sourceMoves = packSources?.findings.orEmpty().filter { f ->
                                        val id = when (f) { is ResyncFinding.LocalFileOnPlatform -> f.localId; is ResyncFinding.AlsoOnPlatform -> f.projectId }
                                        id !in pending.linking
                                    }.map { dev.visualpakku.desktop.ui.moveOf(it) },
                                ),
                                hasCurseForgeKey = config.hasCurseForgeKey,
                                sourcePage = { f -> container.resync.pageUrl(f) },
                                configModIds = { selected?.let { container.packCompat.knownModIds(it.path) }.orEmpty() },
                                instanceDir = linkedInstance?.gameDir,
                                loader = loaderInfo,
                                plannedLoader = packChanges.filterIsInstance<Change.SetLoader>().firstOrNull()?.to,
                                onSetLoader = pack::setLoaderVersion,
                                // a saved config changes what the instance is missing and what Git shows
                                onConfigSaved = { linkVersion++; gitRefresh++ },
                                configChanges = packChanges.filterIsInstance<Change.EditConfig>().associate { it.relPath to it.text },
                                studio = studioHost,
                                onConfigChange = { f, text, n ->
                                    selected?.let { id ->
                                        if (text == null) changes.remove(id, "config:${f.relPath}")
                                        else changes.add(id, Change.EditConfig(f.relPath, text, n, f.projectId))
                                    }
                                },
                                onSearchSources = { p ->
                                    val d = currentDetails
                                    // a local file: ask the jar what mod it is (mods.toml / fabric.mod.json)
                                    val meta = if (p.isLocal) d?.summary?.id?.path?.let { dir -> LocalFiles.pathOf(dir, p.id) }
                                        ?.let { f -> withContext(Dispatchers.IO) { ModMetadata.read(f) } } else null
                                    val hits = sourceQueries(p, meta).take(2).flatMap { text ->
                                        val q = SearchQuery(text, p.kind, d?.summary?.mcVersions?.firstOrNull(),
                                            d?.summary?.loaders?.firstOrNull()?.name?.takeIf { p.kind == ProjectKind.MOD }, limit = 6)
                                        (container.search.search(q, setOf(Platform.MODRINTH, Platform.CURSEFORGE))
                                            as? Outcome.Ok)?.value?.hits.orEmpty()
                                    }.distinctBy { it.key }
                                    SourceSearch(rankSources(hits, meta).take(8),
                                        meta?.let { m -> listOfNotNull(m.name, m.id?.let { "($it)" }).joinToString(" ").ifBlank { null } })
                                },
                                onLinkLookup = { p, platform, input ->
                                    val id = selected
                                    when (val r = id?.let { container.resync.lookup(it, p.id, platform, input) }) {
                                        null -> null
                                        is Outcome.Ok -> {
                                            val f = r.value
                                            changes.add(id, Change.Resync(f.key, resyncLabel(f), projectId = p.id))
                                            container.events.toast(tr("${p.name}: link to ${platform.displayName} added to the planned changes.",
                                                "${p.name}: Verknüpfung mit ${platform.displayName} zu den geplanten Änderungen hinzugefügt."))
                                            null
                                        }
                                        is Outcome.Failure -> r.error.message
                                    }
                                },
                                pakkuSettings = { p ->
                                    val staged = pending.let { _ -> pack.stagedSettings(p.id) }
                                    PakkuSettingsActions(
                                        view = pakkuView,
                                        plannedSide = pending.sides[p.id],
                                        planned = (staged as? Change.Settings)?.settings,
                                        onSide = { side -> pack.setSide(p, side) },
                                        onSettings = { st -> pack.stageSettings(p.id, st) },
                                    )
                                },
                                flowActions = PackFlowActions(
                                    onUpdateLoader = { v -> pack.setLoaderVersion(v) },
                                    onLinkInstance = { openInstanceCheck() },
                                    onCheckInstance = { openInstanceCheck(linkedInstance) },
                                    onTakeIntoPack = { openInstanceCheck(linkedInstance) },
                                    onExport = openSync,
                                    onReviewPlanned = { closeScreens(); changesOpen = true },
                                    onShare = { gitAction("Push") { s2, dir -> container.packGit.push(dir, s2.token) } },
                                    onGetNew = { gitAction("Pull") { s2, dir -> container.packGit.pull(dir, s2.token, s2.identity) } },
                                    onOpenProblems = { closeScreens(); issuesOpen = true },
                                    onOpenUpdates = { closeScreens(); updatesOpen = true },
                                    onOpenInstanceFolder = { linkedInstance?.let { reveal(it.gameDir) } },
                                    onDebug = if (modSwitcher != null) ({ closeScreens(); debugOpen = true }) else null,
                                    onInstallElsewhere = { openExport(true) },
                                    onPlay = linkedInstance?.let { inst -> {
                                        scope.launch(Dispatchers.IO) {
                                            when (val r = container.launchers.launch(inst)) {
                                                is Outcome.Ok -> container.events.toast(
                                                    if (r.value) tr("Starting ${inst.name} …", "Starte ${inst.name} …")
                                                    else tr("${inst.launcher.displayName} is opening. Press Play on ${inst.name} there.", "${inst.launcher.displayName} öffnet sich. Drücke dort bei ${inst.name} auf Spielen."))
                                                is Outcome.Failure -> container.events.toast(r.error.message)
                                            }
                                        }
                                        Unit
                                    } },
                                    onInstanceSettings = linkedInstance?.let { { } },
                                    onFixDuplicates = { duplicatesOpen = true },
                                )),
                            loadingName = (listState as? PackListState.Success)?.items
                                ?.firstOrNull { it.id == selected }?.let { (it as? PackListItem.Loaded)?.summary?.name },
                        ) }
                        }
                    }
                    }
                  }
                }
                }
                }
                if (!editorMode) Footer(onOpenUrl = openBrowser)
            }
          }

            // -- browsing CurseForge in the browser, over the whole window --
            cfBrowse?.let { b ->
                CurseForgeBrowseModal(b,
                    onReview = { b.dispose(); cfBrowse = null; closeScreens(); changesOpen = true },
                    onClose = { b.dispose(); cfBrowse = null })
            }

            // -- first-run guide, over the whole window --
            AnimatedVisibility(onboardingOpen, enter = fadeIn(), exit = fadeOut(tween(400))) {
                onboardingVm?.let { vm ->
                  // the guide covers the window: its logo stays a picture, not a way out
                  CompositionLocalProvider(LocalGoHome provides null) {
                    OnboardingScreen(
                        vm,
                        githubLogin = githubSession?.login,
                        githubSource = githubSession?.source?.displayName,
                        loginState = loginState,
                        onDetectGitHub = startLogin,
                        onUseExisting = account::useExisting,
                        onBrowserLogin = { account.startBrowserLogin(openBrowser) },
                        onFinish = finishOnboarding,
                        curseForgeSource = when (config.keySource) {
                            AppConfig.KeySource.NONE -> null
                            AppConfig.KeySource.SETTINGS -> tr("saved", "gespeichert")
                            AppConfig.KeySource.PAKKU_CLI -> tr("from the Pakku CLI", "aus der Pakku CLI")
                            AppConfig.KeySource.ENVIRONMENT -> tr("environment variable", "Umgebungsvariable")
                            AppConfig.KeySource.FILE -> AppConfig.LOCAL_PROPERTIES
                        },
                        onSaveCurseForgeKey = { key -> container.saveCurseForgeKey(key) },
                        onOpenUrl = openBrowser,
                        onLanguage = { lang -> scope.launch { container.settings.write(container.settings.read().copy(language = lang.code)) } },
                        onOpenPack = { id -> openPack(id) },
                        window = window,
                    )
                  }
                }
            }

            // -- overlays --
            if (shareOpen) currentDetails?.let { d ->
                val full = GitHubClient.fullNameOf(packRemote)
                if (full != null) {
                    val repoInfo by produceState<GitHubRepo?>(null, full, githubSession) {
                        value = githubSession?.let { s -> (container.github.repo(s.token, full) as? Outcome.Ok)?.value }
                    }
                    ShareDialog(
                        d.summary.name, "https://github.com/$full", repoInfo, signedIn = githubSession != null,
                        onInvite = { user ->
                            val s = githubSession
                            if (s == null) tr("Sign in first.", "Bitte zuerst anmelden.")
                            else (container.github.invite(s.token, full, user) as? Outcome.Failure)?.error?.message
                        },
                        onOpenUrl = openBrowser, onDismiss = { shareOpen = false },
                    )
                }
            }
            newPack?.let { vm -> NewPackDialog(vm, window) { vm.dispose(); newPack = null } }
            when (val d = packDialog) {
                is PackDialog.ChooseVersion -> ChooseVersionDialog(d.choice, onUse = { v -> pack.useVersion(d.choice.entry, v) }, onDismiss = pack::dismissDialog)
                is PackDialog.ConfirmRemoval -> RemovalDialog(d.plan, onConfirm = { ids -> pack.confirmRemoval(d.plan.target.id, ids) }, onDismiss = pack::dismissDialog)
                is PackDialog.ConfirmAddition -> AdditionDialog(d.plan, d.applying, onConfirm = pack::confirmAddition, onDismiss = pack::dismissDialog)
                // updating opens the update manager with these selected
                is PackDialog.UpdateWizard -> LaunchedEffect(d) {
                    pack.dismissDialog(); closeScreens(); updatesInitial = d.initial; updatesOpen = true
                }
                null -> Unit
            }
            // the first change to a pack that's still exactly its modpack: confirm customizing it
            val held by changes.held.collectAsState()
            val heldRelease = held?.takeIf { it.pack.value in releasePaths }
            if (heldRelease != null) {
                val project = studioReleases.entries.firstOrNull { it.value == heldRelease.pack.value }?.key
                Modal({ changes.dropHeld() }, width = 480.dp) {
                    DialogTitle(tr("This pack is released from Studio", "Dieses Pack wird aus dem Studio veröffentlicht"),
                        tr("Players get it as released. To change it, edit the project in Studio and release a new version.",
                            "Spieler bekommen es so, wie es veröffentlicht ist. Um es zu ändern, bearbeite das Projekt im Studio und veröffentliche eine neue Version."))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = { changes.dropHeld() }) { Text(tr("Cancel", "Abbrechen")) }
                        project?.let { p -> BlockButton(onClick = { changes.dropHeld(); openStudioProject(PackId(p)) }) { IconLabel(Icons.Sparkles, tr("Edit in Studio", "Im Studio bearbeiten")) } }
                    }
                }
            }
            else packBase?.takeIf { held != null || customizeAsk }?.let { b ->
                CustomizeDialog(b.name, b.versionNumber, held?.change?.let(::changeLabel),
                    onConfirm = confirmCustomize, onDismiss = { customizeAsk = false; changes.dropHeld() })
            }
            localFile?.let { file ->
                AddLocalFileDialog(
                    file,
                    onConfirm = { kind, side -> localFile = null; pack.addLocalFile(file, kind, side) },
                    onDismiss = { localFile = null },
                )
            }
            // "installed twice": pick the file to keep, the rest goes to the instance's backups
            if (duplicatesOpen) {
                val inst = linkedInstance
                val link = launcherLink
                if (inst == null || link == null || link.duplicates.isEmpty()) duplicatesOpen = false
                else DuplicateFixModal(
                    link.duplicates, inst.gameDir,
                    packFiles = link.duplicates.flatMap { it.files }.filter { it !in link.untracked }.toSet(),
                    onRemove = { paths ->
                        if (container.launchers.gameRunning(inst)) tr("Minecraft is running from ${inst.name}. Close the game first.", "Minecraft läuft gerade aus ${inst.name}. Bitte erst das Spiel schließen.")
                        else runCatching { InstanceEdits.remove(inst.gameDir, paths) }.fold({ r ->
                            container.events.toast(trn(paths.size, "Moved 1 file to the backups of ${inst.name}.", "Moved ${paths.size} files to the backups of ${inst.name}.",
                                "1 Datei in die Sicherungen von ${inst.name} verschoben.", "${paths.size} Dateien in die Sicherungen von ${inst.name} verschoben."))
                            linkVersion++
                            null
                        }, { it.message ?: it.toString() })
                    },
                    onClose = { duplicatesOpen = false },
                )
            }
            // -- settings, over the whole window --
            AnimatedVisibility(settingsOpen, enter = Motion.overlayEnter, exit = Motion.overlayExit) {
                var autoMods by remember { mutableStateOf(container.settings.read().autoCheckModUpdates) }
                var packDir by remember { mutableStateOf(container.defaultPackDir()) }
                SettingsScreen(
                    onClose = { settingsOpen = false; settingsTab = SettingsTab.GENERAL },
                    onLanguage = { lang -> scope.launch { container.settings.write(container.settings.read().copy(language = lang.code)) } },
                    autoModUpdates = autoMods,
                    onAutoModUpdates = { on -> autoMods = on; scope.launch { container.settings.write(container.settings.read().copy(autoCheckModUpdates = on)) } },
                    updateState = updateState, appAutoCheck = updateAutoCheck, onAppAutoCheck = appUpdate::setAutoCheck, onCheckApp = { appUpdate.check() },
                    githubLogin = githubSession?.login, githubSource = githubSession?.source?.displayName,
                    onGitHubLogin = startLogin, onGitHubLogout = account::logout,
                    config = config, currentKey = container.settings.read().curseForgeApiKey.orEmpty(),
                    onSaveKey = { key ->
                        container.saveCurseForgeKey(key)
                        container.events.toast(if (key.isBlank()) tr("CurseForge key removed.", "CurseForge-Key entfernt.") else tr("CurseForge key saved.", "CurseForge-Key gespeichert."))
                    },
                    onOpenUrl = openBrowser,
                    tokenHosts = tokenHosts, onRemoveToken = account::removeHostToken,
                    packDir = packDir,
                    onPickPackDir = {
                        FolderPicker.pick(tr("Folder for new packs", "Ordner für neue Packs"), window, packDir)?.let { d ->
                            packDir = d
                            scope.launch { container.settings.write(container.settings.read().copy(defaultPackDir = d.toString())) }
                        }
                    },
                    dataDir = config.dataDir,
                    caches = listOf(
                        CacheDir(tr("Mod info and icons", "Mod-Infos und Icons"), null, config.dataDir.resolve("cache")),
                        CacheDir(tr("Downloaded mod files", "Heruntergeladene Mod-Dateien"), null, config.dataDir.resolve("jar-cache")),
                        CacheDir(tr("Update check results", "Ergebnisse der Update-Suche"), null, config.dataDir.resolve("mod-updates")),
                        CacheDir(tr("Pack check results", "Ergebnisse der Pack-Prüfung"),
                            tr("Better sources, problems and the instance comparison of every pack.", "Bessere Quellen, Probleme und der Instanz-Vergleich jedes Packs."),
                            config.dataDir.resolve("pack-checks"), onClear = { container.checks.forget() }),
                        CacheDir(tr("Scanned mod files", "Gelesene Mod-Dateien"),
                            tr("Without it, every mod is read again the next time a pack opens.", "Ohne ihn wird beim nächsten Öffnen eines Packs jeder Mod neu gelesen."),
                            config.dataDir.resolve("hash-cache"), onClear = { container.hashCache.clear() }),
                        CacheDir(tr("Mod dependencies", "Mod-Abhängigkeiten"), null, config.dataDir.resolve("mod-info")),
                        CacheDir(tr("Mods downloaded by hand", "Von Hand geladene Mods"),
                            tr("CurseForge mods whose authors block other apps. Cleared, you download them again.",
                                "CurseForge-Mods, deren Autoren andere Apps sperren. Geleert, lädst du sie erneut."), config.dataDir.resolve("curseforge-downloads")),
                        CacheDir(tr("Browser downloads for planned changes", "Browser-Downloads für geplante Änderungen"), null, config.dataDir.resolve("browser-downloads")),
                        CacheDir(tr("Exports for launchers", "Exporte für Launcher"),
                            tr("Pack files handed to a launcher to import.", "Pack-Dateien, die einem Launcher zum Import übergeben wurden."), config.dataDir.resolve("exports")),
                    ),
                    onReveal = reveal,
                    logsDir = AppLog.dir, onOpenLog = ::openLog,
                    onShowTour = { settingsOpen = false; closeScreens(); packList.select(null); onboardingOpen = true },
                    keybinds = run {
                        val found by produceState(emptyList<GameInstance>()) { value = withContext(Dispatchers.IO) { container.discovery.discover() } }
                        // every action the linked instances know, to give one a key
                        val known by produceState(emptySet<String>(), keysVersion) {
                            value = withContext(Dispatchers.IO) {
                                container.settings.read().syncTargets.values.flatMap { root ->
                                    runCatching { dev.visualpakku.core.keybinds.KeybindSync.read(Path.of(root).let { r -> container.discovery.inspect(r)?.gameDir ?: r }) }.getOrNull()?.keys.orEmpty()
                                }.toSet()
                            }
                        }
                        MyKeybindsUi(
                            known = known,
                            binds = keySettings.myKeybinds,
                            onSet = { a, v -> updateKeys { it.copy(myKeybinds = it.myKeybinds + (a to v)) } },
                            onRemove = { a -> updateKeys { it.copy(myKeybinds = it.myKeybinds - a) } },
                            onClear = { updateKeys { it.copy(myKeybinds = emptyMap()) } },
                            instances = found,
                            onImport = { inst -> runKeys {
                                val keys = dev.visualpakku.core.keybinds.KeybindSync.read(inst.gameDir)
                                if (keys.isNullOrEmpty()) tr("${inst.name} has no keybinds to import yet. Start the game from it once, then try again. Minecraft versions before 1.13 aren't supported.",
                                    "${inst.name} hat noch keine Keybinds zum Importieren. Starte das Spiel einmal daraus und versuch es dann noch mal. Minecraft-Versionen vor 1.13 werden nicht unterstützt.")
                                else {
                                    editKeys { it.copy(myKeybinds = it.myKeybinds + keys) }
                                    trn(keys.size, "Imported 1 keybind from ${inst.name}.", "Imported ${keys.size} keybinds from ${inst.name}.", "1 Keybind aus ${inst.name} importiert.", "${keys.size} Keybinds aus ${inst.name} importiert.")
                                }
                            } },
                            busy = keysBusy,
                        )
                    },
                    initialTab = settingsTab,
                )
            }

            // The setup wizard shows the login choices inline.
            uploadLinkReview?.let { (id, list) ->
                SourcesReviewDialog(list, pageOf = { f -> container.resync.pageUrl(f) },
                    onLink = { picked -> linkSourcesIn(id, picked); uploadLinkReview = null }) { uploadLinkReview = null }
            }
            container.uploadGuard.pending.collectAsState().value?.let { r -> UploadCheckDialog(r, container.uploadGuard::answer) }
            if (!(onboardingOpen && loginState is LoginState.Choosing)) GitHubLoginDialog(loginState, onOpen = openBrowser, onRetry = startLogin, onCancel = account::cancelLogin,
                onUseExisting = account::useExisting, onBrowserLogin = { account.startBrowserLogin(openBrowser) })
            OperationsIndicator(running, Modifier.align(Alignment.BottomEnd).padding(20.dp))
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 44.dp)) { data -> AppToast(data) }
        }
      }
    }
}

/** Navigation depth, so going "deeper" slides forward and going back slides backward. */
private fun depth(screen: Any): Int = when (screen) {
    HomeKey, StudioHomeKey -> 0
    MainScreen -> 1
    else -> 2
}

private object HomeKey
private object StudioHomeKey
private object MainScreen
private object UpdatesKey
private object IssuesKey
private object DebugKey
private object ChangesKey
private object SaveKey

/** Opens the current log file in the default text editor (falls back to its folder). */
fun openLog() {
    val file = AppLog.file ?: return
    System.out.flush(); System.err.flush()
    runCatching { Desktop.getDesktop().open(file.toFile()) }
        .recoverCatching { Desktop.getDesktop().open(file.parent.toFile()) }
}

/**
 * Shows [dir] in the file manager. A folder whose name ends like a bundle (`Pack.app`) would be
 * launched by "open", so on macOS such a folder is revealed in its parent instead.
 */
/** Shows [file] selected in the file manager (or opens its folder where that isn't possible). */
private fun revealFile(file: Path) {
    val desktop = Desktop.getDesktop()
    if (Files.isRegularFile(file) && desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) desktop.browseFileDirectory(file.toFile())
    else revealFolder(if (Files.isRegularFile(file)) file.parent else file)
}

private fun revealFolder(dir: Path) {
    val desktop = Desktop.getDesktop()
    val name = dir.fileName?.toString().orEmpty()
    val bundleLike = '.' in name.trimStart('.')
    val isMac = System.getProperty("os.name").lowercase().contains("mac")
    if (isMac && bundleLike && desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) desktop.browseFileDirectory(dir.toFile())
    else if (!bundleLike || !isMac) desktop.open(dir.toFile())
}
