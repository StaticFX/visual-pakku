package dev.visualpakku.core.instances

import kotlin.test.Test

/** Prints what discovery finds on this machine. Read-only; only with LOCAL_DISCOVERY=1. */
class LocalDiscoveryCheck {
    @Test
    fun `print local instances`() {
        if (System.getenv("LOCAL_DISCOVERY") != "1") return
        InstanceDiscovery().discover().forEach { println("FOUND ${it.launcher} | ${it.name} | ${it.mcVersion} ${it.loader} | ${it.gameDir}") }
    }
}
