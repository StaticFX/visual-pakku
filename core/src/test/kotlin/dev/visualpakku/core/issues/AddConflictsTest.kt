package dev.visualpakku.core.issues

import dev.visualpakku.core.model.*
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddConflictsTest {
    private val summary = PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf("1.21.1"), listOf(Loader("fabric", "0.16")), setOf(Platform.MODRINTH))

    private fun mod(id: String, name: String = id, mrId: String? = "mr-$id", local: Set<String>? = null) = ProjectEntry(
        id = id, name = name, slugs = if (local != null) emptyMap() else mapOf(Platform.MODRINTH to id), kind = ProjectKind.MOD, side = Side.BOTH,
        platforms = if (local != null) emptySet() else setOf(Platform.MODRINTH), fileName = "$id.jar", releaseType = "release", blockedOnCurseForge = false,
        dependencyIds = emptySet(), dependentIds = emptySet(), localFile = local?.let { LocalFile(".pakku/overrides/mods/$id.jar", 1, it) },
        platformIds = if (local != null || mrId == null) emptyMap() else mapOf(Platform.MODRINTH to mrId),
    )

    private fun hit(slug: String, mrId: String = "mr-$slug", name: String = slug) =
        SearchHit(mrId, name, "", "", null, 0, mapOf(Platform.MODRINTH to slug), Side.BOTH, emptyList())

    @Test fun `a mod in the pack that declares the new one incompatible`() {
        val details = PackDetails(summary, listOf(mod("sodium")))
        val graph = DependencyGraph(mapOf("sodium" to listOf(
            DependencyEdge(DependencyType.INCOMPATIBLE, "OptiFabric", "mr-optifabric", Platform.MODRINTH, "optifabric", null, null))))
        val found = AddConflicts.quick(hit("optifabric", name = "OptiFabric"), details, graph)
        assertEquals(listOf(AddConflict.Kind.INCOMPATIBLE), found.map { it.kind })
        assertEquals(listOf("sodium"), found.single().entryIds)
    }

    @Test fun `required and optional dependencies are no conflict`() {
        val details = PackDetails(summary, listOf(mod("create")))
        val graph = DependencyGraph(mapOf("create" to listOf(
            DependencyEdge(DependencyType.OPTIONAL, "JEI", "mr-jei", Platform.MODRINTH, "jei", null, null))))
        assertTrue(AddConflicts.quick(hit("jei"), details, graph).isEmpty())
    }

    @Test fun `the same mod as a local jar`() {
        val details = PackDetails(summary, listOf(mod("jei-local", name = "Just Enough Items", local = setOf("jei"))))
        val found = AddConflicts.quick(hit("jei", name = "JEI"), details, null)
        assertEquals(listOf(AddConflict.Kind.ALREADY_IN_PACK), found.map { it.kind })
        assertTrue(!found.single().blocking)
    }

    @Test fun `nothing for an unrelated mod`() {
        val details = PackDetails(summary, listOf(mod("sodium"), mod("lithium")))
        assertTrue(AddConflicts.quick(hit("iris"), details, DependencyGraph(emptyMap())).isEmpty())
    }
}
