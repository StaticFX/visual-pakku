package dev.visualpakku.core.issues

import dev.visualpakku.core.model.*
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PackIssuesTest {
    private val summary = PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf("1.21.1"), listOf(Loader("fabric", "0.16")), setOf(Platform.MODRINTH))

    private fun mod(
        id: String, name: String = id, slug: String = id.lowercase(), file: String = "$slug-1.0.jar", sha: String? = "sha-$id",
        loaders: List<String> = listOf("fabric"), mc: List<String> = listOf("1.21.1"), side: Side? = Side.BOTH,
        local: Boolean = false, blocked: Boolean = false, platforms: Set<Platform> = setOf(Platform.MODRINTH),
    ) = ProjectEntry(
        id = id, name = name, slugs = if (local) emptyMap() else platforms.associateWith { slug }, kind = ProjectKind.MOD, side = side,
        platforms = if (local) emptySet() else platforms, fileName = file, releaseType = "release", blockedOnCurseForge = blocked,
        dependencyIds = emptySet(), dependentIds = emptySet(), localFile = if (local) LocalFile(".pakku/overrides/mods/$file", 1) else null,
        fileLoaders = if (local) emptyList() else loaders, fileMcVersions = if (local) emptyList() else mc, fileSha1 = sha,
    )

    private fun analyze(vararg p: ProjectEntry, graph: DependencyGraph? = null) = PackIssues.analyze(PackDetails(summary, p.toList()), graph)

    @Test
    fun `healthy pack has no issues`() {
        assertTrue(analyze(mod("a"), mod("b")).isEmpty())
    }

    @Test
    fun `duplicates by hash, file name and local copy`() {
        val byHash = analyze(mod("a", sha = "x"), mod("b", sha = "x"))
        assertEquals(IssueKind.DUPLICATE to IssueSeverity.ERROR, byHash.single().let { it.kind to it.severity })

        val localSodium = mod("local:x", name = "sodium-fabric-0.5", file = "sodium-fabric-0.5.jar", sha = "other", local = true)
            .let { it.copy(localFile = it.localFile!!.copy(modIds = setOf("sodium"))) }
        val issue = analyze(mod("sodium", name = "Sodium"), localSodium).single()
        assertEquals(IssueKind.DUPLICATE, issue.kind)
        assertEquals("local:x", (issue.fixes.first() as IssueFix.Remove).entryId, "first fix removes the local copy")

        // a Create addon shipped as a local jar is NOT Create, even though its file name starts with "create-"
        val addon = mod("local:y", name = "create-high-skies-0.4.2", file = "create-high-skies-0.4.2.jar", sha = "y", local = true)
            .let { it.copy(localFile = it.localFile!!.copy(modIds = setOf("createhighskies"))) }
        assertTrue(analyze(mod("create", name = "Create"), addon).isEmpty())
    }

    @Test
    fun `two local files with the same mod`() {
        fun local(id: String, file: String, modId: String) = mod(id, name = file, file = file, sha = "sha-$id", local = true)
            .let { it.copy(localFile = it.localFile!!.copy(modIds = setOf(modId))) }
        val twoLocal = analyze(local("local:a", "xaeros-minimap-24.0.jar", "xaerominimap"), local("local:b", "Xaeros_Minimap_25.1.jar", "xaerominimap")).single()
        assertEquals(IssueKind.DUPLICATE to IssueSeverity.ERROR, twoLocal.kind to twoLocal.severity)

        // platform projects with different slugs are different mods, even when the file names look alike
        assertTrue(analyze(mod("a", name = "Create: Blocks & Bogies", file = "create_bb-1.0.8-1.21.1.jar"),
            mod("b", name = "Create: Broken Bad ReBroken", file = "createbb-1.1.3.jar")).isEmpty())

        // different mods that only start alike are fine
        assertTrue(analyze(mod("a", file = "create-6.0.jar"), mod("b", file = "createaddition-1.2.jar")).isEmpty())
    }

    @Test
    fun `wrong loader and mc version`() {
        val issues = analyze(mod("a", loaders = listOf("neoforge")), mod("b", mc = listOf("1.20.1")))
        assertEquals(setOf(IssueKind.WRONG_LOADER, IssueKind.WRONG_MC_VERSION), issues.map { it.kind }.toSet())
        assertEquals(IssueSeverity.ERROR, issues.first().severity, "errors sort first")
    }

    @Test
    fun `missing dependencies and conflicts from the graph`() {
        val missing = DependencyEdge(DependencyType.REQUIRED, "Fabric API", "P7dR8mSH", Platform.MODRINTH, "fabric-api", null, null)
        val conflict = DependencyEdge(DependencyType.INCOMPATIBLE, "B", "bbb", Platform.MODRINTH, "b", null, "b")
        val graph = DependencyGraph(mapOf("a" to listOf(missing, conflict), "c" to listOf(missing)))
        val issues = analyze(mod("a"), mod("b"), mod("c"), graph = graph)
        val dep = issues.single { it.kind == IssueKind.MISSING_DEPENDENCY }
        assertTrue("a" in dep.detail && "c" in dep.detail, "lists every project that needs it once: ${dep.detail}")
        assertTrue(dep.fixes.first() is IssueFix.AddDependency)
        assertTrue(dep.fixes.any { it is IssueFix.ViewProject })
        assertEquals(listOf("a", "b"), issues.single { it.kind == IssueKind.INCOMPATIBLE }.entryIds)
    }

    @Test
    fun `manual downloads and unknown sides`() {
        val issues = analyze(mod("cf", blocked = true, platforms = setOf(Platform.CURSEFORGE)), mod("u", side = null))
        assertEquals(listOf(IssueKind.MANUAL_DOWNLOAD, IssueKind.UNKNOWN_SIDE), issues.map { it.kind })
    }

    @Test
    fun `mod ids are read from fabric and neoforge jars`() {
        val dir = java.nio.file.Files.createTempDirectory("jars")
        fun jar(name: String, entry: String, content: String) = dir.resolve(name).also { p ->
            java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(p)).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry(entry)); z.write(content.toByteArray()); z.closeEntry()
            }
        }
        assertEquals(setOf("sodium"), dev.visualpakku.core.local.JarModIds.read(jar("a.jar", "fabric.mod.json", """{"id":"sodium","version":"1"}""")))
        assertEquals(setOf("create", "flywheel"), dev.visualpakku.core.local.JarModIds.read(
            jar("b.jar", "META-INF/neoforge.mods.toml", "[[mods]]\nmodId=\"create\"\n[[mods]]\n  modId = \"flywheel\"\n")))
        assertEquals(emptySet(), dev.visualpakku.core.local.JarModIds.read(jar("c.jar", "readme.txt", "x")))
    }

    @Test
    fun `dependency blocks in mods toml are not mod ids`() {
        val toml = """
            modLoader="javafml"
            [[mods]]
            modId="createhighskies"
            [[dependencies.createhighskies]]
                modId="create"
                type="required"
            [[dependencies.createhighskies]]
                modId = "sable"
        """.trimIndent()
        assertEquals(setOf("createhighskies"), dev.visualpakku.core.local.JarModIds.tomlModIds(toml))
    }

    private fun edge(to: String, type: DependencyType = DependencyType.REQUIRED) =
        DependencyEdge(type, to.uppercase(), "id-$to", Platform.MODRINTH, to, null, to)

    @Test
    fun `side mismatch when a dependency is not where its dependent runs`() {
        val graph = DependencyGraph(mapOf("create" to listOf(edge("lib")), "hud" to listOf(edge("srv"))))
        val issues = analyze(
            mod("create", side = Side.BOTH), mod("lib", side = Side.CLIENT),
            mod("hud", side = Side.CLIENT), mod("srv", side = Side.SERVER),
            graph = graph,
        ).filter { it.kind == IssueKind.SIDE_MISMATCH }
        assertEquals(setOf(listOf("lib", "create"), listOf("srv", "hud")), issues.map { it.entryIds }.toSet())
        assertTrue(issues.all { it.severity == IssueSeverity.WARNING })
        val fix = issues.first { it.entryIds == listOf("lib", "create") }.fixes.first() as IssueFix.SetSide
        assertEquals("lib" to Side.BOTH, fix.entryId to fix.side)
        // optional deps and matching sides are fine
        assertTrue(analyze(mod("a", side = Side.CLIENT), mod("b", side = Side.CLIENT),
            graph = DependencyGraph(mapOf("a" to listOf(edge("b"))))).none { it.kind == IssueKind.SIDE_MISMATCH })
    }

    @Test
    fun `one side issue per dependency, listing all dependents`() {
        val graph = DependencyGraph(mapOf("a" to listOf(edge("lib")), "b" to listOf(edge("lib")), "c" to listOf(edge("lib"))))
        val issues = analyze(mod("a"), mod("b"), mod("c"), mod("lib", side = Side.CLIENT), graph = graph)
            .filter { it.kind == IssueKind.SIDE_MISMATCH }
        assertEquals(1, issues.size)
        assertEquals(listOf("lib", "a", "b", "c"), issues.single().entryIds)
        assertEquals(1, issues.single().fixes.size, "with several dependents only 'set lib to both' makes sense")
    }

    @Test
    fun `pending changes report the problems they would introduce`() {
        val details = PackDetails(summary, listOf(mod("create", side = Side.BOTH), mod("lib", side = Side.BOTH)))
        val graph = DependencyGraph(mapOf("create" to listOf(edge("lib"))))
        assertTrue(PackIssues.analyze(details, graph).isEmpty())

        val moved = PendingPreview.delta(details, graph, sides = mapOf("lib" to Side.CLIENT), removed = emptySet())
        assertEquals(listOf(IssueKind.SIDE_MISMATCH), moved.introduced.map { it.kind })
        assertTrue(!moved.introducesErrors && moved.introduced.isNotEmpty())

        val removedLib = PendingPreview.delta(details, graph, sides = emptyMap(), removed = setOf("lib"))
        assertEquals(listOf(IssueKind.MISSING_DEPENDENCY), removedLib.introduced.map { it.kind })
        assertTrue(removedLib.introducesErrors)

        // undoing a problem shows up as resolved
        val broken = DependencyGraph(mapOf("create" to listOf(edge("lib"))))
        val details2 = PackDetails(summary, listOf(mod("create", side = Side.BOTH), mod("lib", side = Side.CLIENT)))
        val fixed = PendingPreview.delta(details2, broken, sides = mapOf("lib" to Side.BOTH), removed = emptySet())
        assertEquals(listOf(IssueKind.SIDE_MISMATCH), fixed.resolved.map { it.kind })
        assertTrue(fixed.introduced.isEmpty())
    }

    private fun jar(id: String, vararg needs: String) = dev.visualpakku.core.compat.PackMod(id, id.uppercase(), listOf(
        dev.visualpakku.core.compat.ModInfo(id, "1.0", needs.map { dev.visualpakku.core.compat.ModDependency(it, listOf("*"), dev.visualpakku.core.compat.RangeSyntax.MAVEN, mandatory = true) })))

    @Test
    fun `a mod file that needs a mod the platforms don't list`() {
        // sodiumoptionsapi's Modrinth page lists only Sodium, its jar also needs reeses_sodium_options
        val details = PackDetails(summary, listOf(mod("sodium"), mod("sodiumoptionsapi")))
        val issues = PackIssues.fromJars(details, listOf(jar("sodium"), jar("sodiumoptionsapi", "sodium", "reeses_sodium_options")), null)
        val i = issues.single()
        assertEquals(IssueKind.MISSING_DEPENDENCY, i.kind)
        assertEquals(IssueSeverity.ERROR, i.severity)
        assertEquals("reeses_sodium_options is missing", i.title)
        assertEquals(listOf("sodiumoptionsapi"), i.entryIds)
        assertEquals("reeses sodium options", (i.fixes.first() as IssueFix.Search).query)
        assertEquals(IssueFix.Remove("sodiumoptionsapi", "Remove sodiumoptionsapi", "Nothing else in the pack needs it."), i.fixes[1])
        // nothing missing: nothing reported
        assertTrue(PackIssues.fromJars(details, listOf(jar("sodium"), jar("sodiumoptionsapi", "sodium")), null).isEmpty())
        // already reported from the platform's dependency list: not twice
        val graph = DependencyGraph(mapOf("sodiumoptionsapi" to listOf(edge("reeses_sodium_options").copy(installedEntryId = null))))
        assertTrue(PackIssues.fromJars(details, listOf(jar("sodium"), jar("sodiumoptionsapi", "reeses_sodium_options")), graph).isEmpty())
    }

    private fun versioned(id: String, version: String, vararg needs: Pair<String, String>, incompatible: Boolean = false) = dev.visualpakku.core.compat.PackMod(id, id.uppercase(), listOf(
        dev.visualpakku.core.compat.ModInfo(id, version, needs.map { (m, r) -> dev.visualpakku.core.compat.ModDependency(m, listOf(r), dev.visualpakku.core.compat.RangeSyntax.MAVEN, mandatory = !incompatible, incompatible = incompatible) })))

    @Test
    fun `wrong version and can't-run-together come with fixes`() {
        val details = PackDetails(summary, listOf(mod("sodium"), mod("reeses"), mod("soapi")))
        val mods = listOf(versioned("sodium", "0.8.13"), versioned("reeses", "2.0", "sodium" to "[0.8.14]"), versioned("soapi", "1.0"),
            versioned("reeses2", "2.0", "soapi" to "[0,)", incompatible = true).copy(projectId = "reeses"))
        val issues = PackIssues.fromJars(details, mods, null, updated = mapOf("sodium" to versioned("sodium", "0.8.14")))
        val wrong = issues.single { it.kind == IssueKind.MISSING_DEPENDENCY }
        assertEquals("It needs sodium version 0.8.14 exactly. The pack has 0.8.13. The game won't start like this.", wrong.detail)
        // the fixes in order; each that changes the pack also says why (checked apart from the wording)
        assertEquals(listOf(IssueFix.Update("sodium", "Update sodium"), IssueFix.ChooseVersion("reeses", "Change reeses version"),
            IssueFix.ChooseVersion("sodium", "Change sodium version"), IssueFix.Remove("reeses", "Remove reeses")),
            wrong.fixes.map { f -> when (f) { is IssueFix.Update -> f.copy(why = null); is IssueFix.Remove -> f.copy(why = null); else -> f } })
        assertTrue(wrong.fixes.filter { it is IssueFix.Update || it is IssueFix.Remove }.all { it.why != null })
        val clash = issues.single { it.kind == IssueKind.INCOMPATIBLE }
        assertEquals(listOf("Change reeses version", "Change soapi version", "Remove soapi", "Remove reeses"), clash.fixes.map { it.label })
        // an update that doesn't help isn't offered
        val noHelp = PackIssues.fromJars(details, mods, null, updated = mapOf("sodium" to versioned("sodium", "0.8.15")))
        assertTrue(noHelp.single { it.kind == IssueKind.MISSING_DEPENDENCY }.fixes.none { it is IssueFix.Update })
    }
}
