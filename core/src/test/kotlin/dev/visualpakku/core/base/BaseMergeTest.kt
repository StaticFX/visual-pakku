package dev.visualpakku.core.base

import dev.visualpakku.core.base.BaseItem.Conflict
import dev.visualpakku.core.base.BaseItem.Kind
import dev.visualpakku.core.model.*
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BaseMergeTest {
    private val summary = PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf("1.21.1"), listOf(Loader("neoforge", "21.1.100")), setOf(Platform.MODRINTH))

    private fun bp(id: String, file: String) = BaseProject(id, mapOf("modrinth" to id), mapOf("modrinth" to file), "$id-$file.jar")
    private fun entry(id: String, file: String) = ProjectEntry(
        id = "pk-$id", name = id, slugs = mapOf(Platform.MODRINTH to id), kind = ProjectKind.MOD, side = Side.BOTH,
        platforms = setOf(Platform.MODRINTH), fileName = "$id-$file.jar", releaseType = "release", blockedOnCurseForge = false,
        dependencyIds = emptySet(), dependentIds = emptySet(), platformIds = mapOf(Platform.MODRINTH to id), fileIds = mapOf(Platform.MODRINTH to file),
    )
    private fun base(vararg p: BaseProject, files: Map<String, String> = emptyMap()) =
        BaseModpack("modrinth", "mp", null, "Pack", null, "v1", "1.0", listOf("1.21.1"), mapOf("neoforge" to "21.1.100"), p.toList(), files)
    private fun side(vararg p: BaseProject, files: Map<String, String> = emptyMap(), loaders: Map<String, String> = mapOf("neoforge" to "21.1.100")) =
        BaseSide("2.0", listOf("1.21.1"), loaders, p.toList(), files)
    private fun plan(old: BaseModpack, new: BaseSide, vararg pack: ProjectEntry, files: Map<String, String> = emptyMap()) =
        BaseMerge.plan(old, new, PackDetails(summary, pack.toList())) { files[it] }
    private fun BasePlan.one(key: String) = items.single { it.key == key }

    @Test fun `only the modpack changed - taken`() {
        val p = plan(base(bp("a", "1"), bp("gone", "1")), side(bp("a", "2"), bp("new", "1")), entry("a", "1"), entry("gone", "1"))
        assertEquals(Kind.UPDATE to null, p.one("project:modrinth:a").let { it.kind to it.conflict })
        assertEquals(Kind.ADD to null, p.one("project:modrinth:new").let { it.kind to it.conflict })
        assertEquals(Kind.REMOVE to null, p.one("project:modrinth:gone").let { it.kind to it.conflict })
        assertEquals(setOf("project:modrinth:a", "project:modrinth:new", "project:modrinth:gone"), p.defaultKeys)
    }

    @Test fun `unchanged by the modpack - nothing, whatever the user did`() {
        val p = plan(base(bp("a", "1"), bp("b", "1"), bp("c", "1")), side(bp("a", "1"), bp("b", "1"), bp("c", "1")),
            entry("a", "1"), entry("b", "5"), entry("mine", "1"))
        assertTrue(p.items.isEmpty())
    }

    @Test fun `the user changed the version - conflict, kept by default`() {
        val p = plan(base(bp("a", "1"), bp("gone", "1")), side(bp("a", "2")), entry("a", "9"), entry("gone", "9"))
        assertEquals(Conflict.YOU_CHANGED_VERSION, p.one("project:modrinth:a").conflict)
        assertEquals(Conflict.YOU_CHANGED_VERSION, p.one("project:modrinth:gone").conflict)
        assertTrue(p.defaultKeys.isEmpty())
    }

    @Test fun `the user removed a mod the modpack updated - not added back by default`() {
        val p = plan(base(bp("a", "1")), side(bp("a", "2")))
        assertEquals(Kind.ADD to Conflict.YOU_REMOVED, p.one("project:modrinth:a").let { it.kind to it.conflict })
        assertTrue(p.defaultKeys.isEmpty())
    }

    @Test fun `the modpack adds a mod the user already has`() {
        assertTrue(plan(base(), side(bp("a", "2")), entry("a", "2")).items.isEmpty())
        assertEquals(Conflict.YOU_HAVE_IT, plan(base(), side(bp("a", "2")), entry("a", "1")).one("project:modrinth:a").conflict)
    }

    @Test fun `the user already updated to the modpack's new version`() {
        assertTrue(plan(base(bp("a", "1")), side(bp("a", "2")), entry("a", "2")).items.isEmpty())
    }

    @Test fun `files`() {
        val old = base(files = mapOf("config/same.toml" to "o", "config/edited.toml" to "o", "config/both.toml" to "o", "config/drop.toml" to "o", "config/deleted.toml" to "o"))
        val new = side(files = mapOf("config/same.toml" to "o", "config/edited.toml" to "n", "config/both.toml" to "n", "config/deleted.toml" to "n", "config/new.toml" to "n"))
        val p = plan(old, new, files = mapOf("config/same.toml" to "o", "config/edited.toml" to "o", "config/both.toml" to "mine", "config/drop.toml" to "o"))
        assertEquals(Kind.FILE_CHANGE to null, p.one("file:config/edited.toml").let { it.kind to it.conflict })
        assertEquals(Kind.FILE_CHANGE to Conflict.YOU_EDITED, p.one("file:config/both.toml").let { it.kind to it.conflict })
        assertEquals(Kind.FILE_REMOVE to null, p.one("file:config/drop.toml").let { it.kind to it.conflict })
        assertEquals(Kind.FILE_ADD to Conflict.YOU_REMOVED, p.one("file:config/deleted.toml").let { it.kind to it.conflict })
        assertEquals(Kind.FILE_ADD to null, p.one("file:config/new.toml").let { it.kind to it.conflict })
        assertTrue(p.items.none { it.key == "file:config/same.toml" })
    }

    @Test fun `loader version`() {
        assertEquals(null, plan(base(), side(loaders = mapOf("neoforge" to "21.1.200"))).one("loader:neoforge").conflict)
        val mine = BaseMerge.plan(base(), side(loaders = mapOf("neoforge" to "21.1.200")),
            PackDetails(summary.copy(loaders = listOf(Loader("neoforge", "21.1.150"))), emptyList())) { null }
        assertEquals(Conflict.YOU_CHANGED_SETTING, mine.one("loader:neoforge").conflict)
    }
}

