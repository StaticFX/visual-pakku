package dev.visualpakku.core.sync

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.test.Test
import kotlin.test.assertEquals

class FileHashCacheTest {
    @Test fun `unchanged files aren't read again, changed ones are, and it survives a restart`() {
        val dir = Files.createTempDirectory("hc")
        val f = dir.resolve("a.jar").also { Files.writeString(it, "one") }
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() - 60_000))
        var reads = 0
        val compute = { p: java.nio.file.Path -> reads++; Hashing.digest("SHA-1", p) }
        val cache = FileHashCache(dir.resolve("cache/sha1.tsv"))
        val first = cache.sha1(f, compute)
        assertEquals(first, cache.sha1(f, compute)); assertEquals(1, reads)

        // a new start reads the saved list
        val saveMethod = FileHashCache::class.java.getDeclaredMethod("save").apply { isAccessible = true }
        saveMethod.invoke(cache)
        val again = FileHashCache(dir.resolve("cache/sha1.tsv"))
        assertEquals(first, again.sha1(f, compute)); assertEquals(1, reads)

        // changed content (size/time differ): read again
        Files.writeString(f, "two, longer")
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() - 30_000))
        val second = again.sha1(f, compute)
        assertEquals(2, reads)
        assertEquals(Hashing.digest("SHA-1", f), second)
    }
}
