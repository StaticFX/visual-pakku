package dev.visualpakku.core.studio

import dev.visualpakku.core.model.*
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class StudioCatalogTest {
    private val summary = PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf("1.21.1"), listOf(Loader("neoforge", "21.1.1")), setOf(Platform.MODRINTH))
    private fun mod(id: String, slug: String = id, local: Set<String>? = null) = ProjectEntry(
        id = id, name = id, slugs = if (local != null) emptyMap() else mapOf(Platform.MODRINTH to slug), kind = ProjectKind.MOD, side = Side.BOTH,
        platforms = emptySet(), fileName = "$id.jar", releaseType = null, blockedOnCurseForge = false, dependencyIds = emptySet(), dependentIds = emptySet(),
        localFile = local?.let { LocalFile(".pakku/overrides/mods/$id.jar", 1, it) })
    private val yosbr = ModRequirement("YOSBR", setOf("yosbr"), modrinth = "yosbr", loaders = setOf("fabric", "quilt"))
    private val defaultOptions = ModRequirement("Default Options", setOf("defaultoptions"), modrinth = "default-options")

    @Test fun `found by slug, by a local jar's mod id, or by the jar cache`() {
        assertIs<Availability.Ready>(StudioCatalog.availability(listOf(defaultOptions), summary, listOf(mod("x", "default-options")), emptyMap()))
        assertIs<Availability.Ready>(StudioCatalog.availability(listOf(defaultOptions), summary, listOf(mod("x", local = setOf("defaultoptions"))), emptyMap()))
        assertIs<Availability.Ready>(StudioCatalog.availability(listOf(defaultOptions), summary, listOf(mod("x", "dopt")), mapOf("x" to setOf("defaultoptions"))))
    }

    @Test fun `missing - only what fits the loader is offered`() {
        val a = StudioCatalog.availability(listOf(yosbr, defaultOptions), summary, emptyList(), emptyMap())
        assertEquals(listOf(defaultOptions), (a as Availability.Missing).options)
        assertIs<Availability.NotApplicable>(StudioCatalog.availability(listOf(yosbr), summary, emptyList(), emptyMap()))
    }

}
