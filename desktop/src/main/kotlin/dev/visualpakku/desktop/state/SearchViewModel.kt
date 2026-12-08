package dev.visualpakku.desktop.state

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.ProjectInstaller
import dev.visualpakku.core.ProjectSearch
import dev.visualpakku.core.model.AdditionPlan
import dev.visualpakku.core.model.Category
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.SearchQuery
import dev.visualpakku.core.issues.AddConflict
import dev.visualpakku.core.issues.AddConflicts
import dev.visualpakku.core.model.DependencyGraph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SearchFilters(
    val text: String = "",
    val kind: ProjectKind = ProjectKind.MOD,
    /** Only show projects for the pack's Minecraft version and loader. */
    val matchPack: Boolean = true,
    val category: String? = null,
    /** Leave out what's already in the pack. */
    val hideInstalled: Boolean = true,
)

sealed interface SearchResults {
    data object Loading : SearchResults
    data class Ready(val hits: List<SearchHit>, val total: Int, val loadingMore: Boolean = false) : SearchResults
    data class Error(val message: String) : SearchResults
}

/** The check that runs when a result is added: still looking, or what it found. */
sealed interface ConflictCheck {
    val hit: SearchHit
    data class Checking(override val hit: SearchHit) : ConflictCheck
    data class Found(override val hit: SearchHit, val kind: ProjectKind, val conflicts: List<AddConflict>) : ConflictCheck
}

sealed interface AdditionState {
    data class Planning(val hit: SearchHit) : AdditionState
    data class Preview(val hit: SearchHit, val plan: AdditionPlan, val applying: Boolean = false) : AdditionState
}

