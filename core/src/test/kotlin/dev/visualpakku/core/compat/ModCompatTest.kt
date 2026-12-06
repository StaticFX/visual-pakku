package dev.visualpakku.core.compat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModCompatTest {
    private fun maven(v: String, r: String) = VersionRanges.matches(v, ModDependency("x", listOf(r), RangeSyntax.MAVEN, true))
    private fun fabric(v: String, vararg r: String) = VersionRanges.matches(v, ModDependency("x", r.toList(), RangeSyntax.FABRIC, true))

    @Test
    fun `maven ranges`() {
        assertEquals(true, maven("6.0.4", "[6.0,6.1)"))
        assertEquals(false, maven("6.1.0", "[6.0,6.1)"))
        assertEquals(true, maven("6.1.0", "[6.0,)"))
        assertEquals(false, maven("5.9", "[6.0,)"))
        assertEquals(true, maven("1.0", "(,1.0]"))
        assertEquals(true, maven("2.0", "1.0")) // bare version: only a recommendation
        assertEquals(true, maven("6.0.4", ""))
        assertEquals(true, maven("1.2", "[1.0,1.1),[1.2,1.3)"))
        assertEquals(false, maven("6.1.0-beta.2", "[6.1.0,)"))
        assertEquals(true, maven("1.3.3a-community", "[1.3.1,)"))
        assertEquals(true, maven("2.1.4.", "[2.1.4,)"))
    }

    @Test
    fun `fabric predicates`() {
        assertEquals(true, fabric("0.5.2", ">=0.5"))
        assertEquals(false, fabric("0.4.9", ">=0.5"))
        assertEquals(true, fabric("1.2.9", "~1.2.3"))
        assertEquals(false, fabric("1.3.0", "~1.2.3"))
        assertEquals(true, fabric("1.9.0", "^1.2"))
        assertEquals(false, fabric("2.0.0", "^1.2"))
        assertEquals(true, fabric("1.21.1", "1.21.x"))
        assertEquals(false, fabric("1.20.4", "1.21.x"))
        assertEquals(true, fabric("1.0.0", ">=0.9 <2"))
        assertEquals(true, fabric("3.0.0", "<2", ">=3")) // alternatives
        assertEquals(null, fabric("\${version}", ">=1"))
    }

    @Test
    fun `reads mods toml with dependencies and a jarVersion placeholder`() {
        val toml = """
            modLoader="javafml"
            [[mods]] #mandatory
            modId="aeronautics"
            version="${'$'}{file.jarVersion}"
            [[dependencies."aeronautics"]] #optional
                modId="create"
                type="required"
                versionRange="[6.0,6.1)"
            [[dependencies.aeronautics]]
                modId="minecraft"
                type="required"
                versionRange="[1.21.1]"
            [[dependencies.aeronautics]]
                modId = "jei" # comment
                mandatory = false
                versionRange = "[19,)"
        """.trimIndent()
        val m = ModMetadata.toml(toml, "1.3.2").single()
        assertEquals("aeronautics", m.id); assertEquals("1.3.2", m.version)
        assertEquals(listOf("create", "minecraft", "jei"), m.dependencies.map { it.modId })
        assertTrue(m.dependencies[0].mandatory); assertFalse(m.dependencies[2].mandatory)
        assertEquals(listOf("[6.0,6.1)"), m.dependencies[0].ranges)
    }

    @Test
    fun `reads fabric mod json`() {
        val m = ModMetadata.fabric("""{"id":"addon","version":"2.0.0","depends":{"fabricloader":">=0.15","sodium":["~0.5", ">=0.6"]},"breaks":{"optifabric":"*"}}""").single()
        assertEquals(listOf("fabricloader", "sodium", "optifabric"), m.dependencies.map { it.modId })
        assertTrue(m.dependencies.last().incompatible)
    }

    private fun mod(project: String, id: String, version: String, vararg deps: Pair<String, String>) =
        PackMod(project, project, listOf(ModInfo(id, version, deps.map { (d, r) -> ModDependency(d, listOf(r), RangeSyntax.MAVEN, true) })))

    @Test
    fun `an update that leaves a dependent's range is flagged, with the dependent's fitting update as hint`() {
        val create = mod("p-create", "create", "6.0.4")
        val aero = mod("p-aero", "aeronautics", "1.3.2", "create" to "[6.0,6.1)")
        val ok = mod("p-ok", "goggles", "1.0", "create" to "[6.0,)")
        val report = CompatReport(
            listOf(create, aero, ok),
            mapOf(
                "p-create" to mod("p-create", "create", "6.1.0"),
                "p-aero" to mod("p-aero", "aeronautics", "1.3.3", "create" to "[6.1,6.2)"),
            ),
        )
        val issues = report.perUpdate.getValue("p-create")
        assertEquals(1, issues.size)
        assertEquals("p-aero", issues[0].dependentProject)
        assertEquals("6.1.0", issues[0].foundVersion)
        assertEquals("p-aero", issues[0].fixedByAlsoUpdating)
        // updating Aeronautics alone breaks it the other way round
        assertEquals("p-create", report.perUpdate.getValue("p-aero")[0].fixedByAlsoUpdating)
        // both together: fine
        assertTrue(report.check(setOf("p-create", "p-aero")).isEmpty())
        // so each one only needs the other: a notice, not a conflict
        assertEquals(setOf("p-aero"), report.companions["p-create"])
        assertEquals(setOf("p-create"), report.companions["p-aero"])
    }

    @Test
    fun `safe subset leaves out what breaks and keeps the rest`() {
        val report = CompatReport(
            listOf(mod("a", "a", "1.0"), mod("b", "b", "1.0", "a" to "[1.0,2.0)"), mod("c", "c", "1.0")),
            mapOf("a" to mod("a", "a", "2.0"), "c" to mod("c", "c", "1.1")),
        )
        assertEquals(setOf("c"), report.safeSubset(setOf("a", "c")))
        // b has no update that takes a 2.0: a real conflict
        assertEquals(null, report.companions.getValue("a"))
    }

    @Test
    fun `problems the pack already has are not blamed on updates`() {
        val report = CompatReport(
            listOf(mod("a", "a", "3.0"), mod("b", "b", "1.0", "a" to "[1.0,2.0)")),
            mapOf("a" to mod("a", "a", "3.1")),
        )
        assertTrue(report.perUpdate.isEmpty())
    }

    @Test
    fun `a new required mod that the pack doesn't have is flagged, bundled ones are not`() {
        val lib = ModInfo("somelib", "1.0", emptyList())
        val report = CompatReport(
            listOf(mod("a", "a", "1.0")),
            mapOf("a" to PackMod("a", "a", listOf(ModInfo("a", "2.0", listOf(
                ModDependency("newdep", listOf(""), RangeSyntax.MAVEN, true),
                ModDependency("somelib", listOf(""), RangeSyntax.MAVEN, true),
            ), bundled = listOf(lib))))),
        )
        val issues = report.perUpdate.getValue("a")
        assertEquals(listOf("newdep"), issues.map { it.modId })
        assertEquals(CompatIssue.Kind.MISSING, issues[0].kind)
    }

    @Test
    fun `a conflict with a mod bundled in another jar names that jar as where it sits`() {
        // Sable bundles Veil 4.3.2; the new Sodium breaks Veil below 4.3.3
        val sable = PackMod("sable", "Sable", listOf(ModInfo("sable", "2.0.5", emptyList(), bundled = listOf(ModInfo("veil", "4.3.2", emptyList())))))
        val report = CompatReport(
            listOf(sable, mod("sodium", "sodium", "0.8.13")),
            mapOf("sodium" to PackMod("sodium", "Sodium", listOf(ModInfo("sodium", "0.8.14", listOf(
                ModDependency("veil", listOf("(,4.3.3)"), RangeSyntax.MAVEN, mandatory = false, incompatible = true)))))),
        )
        val i = report.perUpdate.getValue("sodium").single()
        assertEquals("veil", i.modId)
        assertEquals("Sable", i.providerName)
        assertEquals("4.3.2", i.foundVersion)
        assertTrue(i.insideProvider)
    }

    @Test
    fun `trying another version, an older Sodium that works with Sable`() {
        val sable = PackMod("sable", "Sable", listOf(ModInfo("sable", "2.0.5", emptyList(), bundled = listOf(ModInfo("veil", "4.3.2", emptyList())))))
        fun sodium(v: String, breaksVeil: Boolean) = PackMod("sodium", "Sodium", listOf(ModInfo("sodium", v,
            if (breaksVeil) listOf(ModDependency("veil", listOf("[0,)"), RangeSyntax.MAVEN, mandatory = false, incompatible = true)) else emptyList())))
        val pack = listOf(sable, sodium("0.8.14-beta.3", breaksVeil = true))
        val older = CompatReport.tryVersion(pack, "sodium", sodium("0.8.14-beta.2", breaksVeil = false))
        assertTrue(older.fits)
        assertEquals(listOf("veil"), older.solves.map { it.modId })
        assertEquals("Sable", older.solves.single().providerName)
        val same = CompatReport.tryVersion(pack, "sodium", sodium("0.8.15", breaksVeil = true))
        assertFalse(same.fits)
        assertTrue(same.solves.isEmpty())
    }
}
