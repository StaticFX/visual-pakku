package dev.visualpakku.core.debug

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LogEntriesTest {
    private val log = listOf(
        "[05Dec2026 14:05:20.112] [main/INFO] [net.neoforged.fml.loading.moddiscovery.ModDiscoverer/SCAN]: Found 4 mods",
        "[05Dec2026 14:05:22.371] [Render thread/ERROR] [net.neoforged.fml.ModLoader/LOADING]: Failed to load shaders",
        "java.lang.RuntimeException: net.minecraft.server.ChainedJsonException: Invalid shaders/core/particle.json: File not found",
        "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.renderer.GameRenderer.reloadShaders(GameRenderer.java:23834) ~[client.jar%23483!/:?] {re:mixin,pl:mixin:APP:mixins.iris.json:GameRendererAccessor from mod iris,pl:mixin:APP:mixins.iris.json:MixinGameRenderer from mod iris,pl:mixin:APP:veil.debug.mixins.json:X from mod veil}",
        "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Minecraft.<init>(Minecraft.java:601) ~[client.jar] {}",
        "\tat TRANSFORMER/iris@1.8.0/net.irisshaders.iris.Iris.onLoad(Iris.java:42) ~[iris.jar] {}",
        "Caused by: java.io.FileNotFoundException: particle.json",
        "\tat java.base/java.io.FileInputStream.open(Unknown Source) ~[?:?] {}",
        "\t... 12 more",
        "[05Dec2026 14:05:23.001] [Render thread/WARN] [net.minecraft.client.Minecraft/]: Stopping!",
    )

    @Test fun `a log line and its stack trace are one entry`() {
        val e = LogEntries.group(log)
        assertEquals(3, e.size)
        assertEquals("14:05:22", e[1].time)
        assertEquals(GameLogs.Level.ERROR, e[1].level)
        assertEquals("ModLoader", e[1].logger)
        assertEquals("Failed to load shaders", e[1].message)
        assertEquals(7, e[1].rest.size)
        assertEquals(GameLogs.Level.WARN, e[2].level)
    }

    @Test fun `a frame taken apart, its mixins counted once per mod`() {
        val f = LogEntries.frame(log[3])!!
        assertEquals("minecraft", f.module)
        assertEquals("GameRenderer", f.className)
        assertEquals("reloadShaders", f.method)
        assertEquals("GameRenderer.java:23834", f.location)
        assertEquals(listOf("iris", "veil"), f.mixinMods)
        assertNull(LogEntries.frame(log[7])!!.location, "Unknown Source says nothing")
    }

    @Test fun `collapsed, it keeps the exceptions, where it broke, and the mods' frames`() {
        val rest = LogEntries.group(log)[1].rest
        val keep = LogEntries.highlights(rest).map { rest[it] }
        assertEquals(listOf(rest[0], rest[1], rest[3], rest[4], rest[5]), keep)
        assertEquals(Triple("RuntimeException", "java.lang.", "net.minecraft.server.ChainedJsonException: Invalid shaders/core/particle.json: File not found"), LogEntries.exceptionParts(rest[0]))
    }

    @Test fun `a crash report groups by its own lines`() {
        val e = LogEntries.group(javaClass.getResource("/crashes/neoforge-runtime.txt")!!.readText().lines())
        val err = e.first { it.message.startsWith("net.neoforged.fml.ModLoadingException") }
        assertEquals(GameLogs.Level.ERROR, err.level)
        assert(err.rest.any { it.contains("cmverticaladditions") })
    }
}