class SearchViewModel(
    private val details: PackDetails,
    private val search: ProjectSearch,
    private val installer: ProjectInstaller,
    hasCurseForgeKey: Boolean,
    private val events: AppEvents,
    private val operations: Operations,
    private val onAdded: () -> Unit,
    /** Cart integration: stage/unstage an addition. */
    private val toggleInCart: ((SearchHit, ProjectKind) -> Unit)? = null,
    initialQuery: String = "",
    /** The pack's dependency graph as far as it's loaded, for incompatibilities. */
    val graphState: StateFlow<DependencyGraph?> = MutableStateFlow(null),
) : ViewModel() {
    val pack = details.summary
    private val target = pack.target ?: PackTarget.MODRINTH

    /** Platforms we can search for this pack. */
    val platforms: Set<Platform> = buildSet {
        if (target != PackTarget.CURSEFORGE) add(Platform.MODRINTH)
        if (target != PackTarget.MODRINTH && hasCurseForgeKey) add(Platform.CURSEFORGE)
    }
    val missingCurseForgeKey = target != PackTarget.MODRINTH && !hasCurseForgeKey

    private val _filters = MutableStateFlow(SearchFilters(text = initialQuery))
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()

    private val _results = MutableStateFlow<SearchResults>(SearchResults.Loading)
    val results: StateFlow<SearchResults> = _results.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    private val _addition = MutableStateFlow<AdditionState?>(null)
    val addition: StateFlow<AdditionState?> = _addition.asStateFlow()

    /** Slugs already in the pack, to mark hits as installed. */
    private val _installed = MutableStateFlow(installedSlugs(details))
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    private var searchJob: Job? = null
    private var warnedThisQuery = false

    init {
        runSearch(debounce = false)
        loadCategories()
    }

    fun setText(text: String) { _filters.update { it.copy(text = text) }; runSearch(debounce = true) }
    fun setKind(kind: ProjectKind) {
        _filters.update { it.copy(kind = kind, category = null) }
        loadCategories(); runSearch(debounce = false)
    }
    fun setMatchPack(on: Boolean) { _filters.update { it.copy(matchPack = on) }; runSearch(debounce = false) }
    fun setHideInstalled(on: Boolean) = _filters.update { it.copy(hideInstalled = on) }
    fun setCategory(category: String?) { _filters.update { it.copy(category = category) }; runSearch(debounce = false) }

    fun isInstalled(hit: SearchHit) = hit.slugs.values.any { it.lowercase() in _installed.value }

    /** Can this hit be added to the pack's target platform? */
    /**
     * [hit] is a mod the pack has, but not from CurseForge, and it's on CurseForge: adding it links
     * that source (so a CurseForge export can list it instead of packing its file).
     */
    fun canLinkCurseForge(hit: SearchHit): Boolean {
        val cf = hit.slugs[Platform.CURSEFORGE]?.lowercase() ?: return false
        if (cf in _installed.value) return false
        val slugs = hit.slugs.values.map { it.lowercase() }.toSet()
        return details.projects.any { p -> Platform.CURSEFORGE !in p.slugs && p.slugs.values.any { it.lowercase() in slugs } }
    }

    fun isAvailable(hit: SearchHit): Boolean = when (target) {
        PackTarget.MODRINTH -> Platform.MODRINTH in hit.slugs
        PackTarget.CURSEFORGE -> Platform.CURSEFORGE in hit.slugs
        PackTarget.MULTIPLATFORM -> hit.slugs.isNotEmpty()
    }

    private fun query(offset: Int): SearchQuery {
        val f = _filters.value
        return SearchQuery(
            text = f.text.trim(), kind = f.kind,
            mcVersion = if (f.matchPack) pack.mcVersions.firstOrNull() else null,
            loader = if (f.matchPack) pack.loaders.firstOrNull()?.name else null,
            category = f.category, offset = offset,
        )
    }

    private fun runSearch(debounce: Boolean) {
        searchJob?.cancel()
        searchJob = scope.launch {
            if (debounce) delay(350)
            _results.value = SearchResults.Loading
            warnedThisQuery = false
            _results.value = when (val r = search.search(query(0), platforms)) {
                is Outcome.Ok -> { warn(r.value.warnings); SearchResults.Ready(r.value.hits, r.value.totalHits) }
                is Outcome.Failure -> SearchResults.Error(r.error.message)
            }
        }
    }

    fun loadMore() {
        val current = _results.value as? SearchResults.Ready ?: return
        if (current.loadingMore || current.hits.size >= current.total) return
        _results.value = current.copy(loadingMore = true)
        searchJob = scope.launch {
            when (val r = search.search(query(current.hits.size), platforms)) {
                is Outcome.Ok -> {
                    val known = current.hits.map { it.key }.toSet()
                    _results.value = current.copy(hits = current.hits + r.value.hits.filter { it.key !in known }, loadingMore = false)
                }
                is Outcome.Failure -> { _results.value = current.copy(loadingMore = false); events.error(r.error.message) }
            }
        }
    }

    private fun warn(warnings: List<String>) {
        if (warnings.isNotEmpty() && !warnedThisQuery) { warnedThisQuery = true; events.toast(warnings.joinToString(" · ")) }
    }

    private fun loadCategories() {
        val kind = _filters.value.kind
        scope.launch {
            (search.categories(kind) as? Outcome.Ok)?.let { if (_filters.value.kind == kind) _categories.value = it.value }
        }
    }

    // -- ADDING --

    private val _conflicts = MutableStateFlow<ConflictCheck?>(null)
    val conflicts: StateFlow<ConflictCheck?> = _conflicts.asStateFlow()
    private val quickCache = HashMap<String, List<AddConflict>>()
    private fun graph() = graphState.value

    /** What's known against [hit] without asking the network (shown on its card). */
    fun quickConflicts(hit: SearchHit): List<AddConflict> {
        quickCache[hit.key]?.let { return it }
        val g = graph()
        // only kept once the pack's graph is loaded, so its incompatibilities count
        return AddConflicts.quick(hit, details, g).also { if (g != null) quickCache[hit.key] = it }
    }

    /**
     * Add (or, when [planned], take back) a result. Before it's added it's checked against the pack;
     * conflicts are shown first and the user decides.
     */
    fun requestAdd(hit: SearchHit, planned: Boolean = false) {
        toggleInCart?.let { toggle ->
            val kind = _filters.value.kind
            if (planned) { toggle(hit, kind); return }
            if (_conflicts.value is ConflictCheck.Checking) return
            _conflicts.value = ConflictCheck.Checking(hit)
            scope.launch {
                val found = withContext(Dispatchers.IO) { AddConflicts.full(hit, kind, details, graph()) }
                if (found.isEmpty()) { _conflicts.value = null; toggle(hit, kind) }
                else _conflicts.value = ConflictCheck.Found(hit, kind, found)
            }
            return
        }
        if (_addition.value != null) return
        _addition.value = AdditionState.Planning(hit)
        scope.launch {
            val r = operations.track(S.checkingHitName(hit.name)) {
                installer.planAddition(pack.id, hit, _filters.value.kind)
            }
            when (r) {
                is Outcome.Ok -> _addition.value = AdditionState.Preview(hit, r.value)
                is Outcome.Failure -> { _addition.value = null; events.error(r.error.message) }
            }
        }
    }

    /** Add despite the conflicts shown. */
    fun addAnyway() {
        val f = _conflicts.value as? ConflictCheck.Found ?: return
        _conflicts.value = null
        toggleInCart?.invoke(f.hit, f.kind)
    }

    fun dismissConflicts() { _conflicts.value = null }

    fun cancelAdd() {
        (_addition.value as? AdditionState.Preview)?.let { installer.discard(it.plan.token) }
        _addition.value = null
    }

    fun confirmAdd() {
        val preview = _addition.value as? AdditionState.Preview ?: return
        _addition.value = preview.copy(applying = true)
        scope.launch {
            val r = operations.track(S.adding(preview.hit.name)) { installer.applyAddition(pack.id, preview.plan.token) }
            _addition.value = null
            when (r) {
                is Outcome.Ok -> {
                    val deps = preview.plan.dependencies.size
                    val linksTo = preview.plan.linksTo
                    events.toast(if (linksTo != null) S.nowLinkedTo(preview.plan.root.name, linksTo.displayName)
                        else S.valueAdded(preview.hit.name) + if (deps > 0) S.deps(deps) else ".")
                    _installed.update { it + preview.hit.slugs.values.map(String::lowercase) }
                    onAdded()
                }
                is Outcome.Failure -> events.error(r.error.message)
            }
        }
    }

    companion object {
        fun installedSlugs(details: PackDetails): Set<String> =
            details.projects.flatMap { it.slugs.values }.map { it.lowercase() }.toSet()
    }
}
