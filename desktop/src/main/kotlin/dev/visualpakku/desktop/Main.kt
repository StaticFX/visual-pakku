package dev.visualpakku.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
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
import dev.visualpakku.desktop.state.SearchViewModel
import dev.visualpakku.desktop.state.SyncViewModel
import dev.visualpakku.desktop.state.ExportViewModel
import dev.visualpakku.desktop.state.ImportViewModel
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.nio.file.Path
import kotlin.io.path.createDirectories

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
    val installer: ProjectInstaller = PakkuProjectInstaller()
    val metadata: MetadataService = ModrinthMetadataService(initial.dataDir.resolve("cache"))
    val discovery = InstanceDiscovery()
    val syncer = InstanceSyncer()
    val exporter = PackExporter()
    val importer = PakkuImporter { _config.value.hasCurseForgeKey }
    val packGit = dev.visualpakku.core.git.PackGit()
    val github = dev.visualpakku.core.git.GitHubClient { AppConfig.githubClientId(dataDir = initial.dataDir) }
    val library = PackLibrary(initial.dataDir)
    val events = AppEvents()
    val operations = Operations()

    fun defaultPackDir(): Path = settings.read().defaultPackDir?.let(Path::of)
        ?: Path.of(System.getProperty("user.home"), "Visual Pakku")

    suspend fun saveCurseForgeKey(key: String) {
        settings.write(settings.read().copy(curseForgeApiKey = key.ifBlank { null }))
        val reloaded = AppConfig.load(dataDir = _config.value.dataDir)
        PakkuBootstrap.configure(reloaded)
        _config.value = reloaded
    }
}

fun main() {
    dev.visualpakku.core.config.AppDirs.migrateLegacy()
    val container = AppContainer()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Visual Pakku",
            state = rememberWindowState(size = DpSize(1320.dp, 860.dp)),
        ) {
            // Native window background: without it, resizes and screen transitions flash white.
            LaunchedEffect(Unit) { window.background = dev.visualpakku.desktop.theme.AppTheme.windowBackground }
            App(container, window)
        }
    }
}

