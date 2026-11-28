package dev.visualpakku.core.graph

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GraphLayoutTest {
    @Test
    fun `dependencies sit below their dependents`() {
        val r = GraphLayout.layout(
            listOf("modmenu", "ledger", "fabric-api", "kotlin", "placeholder", "sodium"),
            listOf("modmenu" to "fabric-api", "modmenu" to "placeholder", "ledger" to "fabric-api", "ledger" to "kotlin"),
        )
        val p = r.placements
        assertTrue(p.getValue("fabric-api").row > p.getValue("modmenu").row)
        assertTrue(p.getValue("kotlin").row > p.getValue("ledger").row)
        assertEquals(r.isolatedFromRow, p.getValue("sodium").row, "unconnected mods go to the grid below")
    }

    @Test
    fun `chains get one row per level and cycles do not hang`() {
        val r = GraphLayout.layout(listOf("a", "b", "c"), listOf("a" to "b", "b" to "c", "c" to "a"))
        assertEquals(3, r.placements.size)
        val chain = GraphLayout.layout(listOf("a", "b", "c"), listOf("a" to "b", "b" to "c"))
        assertEquals(listOf(0, 1, 2), listOf("a", "b", "c").map { chain.placements.getValue(it).row })
    }

    @Test
    fun `wide layers wrap`() {
        val nodes = (1..20).map { "m$it" } + "lib"
        val r = GraphLayout.layout(nodes, (1..20).map { "m$it" to "lib" }, maxPerRow = 8)
        assertEquals(8, r.maxColumns)
        assertEquals(3, r.placements.getValue("lib").row, "20 roots wrap into 3 rows, lib below")
    }
}
