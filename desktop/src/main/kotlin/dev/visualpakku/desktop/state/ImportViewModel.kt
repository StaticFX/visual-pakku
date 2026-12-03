package dev.visualpakku.desktop.state

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.importing.ImportPreview
import dev.visualpakku.core.importing.ImportRequest
import dev.visualpakku.core.importing.PakkuImporter
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import dev.visualpakku.core.ProjectSearch
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.git.GitCli
import dev.visualpakku.core.git.GitHubClient
import dev.visualpakku.core.git.GitHubRepo
import dev.visualpakku.core.git.PackGit
import dev.visualpakku.core.importing.ModpackBrowser
import dev.visualpakku.core.importing.ModpackVersion
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.SearchQuery
import java.nio.file.Files
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

sealed interface ImportStep {
    data object ChooseSource : ImportStep
    data class ChooseInstance(val instances: List<GameInstance>?) : ImportStep
    data class ChooseRepo(val repos: List<GitHubRepo>?) : ImportStep
    data class SearchModpacks(val query: String, val hits: List<SearchHit>?, val error: String? = null) : ImportStep
    data class ChooseModpackVersion(val pack: SearchHit, val versions: List<ModpackVersion>?, val error: String? = null) : ImportStep
    data class Analyzing(val label: String) : ImportStep
    data class Preview(
        val preview: ImportPreview,
        val name: String,
        val folderName: String,
        val parentDir: Path,
        val folders: Set<String>,
        val importing: Boolean = false,
        val error: String? = null,
        /** Files only on CurseForge: use the automatic download instead of the browser. */
        val curseForgeAutomatic: Boolean = false,
        /** File names of CurseForge-only files the user already downloaded in the browser. */
        val collected: Set<String> = emptySet(),
    ) : ImportStep
    data class Failed(val message: String) : ImportStep
}

