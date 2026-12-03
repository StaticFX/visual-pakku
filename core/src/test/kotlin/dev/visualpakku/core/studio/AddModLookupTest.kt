package dev.visualpakku.core.studio

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchQuery
import dev.visualpakku.core.search.PlatformSearch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/** What the Studio's "Add <mod>" finds on Modrinth by slug. NETWORK_TESTS=1. */
class AddModLookupTest {
    @Test fun lookup(): Unit = runBlocking {
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        val search = PlatformSearch { null }
        for ((slug, mc, loader) in listOf(Triple("kubejs", "1.21.1", "neoforge"), Triple("kubejs", "26.3", "fabric"), Triple("yosbr", "1.21.1", "fabric"),
            Triple("better-compatibility-checker", "1.21.1", "neoforge"), Triple("crash-assistant", "1.21.1", "fabric"))) {
            for (forPack in listOf(true, false)) {
                val hits = (search.search(SearchQuery(slug, ProjectKind.MOD, mc.takeIf { forPack }, loader.takeIf { forPack }), setOf(Platform.MODRINTH)) as? Outcome.Ok)?.value?.hits.orEmpty()
                println("LOOKUP $slug $mc $loader forPack=$forPack -> found=${hits.any { h -> h.slugs.values.any { it.equals(slug, true) } }} (top: ${hits.take(3).map { it.slugs[Platform.MODRINTH] }})")
            }
        }
    }
}
