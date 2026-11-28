package dev.visualpakku.core.catalog

import kotlin.test.Test
import kotlin.test.assertEquals

class VersionCatalogTest {
    @Test
    fun `neoforge prefix for old and year based versions`() {
        assertEquals("21.1.", HttpVersionCatalog.neoForgePrefix("1.21.1"))
        assertEquals("21.0.", HttpVersionCatalog.neoForgePrefix("1.21"))
        assertEquals("26.3.0.", HttpVersionCatalog.neoForgePrefix("26.3"))
        assertEquals("26.3.1.", HttpVersionCatalog.neoForgePrefix("26.3.1"))
    }

    @Test
    fun `neoforge versions filtered and newest stable first`() {
        val all = listOf("21.0.5", "21.1.1", "21.1.2-beta", "21.1.3", "21.10.1")
        assertEquals(listOf("21.1.3", "21.1.1", "21.1.2-beta"), HttpVersionCatalog.neoForgeVersionsFor("1.21.1", all))
    }
}
