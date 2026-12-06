package dev.visualpakku.core.plan

import dev.visualpakku.core.model.*
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class RemovalPlannerTest {
    private val summary = PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf("1.21.1"), listOf(Loader("fabric", "0.16")), setOf(Platform.MODRINTH))
    private fun mod(id: String, deps: Set<String> = emptySet()) = ProjectEntry(
        id = id, name = id.uppercase(), slugs = emptyMap(), kind = ProjectKind.MOD, side = Side.BOTH, platforms = emptySet(), fileName = "$id.jar",
        releaseType = "release", blockedOnCurseForge = false, dependencyIds = deps, dependentIds = emptySet(), localFile = null,
        fileLoaders = emptyList(), fileMcVersions = emptyList(), fileSha1 = null,
    )

    @Test fun `removes the chain of dependencies nothing else needs, keeps shared ones`() {
        // addon -> lib -> core-lib, and addon -> api, which 'other' needs too
        val details = PackDetails(summary, listOf(mod("addon", setOf("lib")), mod("lib"), mod("corelib"), mod("api"), mod("other")))
        val links = mapOf("lib" to setOf("corelib"), "addon" to setOf("api"), "other" to setOf("api"))
        val plan = RemovalPlanner.plan(details, "addon", links)!!
        assertEquals(listOf("corelib", "lib"), plan.orphanedDependencies.map { it.id })
        assertEquals(listOf("LIB"), plan.neededFor["corelib"])
        assertEquals(listOf("api" to listOf("other")), plan.keptDependencies.map { (d, by) -> d.id to by.map { it.id } })
        // removing a library: who still needs it
        assertEquals(listOf("ADDON"), RemovalPlanner.plan(details, "lib", links)!!.requiredBy.map { it.name })
    }
}
