package dev.visualpakku.core.studio

import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.pakku.PakkuOverrides
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PakkuOverridesTest {
    private val base = "{\n    \"name\": \"P\",\n    \"overrides\": [\n        \"config\"\n    ]\n}\n"

    @Test fun `adds to an existing list, touching nothing else`() =
        assertEquals("{\n    \"name\": \"P\",\n    \"overrides\": [\n        \"config\",\n        \"kubejs\"\n    ]\n}\n",
            PakkuOverrides.withEntry(base, "kubejs", OverrideScope.COMMON))

    @Test fun `already listed - nothing to do`() = assertNull(PakkuOverrides.withEntry(base, "config", OverrideScope.COMMON))

    @Test fun `a new list for another side`() =
        assertEquals("{\n    \"name\": \"P\",\n    \"overrides\": [\n        \"config\"\n    ],\n    \"client_overrides\": [\n        \"config/yosbr\"\n    ]\n}\n",
            PakkuOverrides.withEntry(base, "config/yosbr", OverrideScope.CLIENT))

    @Test fun `an empty list`() =
        assertEquals("{\n    \"overrides\": [\n        \"a\"\n    ]\n}\n", PakkuOverrides.withEntry("{\n    \"overrides\": []\n}\n", "a", OverrideScope.COMMON))
}
