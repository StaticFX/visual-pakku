package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackEditor
import dev.visualpakku.core.catalog.LoaderKind
import dev.visualpakku.core.catalog.McVersion
import dev.visualpakku.core.catalog.VersionCatalog
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.NewPackRequest
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.file.Path

sealed interface Remote<out T> {
    data object Loading : Remote<Nothing>
    data class Ready<T>(val value: T) : Remote<T>
    data class Failed(val message: String) : Remote<Nothing>
}

data class NewPackForm(
    val name: String = "",
    val folderName: String = "",
    val folderEdited: Boolean = false,
    val parentDir: Path,
    val mcVersions: Remote<List<McVersion>> = Remote.Loading,
    val showSnapshots: Boolean = false,
    val mcVersion: String? = null,
    val loader: LoaderKind = LoaderKind.FABRIC,
    val loaderVersions: Remote<List<String>> = Remote.Loading,
    val loaderVersion: String? = null,
    val target: PackTarget = PackTarget.MODRINTH,
    val hasCurseForgeKey: Boolean,
    val submitting: Boolean = false,
    val error: String? = null,
) {
    val visibleMcVersions: List<McVersion>
        get() = (mcVersions as? Remote.Ready)?.value?.filter { showSnapshots || it.isRelease }.orEmpty()

    val canSubmit: Boolean
        get() = !submitting && name.isNotBlank() && folderName.isNotBlank() && mcVersion != null &&
            loaderVersion != null && (!target.needsCurseForgeKey || hasCurseForgeKey)
}

class NewPackViewModel(
    private val catalog: VersionCatalog,
    private val editor: PackEditor,
    defaultParentDir: Path,
    hasCurseForgeKey: Boolean,
    private val onCreated: (PackId) -> Unit,
) : ViewModel() {
    private val _form = MutableStateFlow(NewPackForm(parentDir = defaultParentDir, hasCurseForgeKey = hasCurseForgeKey))
    val form: StateFlow<NewPackForm> = _form.asStateFlow()
    private var loaderJob: Job? = null

    init {
        scope.launch {
            when (val r = catalog.minecraftVersions()) {
                is Outcome.Ok -> {
                    _form.update { it.copy(mcVersions = Remote.Ready(r.value), mcVersion = r.value.firstOrNull { v -> v.isRelease }?.id) }
                    loadLoaderVersions()
                }
                is Outcome.Failure -> _form.update { it.copy(mcVersions = Remote.Failed(r.error.message)) }
            }
        }
    }

    fun setName(name: String) = _form.update {
        it.copy(name = name, folderName = if (it.folderEdited) it.folderName else folderNameFor(name))
    }

    fun setFolderName(folder: String) = _form.update { it.copy(folderName = folder, folderEdited = true) }
    fun setParentDir(dir: Path) = _form.update { it.copy(parentDir = dir) }
    fun setShowSnapshots(show: Boolean) = _form.update { it.copy(showSnapshots = show) }
    fun setTarget(target: PackTarget) = _form.update { it.copy(target = target) }

    fun setMcVersion(version: String) {
        _form.update { it.copy(mcVersion = version) }
        loadLoaderVersions()
    }

    fun setLoader(loader: LoaderKind) {
        _form.update { it.copy(loader = loader) }
        loadLoaderVersions()
    }

    fun setLoaderVersion(version: String) = _form.update { it.copy(loaderVersion = version) }

    private fun loadLoaderVersions() {
        val mc = _form.value.mcVersion ?: return
        val loader = _form.value.loader
        loaderJob?.cancel()
        _form.update { it.copy(loaderVersions = Remote.Loading, loaderVersion = null) }
        loaderJob = scope.launch {
            when (val r = catalog.loaderVersions(loader, mc)) {
                is Outcome.Ok -> _form.update {
                    it.copy(loaderVersions = Remote.Ready(r.value), loaderVersion = r.value.firstOrNull())
                }
                is Outcome.Failure -> _form.update { it.copy(loaderVersions = Remote.Failed(r.error.message)) }
            }
        }
    }

    fun submit() {
        val f = _form.value
        if (!f.canSubmit) return
        _form.update { it.copy(submitting = true, error = null) }
        scope.launch {
            val request = NewPackRequest(
                parentDir = f.parentDir, folderName = f.folderName.trim(), name = f.name.trim(), version = "0.1.0",
                author = "", mcVersion = f.mcVersion!!, loader = Loader(f.loader.id, f.loaderVersion!!), target = f.target,
            )
            when (val r = editor.createPack(request)) {
                is Outcome.Ok -> onCreated(r.value)
                is Outcome.Failure -> _form.update { it.copy(submitting = false, error = r.error.message) }
            }
        }
    }

    companion object {
        fun folderNameFor(name: String): String =
            name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
    }
}
