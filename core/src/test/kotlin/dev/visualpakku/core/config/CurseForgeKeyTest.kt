package dev.visualpakku.core.config

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertNotNull

class CurseForgeKeyTest {
    @Test
    fun `an invalid key is rejected with a clear message`() = runBlocking {
        assertNotNull(CurseForgeKey.verify(""))
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        val msg = CurseForgeKey.verify("\$2a\$10\$definitelyNotAValidKey")
        println("CFKEY: $msg")
        assertNotNull(msg)
    }
}
