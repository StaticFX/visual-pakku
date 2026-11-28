package dev.visualpakku.core.graph

import kotlin.test.Test
import kotlin.test.assertEquals

class GraphSlicesTest {
    private val edges = listOf(
        "create" to "flywheel", "flywheel" to "api", "addon" to "create", "other" to "api", "unrelated" to "lib",
    )

    @Test
    fun `focus keeps dependencies and direct dependents`() {
        assertEquals(setOf("create", "flywheel", "api", "addon"), GraphSlices.focus(edges, "create"))
        assertEquals(setOf("create", "flywheel"), GraphSlices.focus(edges, "create", depthDown = 1, depthUp = 0))
    }

    @Test
    fun `hubs are libraries with many dependents`() {
        val many = (1..6).map { "m$it" to "fabric-api" } + ("x" to "small-lib")
        assertEquals(mapOf("fabric-api" to 6), GraphSlices.hubs(many))
    }
}
