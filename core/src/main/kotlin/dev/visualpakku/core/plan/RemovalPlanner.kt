package dev.visualpakku.core.plan

import dev.visualpakku.core.compat.ModMetadata
import dev.visualpakku.core.compat.PackMod
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.RemovalPlan

/** Pure domain logic, mirrors Pakku's removal semantics without touching files. */
object RemovalPlanner {
    /**
     * What removing [projectId] means: who still needs it, and which of its dependencies nothing else
     * needs afterwards (following the chain: a library only that library needed goes too). [links] adds
     * dependencies Pakku didn't record (entry id to the entry ids it needs), e.g. from the platforms or the jars.
     */
    fun plan(details: PackDetails, projectId: String, links: Map<String, Set<String>> = emptyMap()): RemovalPlan? {
        val target = details.projectById(projectId) ?: return null
        val ids = details.projects.map { it.id }.toSet()
        val needs: Map<String, Set<String>> = details.projects.associate { p ->
            p.id to ((p.dependencyIds + links[p.id].orEmpty()).filter { it in ids && it != p.id }.toSet())
        }
        fun neededBy(id: String) = needs.filterValues { id in it }.keys
        val requiredBy = (neededBy(target.id) + target.dependentIds).filter { it in ids && it != target.id }.distinct().mapNotNull(details::projectById)

        // a dependency goes when everything that needs it goes too; repeat down the chain
        val removed = linkedSetOf(target.id)
        var changed = true
        while (changed) {
            changed = false
            val candidates = removed.flatMap { needs[it].orEmpty() }.filter { it !in removed }.distinct()
            for (c in candidates) if (neededBy(c).all { it in removed }) { removed += c; changed = true }
        }
        val orphaned = (removed - target.id).mapNotNull(details::projectById)
        val neededFor = orphaned.associate { o -> o.id to neededBy(o.id).filter { it in removed }.mapNotNull { details.projectById(it)?.name }.sorted() }
        val kept = removed.flatMap { needs[it].orEmpty() }.filter { it !in removed }.distinct().mapNotNull { k ->
            details.projectById(k)?.let { it to neededBy(k).filter { n -> n !in removed }.mapNotNull(details::projectById).sortedBy { e -> e.name } }
        }
        return RemovalPlan(target, requiredBy.sortedBy { it.name }, orphaned.sortedBy { it.name }, neededFor, kept.sortedBy { it.first.name })
    }

    /** Required dependencies the platforms list, between projects that are both in the pack. */
    fun graphLinks(graph: DependencyGraph): Map<String, Set<String>> = graph.edges.mapValues { (_, es) ->
        es.filter { it.type == DependencyType.REQUIRED }.mapNotNull { it.installedEntryId }.toSet()
    }.filterValues { it.isNotEmpty() }

    /** Required dependencies the jars declare: project to the projects providing the mod ids it needs. */
    fun jarLinks(mods: List<PackMod>): Map<String, Set<String>> {
        val provider = buildMap {
            for (m in mods) for (id in m.provided.keys) putIfAbsent(id, m.projectId)
            for (m in mods) for (info in m.mods) put(info.id, m.projectId)
        }
        return mods.associate { m ->
            m.projectId to m.mods.flatMap { it.dependencies }.filter { it.mandatory && !it.incompatible && it.modId !in ModMetadata.PLATFORM_IDS && it.modId !in m.provided }
                .mapNotNull { provider[it.modId] }.filter { it != m.projectId }.toSet()
        }.filterValues { it.isNotEmpty() }
    }
}
