package dev.visualpakku.core.base

import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.changes.ChangesetRunner
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.importing.BaseSource
import dev.visualpakku.core.importing.ImportRequest
import dev.visualpakku.core.importing.ModpackBrowser
import dev.visualpakku.core.importing.PakkuImporter
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A real modpack: import an older version, change the pack, take the next version. NETWORK_TESTS=1. */
class BaseUpdateIntegrationTest {
    private val enabled = System.getenv("NETWORK_TESTS") == "1"
    private val repo = PakkuPackRepository()

    @Test
    fun `import an older modpack version and take the newer one`(): Unit = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val browser = ModpackBrowser()
        val projectId = "1KVo5zza" // Fabulously Optimized
        val versions = browser.versions(Platform.MODRINTH, projectId).orFail().filter { it.releaseType == "release" && "1.21.1" in it.gameVersions }
        val (newer, older) = versions[0] to versions[2]
        println("BASE older=${older.versionNumber} newer=${newer.versionNumber}")

        val importer = PakkuImporter { false }
        val preview = importer.analyzeFile(browser.download(older).orFail()).orFail()
        val id = importer.import(ImportRequest(preview.token, Files.createTempDirectory("packs"), "fo", "FO", emptySet(),
            base = BaseSource(Platform.MODRINTH, projectId, "fabulously-optimized", "Fabulously Optimized", null, older.id, older.versionNumber))).orFail()
        val base = BaseStore.read(id.path)!!
        println("BASE recorded ${base.projects.size} projects, ${base.files.size} files")
        assertEquals(older.versionNumber, base.versionNumber)
        assertEquals(preview.recognized.size, base.projects.size)
        val details = repo.loadDetails(id).orFail()
        assertEquals(details.projects.count { !it.isLocal }, BaseStore.entriesFromBase(base, details.projects).count { id -> details.projects.first { it.id == id }.let { !it.isLocal } })

        // the user edits a file the modpack ships: it has to stay theirs
        val edited = base.files.keys.firstOrNull { it.startsWith("config/") }
        edited?.let { id.path.resolve(it).writeText("edited by me") }

        val updater = BaseUpdater(browser, repo, Files.createTempDirectory("cache")) { false }
        assertTrue(updater.newerVersions(base).orFail().any { it.id == newer.id })
        val update = updater.prepare(id, newer).orFail()
        println("BASE plan ${update.plan.items.size} items: " + update.plan.items.joinToString { "${it.kind}/${it.name}/${it.conflict}" })
        assertTrue(update.plan.items.isNotEmpty())
        edited?.let { e -> assertTrue(update.plan.items.none { it.key == "file:$e" && it.takenByDefault }, "the user's edit isn't overwritten by default") }

        val accepted = update.plan.defaultKeys
        val runner = ChangesetRunner(repo, PakkuPackEditor(repo), PakkuProjectInstaller(), base = updater)
        val staged = runner.stage(id, listOf(Change.UpdateBase("Fabulously Optimized", older.versionNumber, newer.versionNumber, newer.id,
            update.archive.toString(), accepted, updater.touchedFiles(accepted)))).orFail()
        println("BASE diff: ${staged.diff.projects.size} projects, ${staged.diff.files.size} files")
        runner.apply(staged.token).orFail()

        val after = BaseStore.read(id.path)!!
        assertEquals(newer.versionNumber, after.versionNumber)
        val again = updater.prepare(id, newer).orFail()
        assertTrue(again.plan.items.none { it.takenByDefault }, "after taking it, nothing from the modpack is left to take: ${again.plan.items}")
        edited?.let { assertEquals("edited by me", id.path.resolve(it).readText()) }

        // a pack made from the same version without a base, linked afterwards: unchanged, so it starts locked
        val plain = importer.analyzeFile(browser.download(older).orFail()).orFail()
        val plainId = importer.import(ImportRequest(plain.token, Files.createTempDirectory("packs"), "fo2", "FO", emptySet())).orFail()
        assertEquals(null, BaseStore.read(plainId.path))
        val linked = updater.link(plainId, BaseSource(Platform.MODRINTH, projectId, "fabulously-optimized", "Fabulously Optimized", null, older.id, older.versionNumber), older).orFail()
        val drift = BaseStore.drift(linked, repo.loadDetails(plainId).orFail())
        println("BASE linked: customized=${linked.customized} drift=$drift")
        assertTrue(drift.isEmpty, "the same version: nothing differs")
        assertEquals(false, linked.customized)
        Unit
    }
}
