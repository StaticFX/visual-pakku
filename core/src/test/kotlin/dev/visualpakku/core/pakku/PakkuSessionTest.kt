package dev.visualpakku.core.pakku

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import teksturepako.pakku.api.data.workingPath
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class PakkuSessionTest {
    @Test
    fun `sets and restores working path, serializing concurrent packs`() = runTest {
        val before = workingPath
        val seen = listOf("/tmp/pack-a", "/tmp/pack-b", "/tmp/pack-c").map { dir ->
            async {
                PakkuSession.withPack(Path.of(dir)) {
                    val start = workingPath
                    delay(20) // another pack must not sneak in here
                    start to workingPath
                }
            }
        }.awaitAll()

        seen.forEach { (start, end) -> assertEquals(start, end) }
        assertEquals(setOf("/tmp/pack-a", "/tmp/pack-b", "/tmp/pack-c"), seen.map { it.first }.toSet())
        assertEquals(before, workingPath)
    }
}
