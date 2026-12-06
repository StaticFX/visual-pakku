package dev.visualpakku.core.debug

import dev.visualpakku.core.debug.CrashAnalyzer.Confidence
import dev.visualpakku.core.debug.ModSwitches.InstalledMod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrashAnalyzerTest {
    private fun text(name: String) = javaClass.getResource("/crashes/$name")!!.readText()
    private fun mod(file: String, name: String, vararg ids: String) = InstalledMod(file, name, true, ids.toSet(), emptySet())
    private val mods = listOf(
        mod("reeses.jar", "Reese's Sodium Options", "reeses_sodium_options"),
        mod("soapi.jar", "Sodium Options API", "sodiumoptionsapi"),
        mod("sodium.jar", "Sodium", "sodium"),
        mod("sable.jar", "Sable", "sable", "veil"),
        mod("cmva.jar", "Create More: Vertical Belts", "cmverticaladditions"),
        mod("create.jar", "Create", "create"),
    )

    @Test fun `neoforge loading issues name both mods, in plain words`() {
        val a = CrashAnalyzer.analyze(text("neoforge-loading.txt"), mods)
        assertTrue(a.loading)
        assertEquals(listOf("reeses_sodium_options", "sodium"), a.suspects.map { it.modId })
        val reeses = a.suspects[0]
        assertEquals(Confidence.HIGH, reeses.confidence)
        assertEquals("It doesn't work with Sodium Options API 1.0.10.", reeses.reason)
        assertEquals("soapi.jar", reeses.other?.file)
        val sodium = a.suspects[1]
        assertEquals("sable.jar", sodium.other?.file, "veil comes with Sable")
        assertTrue(sodium.reason.startsWith("It doesn't work with Sable 4.3.2. The mod says: This version of Veil"), sodium.reason)
    }

    @Test fun `a mod failing while the game loads`() {
        val a = CrashAnalyzer.analyze(text("neoforge-runtime.txt"), mods)
        val first = a.suspects.first()
        assertEquals("cmverticaladditions", first.modId)
        assertEquals("cmva.jar", first.file)
        assertEquals(Confidence.HIGH, first.confidence)
        assertTrue("Duplicate client extensions registration" in first.reason, first.reason)
    }

    @Test fun `a missing dependency, as NeoForge and Fabric write it`() {
        val neo = CrashAnalyzer.analyze("""
            -- Mod loading issue for: sodiumoptionsapi --
            Details:
            	Failure message: Mod sodiumoptionsapi requires reeses_sodium_options any
            		Currently, reeses_sodium_options is not installed
            		
            	Mod version: 1.0.10
        """.trimIndent(), mods)
        assertEquals("It needs Reese's Sodium Options, which isn't installed.", neo.suspects.single().reason)
        val fabric = CrashAnalyzer.analyze("""
            Incompatible mods found!
             - Mod 'Sodium Options API' (sodiumoptionsapi) 1.0.10 requires any version of 'Reese's Sodium Options' (reeses_sodium_options), which is missing!
        """.trimIndent(), mods)
        assertEquals("sodiumoptionsapi", fabric.suspects.single().modId)
        assertEquals("It needs Reese's Sodium Options, which isn't installed.", fabric.suspects.single().reason)
    }

    @Test fun `a crash in a mod's code, from the stack trace`() {
        val a = CrashAnalyzer.analyze("""
            Description: Ticking entity

            java.lang.NullPointerException: Cannot invoke "Object.hashCode()" because "key" is null
            	at TRANSFORMER/create@6.0.6/com.simibubi.create.content.Foo.tick(Foo.java:10) ~[create.jar%23500!/:?] {re:mixin}
            	at TRANSFORMER/create@6.0.6/com.simibubi.create.content.Bar.tick(Bar.java:20) ~[create.jar%23500!/:?] {}
            	at TRANSFORMER/minecraft@1.21.1/net.minecraft.world.level.Level.tick(Level.java:1) ~[client.jar] {re:mixin,pl:mixin:APP:sodium.mixins.json:LevelMixin from mod sodium}
        """.trimIndent(), mods)
        assertEquals("The game crashed: NullPointerException: Cannot invoke \"Object.hashCode()\" because \"key\" is null", a.summary)
        assertEquals(listOf("create", "sodium"), a.suspects.map { it.modId })
        assertEquals(Confidence.MEDIUM, a.suspects[0].confidence)
        assertEquals(Confidence.LOW, a.suspects[1].confidence)
    }

    @Test fun `log levels`() {
        assertEquals(GameLogs.Level.ERROR, GameLogs.levelOf("[14:05:20] [main/ERROR]: boom"))
        assertEquals(GameLogs.Level.WARN, GameLogs.levelOf("[05Dec2026 14:05:25.958] [main/WARN] [STDERR/]: x"))
        assertEquals(GameLogs.Level.OTHER, GameLogs.levelOf("\tat foo.Bar.baz(Bar.java:1)"))
    }

    @Test fun `code a mod's mixin added to a game method`() {
        val a = CrashAnalyzer.analyze("""
            Description: Rendering overlay

            java.lang.RuntimeException: net.minecraft.server.ChainedJsonException: Invalid shaders/core/particle.json: File not found
            	at TRANSFORMER/minecraft@1.21.1/net.minecraft.client.renderer.GameRenderer.handler${'$'}moc000${'$'}watut${'$'}onLoadShaders(GameRenderer.java:23834) ~[client.jar] {re:mixin,pl:mixin:APP:mixins.iris.json:MixinGameRenderer from mod iris}
            	at TRANSFORMER/minecraft@1.21.1/net.minecraft.client.renderer.GameRenderer.reloadShaders(GameRenderer.java:731) ~[client.jar] {}
        """.trimIndent(), mods + mod("watut.jar", "What Are They Up To", "watut") + mod("iris.jar", "Iris", "iris"))
        val first = a.suspects.first()
        assertEquals("watut", first.modId)
        assertEquals(Confidence.HIGH, first.confidence)
        assertEquals("It crashed in code this mod adds to Minecraft (onLoadShaders).", first.reason)
    }
}