class BaseDriftTest {
    private val summary = PackSummary(PackId(Path.of("/p").toString()), "P", "1", listOf("1.21.1"), listOf(Loader("neoforge", "21.1.100")), setOf(Platform.MODRINTH))
    private fun bp(id: String, file: String) = BaseProject(id, mapOf("modrinth" to id), mapOf("modrinth" to file))
    private fun entry(id: String, file: String) = ProjectEntry(
        id = "pk-$id", name = id, slugs = mapOf(Platform.MODRINTH to id), kind = ProjectKind.MOD, side = Side.BOTH,
        platforms = setOf(Platform.MODRINTH), fileName = "$id.jar", releaseType = "release", blockedOnCurseForge = false,
        dependencyIds = emptySet(), dependentIds = emptySet(), platformIds = mapOf(Platform.MODRINTH to id), fileIds = mapOf(Platform.MODRINTH to file),
    )
    private val base = BaseModpack("modrinth", "mp", null, "Pack", null, "v1", "1.0", listOf("1.21.1"), mapOf("neoforge" to "21.1.100"),
        listOf(bp("a", "1"), bp("b", "1")), mapOf("config/x.toml" to "h"))

    @Test fun `as imported - unmodified`() {
        assertTrue(BaseDrift.of(base, PackDetails(summary, listOf(entry("a", "1"), entry("b", "1")))) { "h" }.isEmpty)
    }

    @Test fun `every kind of change counts`() {
        val d = BaseDrift.of(base, PackDetails(summary.copy(loaders = listOf(Loader("neoforge", "21.1.200"))), listOf(entry("a", "2"), entry("mine", "1")))) { null }
        assertEquals(listOf("mine"), d.added)
        assertEquals(listOf("b"), d.removed)
        assertEquals(listOf("a"), d.changed)
        assertEquals(listOf("config/x.toml"), d.files)
        assertEquals(1, d.settings.size)
        assertEquals(5, d.count)
    }
}