@Composable
fun App(container: AppContainer, window: ComposeWindow) {
    val packList = remember { PackListViewModel(container.repository, container.library, container.events) }
    val pack = remember {
        PackViewModel(container.repository, container.editor, container.metadata, container.installer, container.events, container.operations, onSummaryChanged = { packList.reload() })
    }
    DisposableEffect(Unit) { onDispose { packList.dispose(); pack.dispose() } }

    val config by container.config.collectAsState()
    val listState by packList.state.collectAsState()
    val selected by packList.selected.collectAsState()
    val packState by pack.state.collectAsState()
    val updates by pack.updates.collectAsState()
    val busy by pack.busy.collectAsState()
    val packDialog by pack.dialog.collectAsState()
    val meta by pack.meta.collectAsState()
    val deps by pack.deps.collectAsState()
    val selectedProject by pack.selected.collectAsState()
    // Issues are recomputed whenever pack data or the dependency graph changes.
    val issues = remember(packState, deps) {
        (packState as? PackState.Success)?.details?.let { d -> deps?.let { dev.visualpakku.core.issues.PackIssues.analyze(d, it) } }
    }
    var searchVm by remember { mutableStateOf<SearchViewModel?>(null) }
    var syncVm by remember { mutableStateOf<SyncViewModel?>(null) }
    var importVm by remember { mutableStateOf<ImportViewModel?>(null) }
    var updatesOpen by remember { mutableStateOf(false) }
    var issuesOpen by remember { mutableStateOf(false) }
    val closeSearch: () -> Unit = {
        searchVm?.dispose(); searchVm = null
        syncVm?.dispose(); syncVm = null
        importVm?.dispose(); importVm = null
        updatesOpen = false
        issuesOpen = false
    }
    val reveal: (Path) -> Unit = { dir ->
        runCatching { Desktop.getDesktop().open(dir.toFile()) }
            .onFailure { container.events.toast("Ordner konnte nicht geöffnet werden: ${it.message}") }
    }
    val running by container.operations.running.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val account = remember { dev.visualpakku.desktop.state.GitHubAccount(container.settings, container.github, container.events) }
    DisposableEffect(Unit) { onDispose { account.dispose() } }
    val githubSession by account.session.collectAsState()
    val loginState by account.login.collectAsState()
    val openBrowser: (String) -> Unit = { url -> runCatching { Desktop.getDesktop().browse(java.net.URI(url)) } }
    val startLogin: () -> Unit = { account.startLogin(openBrowser) }
    var newPack by remember { mutableStateOf<NewPackViewModel?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var localFile by remember { mutableStateOf<Path?>(null) }

    LaunchedEffect(selected) {
        // Switching packs closes pack-specific screens, but not the import wizard.
        searchVm?.dispose(); searchVm = null
        syncVm?.dispose(); syncVm = null
        updatesOpen = false
        issuesOpen = false
        pack.show(selected)
    }
    LaunchedEffect(Unit) { container.events.messages.collect { snackbar.showSnackbar(it) } }

    val openFolder: () -> Unit = {
        FolderPicker.pick("Pakku-Pack-Ordner öffnen", window)?.let(packList::openFolder)
    }
    val openNewPack: () -> Unit = {
        newPack?.dispose()
        val dir = container.defaultPackDir()
        runCatching { dir.createDirectories() }
        newPack = NewPackViewModel(container.catalog, container.editor, dir, config.hasCurseForgeKey) { id ->
            newPack?.dispose(); newPack = null
            packList.addCreated(id)
            container.events.toast("Pack angelegt.")
        }
    }
    val currentDetails = (packState as? PackState.Success)?.details
    val openImport: () -> Unit = {
        closeSearch()
        val dir = container.defaultPackDir()
        runCatching { dir.createDirectories() }
        importVm = ImportViewModel(container.importer, container.packGit, account, container.discovery, dir, config.hasCurseForgeKey, container.operations) { id ->
            importVm?.dispose(); importVm = null
            packList.addCreated(id)
            container.events.toast("Pack importiert.")
        }
    }
    val exportVm = remember(currentDetails?.summary) {
        currentDetails?.summary?.let { ExportViewModel(it, container.exporter, container.settings, container.operations) }
    }
    DisposableEffect(exportVm) { onDispose { exportVm?.dispose() } }
    val gitVm = remember(currentDetails?.summary?.id) {
        currentDetails?.summary?.let {
            dev.visualpakku.desktop.state.GitViewModel(it, container.packGit, account, container.events, container.operations) { pack.refresh() }
        }
    }
    DisposableEffect(gitVm) { onDispose { gitVm?.dispose() } }
    // Pack changes (add/remove/update) change files: refresh the local git status.
    LaunchedEffect(currentDetails) { gitVm?.refresh(fetch = false) }

    val actions = PackScreenActions(
        onRetry = { pack.refresh(); packList.reload() },
        onOpenFolder = openFolder,
        onCheckUpdates = pack::checkUpdates,
        onApplyUpdates = pack::applyUpdates,
        onAddLocalFile = {
            FolderPicker.pickFile("Mod-, Resource-Pack- oder Shader-Datei wählen", window, setOf("jar", "zip"))
                ?.let { localFile = it }
        },
        onSaveInfo = pack::updateInfo,
        onRevealFolder = { currentDetails?.summary?.id?.path?.let(reveal) },
        onOpenSearch = {
            currentDetails?.let { d ->
                searchVm?.dispose()
                searchVm = SearchViewModel(
                    d, container.search, container.installer, config.hasCurseForgeKey,
                    container.events, container.operations, onAdded = { pack.refresh() },
                )
            }
        },
        onOpenUpdates = { updatesOpen = true },
        onOpenIssues = { issuesOpen = true },
        onOpenSync = {
            currentDetails?.let { d ->
                syncVm?.dispose()
                syncVm = SyncViewModel(d.summary, container.discovery, container.syncer, container.settings, container.operations)
            }
        },
        exportTab = { exportVm?.let { ExportPanel(it, window, reveal) } },
        gitTab = { gitVm?.let { GitPanel(it, githubSession, startLogin) } },
        onNewPack = { openNewPack() },
        onImport = { openImport() },
        project = ProjectActions(
            onSideChange = pack::setSide,
            onRemove = pack::requestRemoval,
            onUpdate = { entry: ProjectEntry -> pack.applyUpdates(setOf(entry.id)) },
            onSelect = { entry: ProjectEntry -> pack.select(if (selectedProject == entry.id) null else entry.id) },
        ),
    )

    VisualPakkuTheme {
      CompositionLocalProvider(LocalMetadata provides container.metadata) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(
                    state = listState,
                    selected = selected,
                    onSelect = packList::select,
                    onRemove = packList::remove,
                    onOpenFolder = openFolder,
                    onNewPack = openNewPack,
                    onImport = openImport,
                    onOpenSettings = { settingsOpen = true },
                    curseForgeEnabled = config.hasCurseForgeKey,
                )
                VerticalDivider(Modifier.width(1.dp), color = MaterialTheme.colorScheme.outline)
                // Each screen carries its own ViewModel so the outgoing screen can keep rendering while it animates out.
                val screen: Any = importVm ?: syncVm ?: searchVm ?: (when {
                    updatesOpen && currentDetails != null -> UpdatesKey
                    issuesOpen && currentDetails != null -> IssuesKey
                    else -> MainScreen
                })
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = { with(Motion) { slide(forward = targetState != MainScreen) } },
                    contentKey = { it::class },
                    modifier = Modifier.weight(1f).background(MaterialTheme.colorScheme.background),
                ) { s ->
                    when (s) {
                        is ImportViewModel -> ImportScreen(s, window, onClose = closeSearch, onOpenPakkuFolder = { closeSearch(); openFolder() })
                        is SyncViewModel -> SyncScreen(s, window, onClose = closeSearch, onReveal = reveal)
                        is SearchViewModel -> SearchScreen(s, onClose = closeSearch)
                        IssuesKey -> currentDetails?.let { d ->
                            IssuesScreen(
                                d, issues, meta,
                                onFix = { fix ->
                                    when (fix) {
                                        is dev.visualpakku.core.issues.IssueFix.Remove -> d.projectById(fix.entryId)?.let(pack::requestRemoval)
                                        is dev.visualpakku.core.issues.IssueFix.AddDependency -> pack.addDependency(fix.edge)
                                        is dev.visualpakku.core.issues.IssueFix.AddLocalFile -> actions.onAddLocalFile()
                                        is dev.visualpakku.core.issues.IssueFix.Inspect -> { issuesOpen = false; pack.select(fix.entryId) }
                                    }
                                },
                                onInspect = { id -> issuesOpen = false; pack.select(id) },
                                onClose = { issuesOpen = false },
                            )
                        }
                        UpdatesKey -> currentDetails?.let { d ->
                            UpdatesScreen(d, updates, meta, busy, onCheck = pack::checkUpdates, onApply = pack::applyUpdates,
                                onPin = pack::setPinned, onClose = { updatesOpen = false })
                        }
                        else -> PackScreen(
                            packState, updates, busy, actions, meta,
                            selection = PackSelection(deps, issues, selectedProject, pack::select, pack::addDependency),
                        )
                    }
                }
            }

            // -- overlays --
            newPack?.let { vm -> NewPackDialog(vm, window) { vm.dispose(); newPack = null } }
            when (val d = packDialog) {
                is PackDialog.ConfirmRemoval -> RemovalDialog(d.plan, onConfirm = pack::confirmRemoval, onDismiss = pack::dismissDialog)
                is PackDialog.ConfirmAddition -> AdditionDialog(d.plan, d.applying, onConfirm = pack::confirmAddition, onDismiss = pack::dismissDialog)
                null -> Unit
            }
            localFile?.let { file ->
                AddLocalFileDialog(
                    file,
                    onConfirm = { kind, side -> localFile = null; pack.addLocalFile(file, kind, side) },
                    onDismiss = { localFile = null },
                )
            }
            if (settingsOpen) {
                SettingsDialog(
                    config = config,
                    currentKey = container.settings.read().curseForgeApiKey.orEmpty(),
                    onSave = { key ->
                        settingsOpen = false
                        scope.launch {
                            container.saveCurseForgeKey(key)
                            container.events.toast(if (key.isBlank()) "CurseForge deaktiviert." else "CurseForge-Key gespeichert.")
                        }
                    },
                    onDismiss = { settingsOpen = false },
                    githubSection = {
                        var clientId by remember { mutableStateOf(account.clientIdFromSettings) }
                        GitHubSettings(
                            login = githubSession?.login,
                            clientId = clientId,
                            onClientIdChange = { clientId = it; account.saveClientId(it) },
                            configured = container.github.isConfigured || clientId.isNotBlank(),
                            onLogin = startLogin,
                            onLogout = account::logout,
                        )
                    },
                )
            }

            GitHubLoginDialog(loginState, onOpen = openBrowser, onRetry = startLogin, onCancel = account::cancelLogin)
            OperationsIndicator(running, Modifier.align(Alignment.BottomEnd).padding(20.dp))
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
      }
    }
}

/** Marker for the default pack screen in the animated screen switch. */
private object MainScreen

/** Marker for the update manager screen. */
private object UpdatesKey

/** Marker for the conflict manager screen. */
private object IssuesKey
