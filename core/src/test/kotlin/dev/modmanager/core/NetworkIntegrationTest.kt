package dev.modmanager.core

import dev.modmanager.core.catalog.HttpVersionCatalog
import dev.modmanager.core.catalog.LoaderKind
import dev.modmanager.core.config.AppConfig
import dev.modmanager.core.model.PackId
import dev.modmanager.core.pakku.PakkuBootstrap
import dev.modmanager.core.pakku.PakkuPackEditor
import dev.modmanager.core.pakku.PakkuPackRepository
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/** Talks to real APIs. Only runs with NETWORK_TESTS=1 so normal builds stay offline and deterministic. */
class NetworkIntegrationTest {
    private val enabled = System.getenv("NETWORK_TESTS") == "1"

    @Test
    fun `version catalog returns data`() = runBlocking {
        if (!enabled) return@runBlocking
        val catalog = HttpVersionCatalog()
        assertTrue(catalog.minecraftVersions().orFail().any { it.id == "1.21.1" && it.isRelease })
        for (loader in LoaderKind.entries) {
            val versions = catalog.loaderVersions(loader, "1.21.1").orFail()
            println("$loader: ${versions.take(3)}")
            assertTrue(versions.isNotEmpty(), "$loader")
        }
    }

    @Test
    fun `check and apply updates on demo pack`() = runBlocking {
        if (!enabled) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val dir = Fixtures.copyOf("demo")
        // Pretend Sodium is outdated so there is always at least one update to find.
        val lockPath = dir.resolve("pakku-lock.json")
        val lock = Files.readString(lockPath)
        Files.writeString(lockPath, Regex("\"sodium-fabric-[^\"]+\\.jar\"").replace(lock, "\"sodium-OLD.jar\""))
        val id = PackId.of(dir)
        val repo = PakkuPackRepository()
        val editor = PakkuPackEditor(repo)

        val updates = editor.checkUpdates(id) { println("warning: $it") }.orFail()
        updates.forEach { println("${it.name}: ${it.currentFile} -> ${it.newFile}") }
        assertTrue(updates.any { it.currentFile == "sodium-OLD.jar" }, "fake outdated Sodium detected")
        run {
            val applied = editor.applyUpdates(id, updates.map { it.projectId }.toSet()).orFail()
            assertTrue(applied > 0)
            val after = repo.loadDetails(id).orFail()
            updates.forEach { u -> assertTrue(after.projectById(u.projectId)!!.fileName == u.newFile, u.name) }
            assertTrue(editor.checkUpdates(id).orFail().isEmpty(), "second check finds nothing")
        }
    }
}
