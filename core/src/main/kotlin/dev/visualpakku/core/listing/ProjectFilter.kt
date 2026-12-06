package dev.visualpakku.core.listing

import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.Side

/** States a project can be filtered by. */
enum class ProjectState { UPDATE_AVAILABLE, PENDING_CHANGE, PROBLEM, PINNED, CLIENT_ONLY, SERVER_ONLY, BOTH_SIDES, DEPENDENCY, SWITCHED_OFF }

enum class ProjectSort { NAME, ADDED_NEWEST, ADDED_OLDEST }

/** The quick segmented filter above the list (one at a time). */
enum class ProjectFacet { ALL, CLIENT, SERVER, NO_SIDE, LOCAL;
    fun matches(p: ProjectEntry): Boolean = when (this) {
        ALL -> true
        CLIENT -> p.side == Side.CLIENT
        SERVER -> p.side == Side.SERVER
        NO_SIDE -> p.side == null && !p.isLocal
        LOCAL -> p.isLocal
    }
}

/**
 * What the pack view shows. Within a group (sources, states) any match counts; groups combine with AND.
 * The `not…` sets are the inverted filters: nothing that matches one of them is shown.
 */
data class ProjectFilter(
    val text: String = "",
    val origins: Set<Origin> = emptySet(),
    val states: Set<ProjectState> = emptySet(),
    val sort: ProjectSort = ProjectSort.NAME,
    val facet: ProjectFacet = ProjectFacet.ALL,
    val notOrigins: Set<Origin> = emptySet(),
    val notStates: Set<ProjectState> = emptySet(),
) {
    val activeCount: Int get() = origins.size + states.size + notOrigins.size + notStates.size

    /** One click on a filter: off -> only these -> all but these -> off. */
    fun cycle(o: Origin): ProjectFilter = when (o) {
        in origins -> copy(origins = origins - o, notOrigins = notOrigins + o)
        in notOrigins -> copy(notOrigins = notOrigins - o)
        else -> copy(origins = origins + o)
    }

    fun cycle(s: ProjectState): ProjectFilter = when (s) {
        in states -> copy(states = states - s, notStates = notStates + s)
        in notStates -> copy(notStates = notStates - s)
        else -> copy(states = states + s)
    }

    fun cleared(): ProjectFilter = copy(origins = emptySet(), states = emptySet(), notOrigins = emptySet(), notStates = emptySet())

    /** Facts about the pack the filter needs beyond the entries themselves. */
    data class Context(
        val updates: Set<String> = emptySet(),
        val pending: Set<String> = emptySet(),
        val problems: Set<String> = emptySet(),
        /** Pakku id -> epoch seconds the project was added (from git history). */
        val added: Map<String, Long> = emptyMap(),
        /** Switched off in the linked instance (`.jar.disabled`). */
        val switchedOff: Set<String> = emptySet(),
    )

    fun apply(projects: List<ProjectEntry>, ctx: Context): List<ProjectEntry> {
        val matching = projects.filter { p ->
            facet.matches(p) && (text.isBlank() || p.name.contains(text, ignoreCase = true) || p.slugs.values.any { it.contains(text, ignoreCase = true) }) &&
                (origins.isEmpty() || Origin.of(p).any { it in origins }) &&
                (states.isEmpty() || states.any { has(p, it, ctx) }) &&
                notOrigins.none { it in Origin.of(p) } && notStates.none { has(p, it, ctx) }
        }
        return when (sort) {
            ProjectSort.NAME -> matching.sortedBy { it.name.lowercase() }
            // Unknown dates (e.g. not committed yet) count as newest.
            ProjectSort.ADDED_NEWEST -> matching.sortedWith(compareByDescending<ProjectEntry> { ctx.added[it.id] ?: Long.MAX_VALUE }.thenBy { it.name.lowercase() })
            ProjectSort.ADDED_OLDEST -> matching.sortedWith(compareBy<ProjectEntry> { ctx.added[it.id] ?: Long.MAX_VALUE }.thenBy { it.name.lowercase() })
        }
    }

    private fun has(p: ProjectEntry, s: ProjectState, ctx: Context) = when (s) {
        ProjectState.UPDATE_AVAILABLE -> p.id in ctx.updates
        ProjectState.PENDING_CHANGE -> p.id in ctx.pending
        ProjectState.PROBLEM -> p.id in ctx.problems
        ProjectState.PINNED -> p.pinned
        ProjectState.CLIENT_ONLY -> p.side == Side.CLIENT
        ProjectState.SERVER_ONLY -> p.side == Side.SERVER
        ProjectState.BOTH_SIDES -> p.side == Side.BOTH || p.side == null
        ProjectState.DEPENDENCY -> p.dependentIds.isNotEmpty()
        ProjectState.SWITCHED_OFF -> p.id in ctx.switchedOff
    }
}
