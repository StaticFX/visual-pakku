package dev.modmanager.desktop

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
import dev.modmanager.core.PackRepository
import dev.modmanager.core.config.AppConfig
import dev.modmanager.core.library.PackLibrary
import dev.modmanager.core.pakku.PakkuBootstrap
import dev.modmanager.core.pakku.PakkuPackRepository
import dev.modmanager.desktop.state.PackListViewModel
import dev.modmanager.desktop.state.PackViewModel
import dev.modmanager.desktop.theme.ModManagerTheme
import dev.modmanager.desktop.ui.FolderPicker
import dev.modmanager.desktop.ui.PackScreen
import dev.modmanager.desktop.ui.Sidebar

/** Wires core services. The desktop module only sees core's interfaces and models. */
class AppContainer(val config: AppConfig = AppConfig.load()) {
    init { PakkuBootstrap.configure(config) }
    val repository: PackRepository = PakkuPackRepository()
    val library = PackLibrary(config.dataDir)
}

fun main() {
    val container = AppContainer()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "ModManager",
            state = rememberWindowState(size = DpSize(1280.dp, 820.dp)),
        ) {
            App(container, window)
        }
    }
}

@Composable
fun App(container: AppContainer, window: ComposeWindow) {
    val packList = remember { PackListViewModel(container.repository, container.library) }
    val pack = remember { PackViewModel(container.repository) }
    DisposableEffect(Unit) { onDispose { packList.dispose(); pack.dispose() } }

    val listState by packList.state.collectAsState()
    val selected by packList.selected.collectAsState()
    val packState by pack.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(selected) { pack.show(selected) }
    LaunchedEffect(Unit) { packList.messages.collect { snackbar.showSnackbar(it) } }

    val openFolder: () -> Unit = {
        FolderPicker.pick("Pakku-Pack-Ordner öffnen", window)?.let(packList::openFolder)
    }

    ModManagerTheme {
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(
                    state = listState,
                    selected = selected,
                    onSelect = packList::select,
                    onRemove = packList::remove,
                    onOpenFolder = openFolder,
                )
                VerticalDivider(Modifier.width(1.dp), color = MaterialTheme.colorScheme.outline)
                PackScreen(packState, onRetry = { pack.refresh(); packList.reload() }, onOpenFolder = openFolder)
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}
