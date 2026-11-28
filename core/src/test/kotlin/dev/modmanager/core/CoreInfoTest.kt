package dev.modmanager.core

import kotlin.test.Test
import kotlin.test.assertTrue

class CoreInfoTest {
    @Test
    fun `pakku is on the classpath via composite build`() {
        assertTrue(CoreInfo.pakkuVersion.isNotBlank())
    }
}
