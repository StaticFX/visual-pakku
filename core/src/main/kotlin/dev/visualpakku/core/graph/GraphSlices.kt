package dev.visualpakku.core.graph

/** Helpers to cut large dependency graphs down to something readable. Edges point dependent -> dependency. */
object GraphSlices {
    /**
     * The neighbourhood of [center]: its dependencies down to [depthDown] levels and the projects
     * that depend on it up to [depthUp] levels.
     */
    fun focus(edges: List<Pair<String, String>>, center: String, depthDown: Int = 3, depthUp: Int = 1): Set<String> {
        val down = edges.groupBy({ it.first }, { it.second })
        val up = edges.groupBy({ it.second }, { it.first })
        fun walk(start: String, next: Map<String, List<String>>, depth: Int): Set<String> {
            val seen = linkedSetOf(start)
            var frontier = setOf(start)
            repeat(depth) {
                frontier = frontier.flatMap { next[it].orEmpty() }.filter { seen.add(it) }.toSet()
            }
            return seen
        }
        return walk(center, down, depthDown) + walk(center, up, depthUp)
    }

    /** Libraries so many projects depend on that drawing every edge only produces noise. */
    fun hubs(edges: List<Pair<String, String>>, minDependents: Int = 5): Map<String, Int> =
        edges.groupingBy { it.second }.eachCount().filterValues { it >= minDependents }
}