class ImportViewModel(
    private val importer: PakkuImporter,
    private val git: PackGit? = null,
    private val github: GitHubAccount? = null,
    private val discovery: InstanceDiscovery,
    private val defaultParentDir: Path,
    val hasCurseForgeKey: Boolean,
    private val operations: Operations,
    /** Shared platform search (the same one the mod search uses). */
    private val search: ProjectSearch? = null,
    private val browser: ModpackBrowser = ModpackBrowser(),
    private val manual: ManualDownloads? = null,
    private val onImported: (PackId) -> Unit,
) : ViewModel() {
    private val _step = MutableStateFlow<ImportStep>(ImportStep.ChooseSource)
    val step: StateFlow<ImportStep> = _step.asStateFlow()

    /** Platform for instance imports; files bring their own. */
    private val _target = MutableStateFlow(PackTarget.MODRINTH)
    val target: StateFlow<PackTarget> = _target.asStateFlow()
    fun setTarget(t: PackTarget) { _target.value = t }

    // -- navigation: every real step is remembered, so "Back" returns to where you came from --

    private val history = ArrayDeque<ImportStep>()

    private fun isTransient(s: ImportStep) = s is ImportStep.Analyzing || s is ImportStep.Failed

    /** Moves to [next], remembering the current step for [back]. */
    private fun go(next: ImportStep) {
        val current = _step.value
        if (!isTransient(current) && current != next) history.addLast(current)
        _step.value = next
    }

    val canGoBack: Boolean get() = _step.value != ImportStep.ChooseSource

    fun back() {
        discardPreview()
        _step.value = history.removeLastOrNull() ?: ImportStep.ChooseSource
    }

    /** Jump back to the first step (step indicator). */
    fun toSource() {
        discardPreview()
        history.clear()
        _step.value = ImportStep.ChooseSource
    }

    fun chooseInstanceSource() {
        go(ImportStep.ChooseInstance(null))
        scope.launch {
            val found = withContext(Dispatchers.IO) { discovery.discover() }
            if (_step.value is ImportStep.ChooseInstance) _step.value = ImportStep.ChooseInstance(found)
        }
    }

    /** Cloning works for everyone (public repos via link); the repo list needs a GitHub login. */
    val canClone: Boolean get() = git != null
    val signedIn: Boolean get() = github?.session?.value != null

    fun chooseGitHubSource() {
        go(ImportStep.ChooseRepo(null))
        val s = github?.session?.value
        if (s == null) { _step.value = ImportStep.ChooseRepo(emptyList()); return }
        scope.launch {
            when (val r = github.client.repos(s.token)) {
                is Outcome.Ok -> if (_step.value is ImportStep.ChooseRepo) _step.value = ImportStep.ChooseRepo(r.value)
                is Outcome.Failure -> _step.value = ImportStep.Failed(r.error.message)
            }
        }
    }

    /** Clone a pasted link ("https://github.com/owner/pack", "owner/pack", …), e.g. one a friend shared. */
    fun cloneLink(input: String): String? {
        // GitHub links and "owner/name"; any other server by its full https or SSH address
        val t = input.trim()
        val other = t.takeIf { (it.startsWith("https://") || it.startsWith("http://") || GitCli.isSsh(it)) && GitHubClient.fullNameOf(it) == null }
        val url = other ?: GitHubClient.cloneUrlOf(t)
            ?: return tr("That doesn't look like a repository link.", "Das sieht nicht nach einem Repository-Link aus.")
        val full = GitHubClient.fullNameOf(url) ?: url.removeSuffix("/").removeSuffix(".git").substringAfterLast(':').let { p ->
            p.split('/').takeLast(2).joinToString("/") }
        cloneRepo(GitHubRepo(full, url, url.removeSuffix(".git"), false, null))
        return null
    }

    fun cloneRepo(repo: GitHubRepo) {
        val s = github?.sessionFor(repo.cloneUrl) // null: public repo, SSH, or no token for that server
        val g = git ?: return
        // a plain folder name: no extension that makes the folder a bundle (".app") or a shell object
        val folder = repo.fullName.substringAfterLast('/').removeSuffix(".git")
            .replace(Regex("[^A-Za-z0-9 _-]+"), "-").trim('-', ' ').ifEmpty { "pack" }
        val target = defaultParentDir.resolve(folder)
        go(ImportStep.Analyzing(tr("Downloading ${repo.fullName} …", "Lade ${repo.fullName} herunter …")))
        scope.launch {
            if (Files.exists(target)) {
                _step.value = ImportStep.Failed(tr("\"$target\" already exists.", "\"$target\" existiert bereits.")); return@launch
            }
            when (val r = operations.track(tr("Downloading ${repo.fullName}", "Lade ${repo.fullName} herunter")) { g.clone(repo.cloneUrl, target, s?.token) }) {
                is Outcome.Failure -> _step.value = ImportStep.Failed(r.error.message)
                is Outcome.Ok -> if (Files.exists(target.resolve("pakku-lock.json"))) onImported(PackId.of(target))
                else _step.value = ImportStep.Failed(tr("${repo.fullName} was downloaded to $target, but it isn't a Pakku pack (no pakku-lock.json).", "${repo.fullName} wurde nach $target heruntergeladen, ist aber kein Pakku-Pack (keine pakku-lock.json)."))
            }
        }
    }

    // -- modpacks (Modrinth, and CurseForge with an API key) --

    private var searchJob: Job? = null

    /** Platforms modpacks are searched on. CurseForge only works with an API key. */
    val modpackPlatforms: Set<Platform> get() = buildSet {
        add(Platform.MODRINTH)
        if (hasCurseForgeKey) add(Platform.CURSEFORGE)
    }

    fun chooseModpackSearch() {
        go(ImportStep.SearchModpacks("", null))
        runModpackSearch("", debounce = false)
    }

    fun searchModpacks(query: String) {
        val current = _step.value as? ImportStep.SearchModpacks ?: return
        _step.value = current.copy(query = query)
        runModpackSearch(query, debounce = true)
    }

    private fun runModpackSearch(query: String, debounce: Boolean) {
        val s = search ?: return
        searchJob?.cancel()
        searchJob = scope.launch {
            if (debounce) delay(350)
            val r = s.search(SearchQuery(query, ProjectKind.MODPACK, null, null), modpackPlatforms)
            val current = _step.value as? ImportStep.SearchModpacks ?: return@launch
            if (current.query != query) return@launch
            _step.value = when (r) {
                is Outcome.Ok -> current.copy(hits = r.value.hits, error = r.value.warnings.firstOrNull())
                is Outcome.Failure -> current.copy(hits = emptyList(), error = r.error.message)
            }
        }
    }

    fun pickModpack(hit: SearchHit) {
        go(ImportStep.ChooseModpackVersion(hit, null))
        scope.launch {
            val r = browser.versions(hit)
            val current = _step.value as? ImportStep.ChooseModpackVersion ?: return@launch
            if (current.pack != hit) return@launch
            _step.value = when (r) {
                is Outcome.Ok -> current.copy(versions = r.value)
                is Outcome.Failure -> current.copy(versions = emptyList(), error = r.error.message)
            }
        }
    }

    /** The public modpack being imported: the new pack is based on it (and can take its updates). */
    private var modpackSource: dev.visualpakku.core.importing.BaseSource? = null

    fun pickModpackVersion(hit: SearchHit, version: ModpackVersion) {
        modpackSource = dev.visualpakku.core.importing.BaseSource(
            platform = version.platform, projectId = hit.key.removePrefix("cf:"),
            slug = hit.slugs[version.platform], name = hit.name, iconUrl = hit.iconUrl,
            versionId = version.id, versionNumber = version.versionNumber,
        )
        val label = tr("Downloading ${hit.name} ${version.versionNumber} …", "Lade ${hit.name} ${version.versionNumber} …")
        go(ImportStep.Analyzing(label))
        scope.launch {
            when (val d = operations.track(label.removeSuffix(" …")) { browser.download(version) }) {
                is Outcome.Failure -> _step.value = ImportStep.Failed(d.error.message)
                is Outcome.Ok -> analyze(tr("Reading ${version.fileName} …", "Lese ${version.fileName} …")) { importer.analyzeFile(d.value) }
            }
        }
    }

    fun pickInstanceFolder(dir: Path) {
        scope.launch {
            withContext(Dispatchers.IO) { discovery.inspect(dir) }?.let(::analyzeInstance)
                ?: run { _step.value = ImportStep.Failed(tr("\"$dir\" is not a folder.", "\"$dir\" ist kein Ordner.")) }
        }
    }

    fun analyzeInstance(instance: GameInstance) {
        modpackSource = null
        analyze(tr("Detecting mods in ${instance.name} …", "Erkenne Mods in ${instance.name} …")) { importer.analyzeInstance(instance, _target.value) }
    }

    fun analyzeFile(file: Path) { modpackSource = null; analyze(tr("Reading ${file.fileName} …", "Lese ${file.fileName} …")) { importer.analyzeFile(file) } }

    private fun analyze(label: String, block: suspend () -> Outcome<ImportPreview>) {
        go(ImportStep.Analyzing(label))
        scope.launch {
            _step.value = when (val r = operations.track(label.removeSuffix(" …")) { block() }) {
                is Outcome.Ok -> ImportStep.Preview(
                    preview = r.value,
                    name = r.value.suggestedName,
                    folderName = NewPackViewModel.folderNameFor(r.value.suggestedName),
                    parentDir = defaultParentDir,
                    folders = r.value.folders.filter { it.selectedByDefault }.map { it.name }.toSet(),
                ).also { watchDownloads(it.preview.token) }
                is Outcome.Failure -> ImportStep.Failed(r.error.message)
            }
        }
    }

    private fun updatePreview(f: (ImportStep.Preview) -> ImportStep.Preview) =
        _step.update { if (it is ImportStep.Preview) f(it) else it }

    fun setName(name: String) = updatePreview {
        val autoFolder = it.folderName == NewPackViewModel.folderNameFor(it.name)
        it.copy(name = name, folderName = if (autoFolder) NewPackViewModel.folderNameFor(name) else it.folderName)
    }
    fun setFolderName(f: String) = updatePreview { it.copy(folderName = f) }
    fun setParentDir(d: Path) = updatePreview { it.copy(parentDir = d) }
    fun setCurseForgeAutomatic(on: Boolean) = updatePreview { it.copy(curseForgeAutomatic = on) }

    private var watchJob: Job? = null

    /** Prism-style: picks CurseForge-only files up from the Downloads folder while the preview is open. */
    private fun watchDownloads(token: String) {
        watchJob?.cancel()
        val m = manual ?: return
        watchJob = scope.launch {
            while (true) {
                val p = _step.value as? ImportStep.Preview ?: return@launch
                if (p.preview.token != token) return@launch
                val wanted = p.preview.curseForgeOnly
                if (wanted.isEmpty()) return@launch
                if (!p.curseForgeAutomatic) {
                    val found = withContext(Dispatchers.IO) { m.collect(wanted) }.map { it.fileName }.toSet()
                    if (found != p.collected) updatePreview { if (it.preview.token == token) it.copy(collected = found) else it }
                }
                delay(2000)
            }
        }
    }

    fun toggleFolder(name: String) = updatePreview { it.copy(folders = if (name in it.folders) it.folders - name else it.folders + name) }

    fun import() {
        val p = _step.value as? ImportStep.Preview ?: return
        if (p.importing || p.name.isBlank() || p.folderName.isBlank()) return
        _step.value = p.copy(importing = true, error = null)
        scope.launch {
            val r = operations.track(tr("Importing ${p.name}", "Importiere ${p.name}")) {
                importer.import(ImportRequest(p.preview.token, p.parentDir, p.folderName.trim(), p.name.trim(), p.folders, p.curseForgeAutomatic, base = modpackSource))
            }
            when (r) {
                is Outcome.Ok -> onImported(r.value)
                is Outcome.Failure -> updatePreview { it.copy(importing = false, error = r.error.message) }
            }
        }
    }

    private fun discardPreview() {
        (_step.value as? ImportStep.Preview)?.let { importer.discard(it.preview.token) }
    }

    override fun dispose() {
        discardPreview()
        super.dispose()
    }
}
