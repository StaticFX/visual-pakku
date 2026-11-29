package dev.visualpakku.core.library

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuPackRepository
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModUpdateCacheTest {
    @Test
    fun `saves a check per pack and drops updates that no longer apply`() = runBlocking {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val details = PakkuPackRepository().loadDetails(id).orFail()
        val sodium = details.projects.first { it.slugs[Platform.MODRINTH] == "sodium" }
        val lithium = details.projects.first { it.slugs[Platform.MODRINTH] == "lithium" }
        val cache = ModUpdateCache(Files.createTempDirectory("mod-updates"))
        assertNull(cache.read(id))

        val updates = listOf(
            AvailableUpdate(sodium.id, sodium.name, sodium.fileName, "sodium-new.jar", "release", null, mapOf(Platform.MODRINTH to "abc")),
            // lithium's file changed since the check (it was updated): no longer applies
            AvailableUpdate(lithium.id, lithium.name, "lithium-old.jar", "lithium-new.jar"),
            AvailableUpdate("gone", "Removed mod", "gone.jar", "gone-2.jar"),
        )
        cache.write(id, ModUpdateCache.Entry(1234L, updates))
        val back = cache.read(id)!!
        assertEquals(1234L, back.checkedAt)
        assertEquals(updates, back.updates)

        assertEquals(listOf(sodium.id), ModUpdateCache.stillValid(back.updates, details).map { it.projectId })
    }
}
