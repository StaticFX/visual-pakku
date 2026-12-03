package dev.visualpakku.core.studio

import dev.visualpakku.core.studio.identity.IdentityStatus
import dev.visualpakku.core.studio.identity.IdentityTarget
import dev.visualpakku.core.studio.identity.Identity
import dev.visualpakku.core.studio.identity.PackIdentity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PackIdentityTest {
    private val id = Identity("Sky Factory", "2.1.0")
    private fun plan(files: Map<String, String>, present: Set<String> = setOf("bcc", "crash-assistant", "window-title"), loader: String = "neoforge", mc: String = "1.21.1") =
        PackIdentity.plan(id, loader, mc, { t: IdentityTarget -> t.id in present }, { files[it] }).associateBy { it.target.id }

    private val bccToml = """
        #General settings
        [general]
        	#The CurseForge project ID for the modpack
        	modpackProjectID = 0
        	#The name of the modpack
        	modpackName = "PLEASE_CHANGE_ME"
        	#The version of the modpack
        	modpackVersion = "CHANGE_ME"
        	useMetadata = false
    """.trimIndent() + "\n"

    @Test fun `BCC toml - only the two values change, comments stay`() {
        val s = plan(mapOf("config/bcc-common.toml" to bccToml)).getValue("bcc")
        assertEquals(IdentityStatus.DIFFERS, s.status)
        assertEquals(bccToml.replace("\"PLEASE_CHANGE_ME\"", "\"Sky Factory\"").replace("\"CHANGE_ME\"", "\"2.1.0\""), s.synced)
    }

    @Test fun `BCC flat json and nested json`() {
        val flat = "{\n  \"projectID\": 0,\n  \"modpackName\": \"x\",\n  \"modpackVersion\": \"1\",\n  \"useMetadata\": false\n}\n"
        assertEquals(flat.replace("\"x\"", "\"Sky Factory\"").replace("\"1\"", "\"2.1.0\""), plan(mapOf("config/bcc.json" to flat), loader = "fabric", mc = "1.20.1").getValue("bcc").synced)
        val nested = "{\n  \"modpackName\": {\n    \"value\": \"CHANGE_ME\",\n    \"comments\": [\"The name\"]\n  },\n  \"modpackVersion\": {\n    \"value\": \"CHANGE_ME\"\n  }\n}\n"
        val synced = plan(mapOf("config/bcc-common.json" to nested), mc = "1.21.4").getValue("bcc").synced!!
        assertTrue("\"value\": \"Sky Factory\"" in synced && "\"value\": \"2.1.0\"" in synced && "The name" in synced, synced)
    }

    @Test fun `in sync - nothing to write`() {
        val done = bccToml.replace("\"PLEASE_CHANGE_ME\"", "\"Sky Factory\"").replace("\"CHANGE_ME\"", "\"2.1.0\"")
        val s = plan(mapOf("config/bcc-common.toml" to done)).getValue("bcc")
        assertEquals(IdentityStatus.IN_SYNC, s.status); assertNull(s.synced)
    }

    @Test fun `no file yet - one in the right format for the loader and version`() {
        assertEquals("config/bcc-common.toml", plan(emptyMap()).getValue("bcc").path)
        assertEquals("config/bcc.json", plan(emptyMap(), loader = "fabric", mc = "1.20.1").getValue("bcc").path)
        assertEquals("config/bcc-common.json", plan(emptyMap(), loader = "fabric", mc = "1.21.4").getValue("bcc").path)
        val s = plan(emptyMap()).getValue("bcc")
        assertEquals(IdentityStatus.FILE_MISSING, s.status)
        assertTrue("modpackName = \"Sky Factory\"" in s.synced!!)
    }

    @Test fun `Crash Assistant reads from BCC when it's there, else gets the name itself`() {
        val ca = "[general]\n\thelp_link = \"CHANGE_ME\"\n\n[text]\n\tmodpack_name = \"Minecraft\"\n"
        assertTrue("\$BCC.modpackName\$ \$BCC.modpackVersion\$" in plan(mapOf("config/crash_assistant/config.toml" to ca)).getValue("crash-assistant").synced!!)
        assertTrue("modpack_name = \"Sky Factory 2.1.0\"" in plan(mapOf("config/crash_assistant/config.toml" to ca), present = setOf("crash-assistant")).getValue("crash-assistant").synced!!)
    }

    @Test fun `a missing section is added`() {
        val s = plan(mapOf("config/crash_assistant/config.toml" to "[general]\n\thelp_link = \"x\"\n"), present = setOf("crash-assistant")).getValue("crash-assistant")
        assertEquals("[general]\n\thelp_link = \"x\"\n\n[text]\n\tmodpack_name = \"Sky Factory 2.1.0\"\n", s.synced)
    }

    @Test fun `mod not in the pack - nothing written`() {
        val s = plan(emptyMap(), present = emptySet()).getValue("window-title")
        assertEquals(IdentityStatus.MOD_MISSING, s.status); assertNull(s.synced)
    }
}
