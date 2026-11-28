package dev.visualpakku.core.search

import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlatformSearchTest {
    private fun hit(key: String, platform: Platform, slug: String, downloads: Long = 1) =
        SearchHit(key, slug, "", "", null, downloads, mapOf(platform to slug), null, emptyList())

    @Test
    fun `merges hits with the same slug and keeps modrinth order`() {
        val merged = PlatformSearch.merge(
            listOf(hit("a", Platform.MODRINTH, "jei", 10), hit("b", Platform.MODRINTH, "sodium", 5)),
            listOf(hit("cf:1", Platform.CURSEFORGE, "JEI", 100), hit("cf:2", Platform.CURSEFORGE, "cf-only")),
        )
        assertEquals(listOf("a", "b", "cf:2"), merged.map { it.key })
        assertEquals(setOf(Platform.MODRINTH, Platform.CURSEFORGE), merged[0].slugs.keys)
        assertEquals(110, merged[0].downloads)
    }

    @Test
    fun `side from modrinth environment`() {
        assertEquals(Side.BOTH, PlatformSearch.sideOf("required", "optional"))
        assertEquals(Side.CLIENT, PlatformSearch.sideOf("required", "unsupported"))
        assertEquals(Side.SERVER, PlatformSearch.sideOf("unsupported", "required"))
        assertNull(PlatformSearch.sideOf("unknown", "unknown"))
    }
}
