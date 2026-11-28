package dev.visualpakku.core.plan

import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.RemovalPlan

/** Pure domain logic, mirrors Pakku's removal semantics without touching files. */
object RemovalPlanner {
    fun plan(details: PackDetails, projectId: String): RemovalPlan? {
        val target = details.projectById(projectId) ?: return null
        val requiredBy = target.dependentIds.mapNotNull(details::projectById)

        // A dependency becomes orphaned if, after removing the target, nothing else links to it.
        val orphaned = target.dependencyIds.mapNotNull(details::projectById).filter { dep ->
            (dep.dependentIds - target.id).isEmpty()
        }
        return RemovalPlan(target, requiredBy.sortedBy { it.name }, orphaned.sortedBy { it.name })
    }
}
