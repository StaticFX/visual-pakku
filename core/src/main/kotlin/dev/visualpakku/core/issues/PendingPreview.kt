package dev.visualpakku.core.issues

import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.Side

/**
 * The pack as it would look with staged side changes and removals applied, computed locally
 * (no network). Used to warn about problems right when a change is staged; additions and
 * updates are only known after the dry run in review.
 */
object PendingPreview {
    fun apply(details: PackDetails, graph: DependencyGraph, sides: Map<String, Side>, removed: Set<String>): Pair<PackDetails, DependencyGraph> {
        val projects = details.projects
            .filter { it.id !in removed }
            .map { p -> sides[p.id]?.let { p.copy(side = it) } ?: p }
            .map { p -> p.copy(dependentIds = p.dependentIds - removed, dependencyIds = p.dependencyIds - removed) }
        val edges = graph.edges
            .filterKeys { it !in removed }
            .mapValues { (_, list) -> list.map { e -> if (e.installedEntryId in removed) e.copy(installedEntryId = null) else e } }
        return details.copy(projects = projects) to DependencyGraph(edges)
    }

    /** Problems the staged sides/removals would introduce (and fix) compared to the pack now. */
    fun delta(details: PackDetails, graph: DependencyGraph, sides: Map<String, Side>, removed: Set<String>): IssueDelta {
        if (sides.isEmpty() && removed.isEmpty()) return IssueDelta(emptyList(), emptyList())
        val (d, g) = apply(details, graph, sides, removed)
        return IssueDelta.between(PackIssues.analyze(details, graph), PackIssues.analyze(d, g))
    }
}
