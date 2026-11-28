package dev.visualpakku.core.library

import dev.visualpakku.core.model.PackId
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class PackLibraryTest {
    @Test
    fun `persists added packs without duplicates`() = runTest {
        val dir = Files.createTempDirectory("lib")
        val a = PackId.of(Path.of("/tmp/a"))
        val b = PackId.of(Path.of("/tmp/b"))

        PackLibrary(dir).apply { add(a); add(b); add(a) }

        assertEquals(listOf(a, b), PackLibrary(dir).list())
        assertEquals(listOf(b), PackLibrary(dir).remove(a))
    }

    @Test
    fun `corrupt library file yields empty list`() = runTest {
        val dir = Files.createTempDirectory("lib")
        Files.writeString(dir.resolve("packs.json"), "garbage")
        assertEquals(emptyList(), PackLibrary(dir).list())
    }

    @Test
    fun `entries are sorted by last opened`() = runTest {
        val dir = Files.createTempDirectory("lib")
        val a = PackId.of(Path.of("/tmp/a")); val b = PackId.of(Path.of("/tmp/b"))
        val lib = PackLibrary(dir)
        lib.add(a); lib.add(b)
        lib.touch(a, now = 10); lib.touch(b, now = 5)
        assertEquals(listOf(a, b), PackLibrary(dir).entries().map { it.id })
        lib.touch(b, now = 20)
        assertEquals(listOf(b, a), PackLibrary(dir).entries().map { it.id })
        lib.remove(b)
        assertEquals(listOf(a), PackLibrary(dir).entries().map { it.id })
    }
}
