package dev.visualpakku.core.curseforge

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/** Browser downloads only record the CDN address: the project's slug is guessed from the jar. */
class CurseForgeSlugTest {
    private fun jar(name: String, entry: String, text: String) = Files.createTempDirectory("dl").resolve(name).also { p ->
        ZipOutputStream(Files.newOutputStream(p)).use { z -> z.putNextEntry(ZipEntry(entry)); z.write(text.toByteArray()); z.closeEntry() }
    }

    @Test fun `display name, mod id and file name, a curseforge link first`() {
        val neo = jar("cbc_machines_of_war-0.2.0.jar", "META-INF/neoforge.mods.toml", """
            #displayURL="https://change.me.example.invalid/" #optional
            [[mods]]
            modId="cbc_machines_of_war" #mandatory
            displayName="CBC: Machines of War" #mandatory
            [[dependencies.cbc_machines_of_war]]
                modId="neoforge"
        """.trimIndent())
        assertEquals(listOf("cbc-machines-of-war"), CurseForgeLink.slugCandidates(neo))

        val dismantle = jar("createDismantle-1.0.0.jar", "META-INF/neoforge.mods.toml", "modId = \"dismantle\"\ndisplayName = \"Create: Dismantle\"\n")
        assertEquals(listOf("create-dismantle", "dismantle", "createdismantle"), CurseForgeLink.slugCandidates(dismantle))

        val fabric = jar("sodium-fabric-0.6.jar", "fabric.mod.json",
            """{"id":"sodium","name":"Sodium","contact":{"homepage":"https://www.curseforge.com/minecraft/mc-mods/sodium-cf"}}""")
        assertEquals("sodium-cf", CurseForgeLink.slugCandidates(fabric).first())
    }
}
