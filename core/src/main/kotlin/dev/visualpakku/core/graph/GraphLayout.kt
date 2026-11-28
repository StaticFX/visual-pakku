package dev.visualpakku.core.graph

/**
 * Layered ("Sugiyama-lite") layout for dependency graphs. Edges point from a project to its
 * dependency; projects nothing depends on are at the top, libraries further down.
 *
 * Result positions are abstract: [Placement.column] within its row, [Placement.row] from the top.
 * Wide layers wrap into several rows of at most [maxPerRow]. Nodes without any edge are placed
 * in a grid below the graph so they don't stretch the first layer.
 */
object GraphLayout {
    data class Placement(val column: Int, val row: Int)

    data class Result(val placements: Map<String, Placement>, val rows: Int, val maxColumns: Int, val isolatedFromRow: Int?)

    fun layout(nodes: List<String>, edges: List<Pair<String, String>>, maxPerRow: Int = 8): Result {
        val nodeSet = nodes.toSet()
        val valid = edges.filter { (a, b) -> a in nodeSet && b in nodeSet && a != b }.distinct()
        val connected = valid.flatMap { listOf(it.first, it.second) }.toSet()
        val isolated = nodes.filter { it !in connected }

        val children = valid.groupBy({ it.first }, { it.second })
        val parents = valid.groupBy({ it.second }, { it.first })

        // Longest-path layering from the roots; edges that close a cycle are ignored.
        val layer = HashMap<String, Int>()
        val onStack = HashSet<String>()
        fun depth(n: String): Int {
            layer[n]?.let { return it }
            if (!onStack.add(n)) return 0
            val d = parents[n].orEmpty().filter { it !in onStack }.maxOfOrNull { depth(it) + 1 } ?: 0
            onStack.remove(n)
            layer[n] = d
            return d
        }
        val graphNodes = nodes.filter { it in connected }
        graphNodes.forEach(::depth)

        val layers = graphNodes.groupBy { layer.getValue(it) }.toSortedMap().values.map { it.sorted().toMutableList() }

        // Barycenter ordering: a few sweeps down and up to reduce edge crossings.
        fun position(n: String, of: List<MutableList<String>>) = of.first { n in it }.indexOf(n).toDouble()
        repeat(4) { sweep ->
            val indices = if (sweep % 2 == 0) layers.indices.drop(1) else layers.indices.reversed().drop(1)
            for (i in indices) {
                val neighbourLayer = if (sweep % 2 == 0) layers[i - 1] else layers[i + 1]
                val neighbours = if (sweep % 2 == 0) parents else children
                val bary = layers[i].associateWith { n ->
                    val ps = neighbours[n].orEmpty().filter { it in neighbourLayer }
                    if (ps.isEmpty()) position(n, layers) else ps.map { neighbourLayer.indexOf(it).toDouble() }.average()
                }
                layers[i].sortBy { bary.getValue(it) }
            }
        }

        val placements = HashMap<String, Placement>()
        var row = 0
        var maxColumns = 0
        for (l in layers) {
            for (chunk in l.chunked(maxPerRow)) {
                chunk.forEachIndexed { col, n -> placements[n] = Placement(col, row) }
                maxColumns = maxOf(maxColumns, chunk.size)
                row++
            }
        }
        val isolatedFrom = if (isolated.isEmpty()) null else row
        for (chunk in isolated.sorted().chunked(maxPerRow)) {
            chunk.forEachIndexed { col, n -> placements[n] = Placement(col, row) }
            maxColumns = maxOf(maxColumns, chunk.size)
            row++
        }
        return Result(placements, row, maxColumns, isolatedFrom)
    }
}
