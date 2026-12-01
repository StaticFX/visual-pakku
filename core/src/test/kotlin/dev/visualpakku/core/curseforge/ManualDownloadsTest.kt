package dev.visualpakku.core.curseforge

import dev.visualpakku.core.sync.Hashing
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Files downloaded by hand are picked up from the Downloads folder only when their checksum is the expected one. */
class ManualDownloadsTest {
    @Test fun `takes a matching download, renamed copies too, and never a same-named file with other bytes`() {
        val downloads = Files.createTempDirectory("downloads")
        val manual = ManualDownloads(Files.createTempDirectory("cache"))
        // what the pack expects: its checksum comes from a reference copy
        val reference = Files.createTempFile("ref", ".jar").also { it.writeText("the real mod") }
        val wanted = BlockedFile("Example Mod", "example-mod-1.0.jar", "https://example.invalid", Hashing.sha1(reference), 0)
        val other = BlockedFile("Other Mod", "other-mod-2.0.jar", "https://example.invalid", Hashing.sha1(reference).reversed(), 0)

        // the browser saved it as "example-mod-1.0 (1).jar"; a same-named file with other bytes sits next to the other one
        downloads.resolve("example-mod-1.0 (1).jar").writeText("the real mod")
        downloads.resolve("other-mod-2.0.jar").writeText("something else")

        val found = manual.collect(listOf(wanted, other), listOf(downloads))
        assertEquals(setOf(wanted), found)
        assertNotNull(manual.cached(wanted), "kept in the cache, so the instance update and exports find it")
        assertNull(manual.cached(other), "a same-named file with a different checksum is ignored")
    }
}
