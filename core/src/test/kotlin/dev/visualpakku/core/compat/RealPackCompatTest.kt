package dev.visualpakku.core.compat

import dev.visualpakku.core.Outcome
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import kotlin.test.Test

/** Manual: COMPAT_PACK=<copy of a pack> COMPAT_GAME=<instance dir> COMPAT_CACHE=<dir>. */
class RealPackCompatTest {
    @Test
    fun `real pack`() = runBlocking {
        val pack = System.getenv("COMPAT_PACK") ?: return@runBlocking
        val id = dev.visualpakku.core.model.PackId.of(Path.of(pack))
        val updates = (dev.visualpakku.core.pakku.PakkuPackEditor(dev.visualpakku.core.pakku.PakkuPackRepository()).checkUpdates(id) { } as Outcome.Ok).value
        println("updates: ${updates.size}, with url: ${updates.count { it.newFileUrl != null }}")
        val t = System.currentTimeMillis()
        val r = (PackCompat(Path.of(System.getenv("COMPAT_CACHE"))).report(Path.of(pack), System.getenv("COMPAT_GAME")?.let(Path::of), updates) as Outcome.Ok).value
        println("read ${r.current.size} pack jars, ${r.updated.size} update jars in ${System.currentTimeMillis() - t} ms; versions known: ${r.current.count { it.version != null }}")
        r.perUpdate.forEach { (u, issues) -> issues.forEach { println("UPDATE $u -> ${it.kind} ${it.dependentName} ${it.dependentVersion} needs ${it.modId} ${it.range}, found ${it.providerName} ${it.foundVersion}; fix: ${it.fixedByAlsoUpdating}") } }
        println("all: ${r.check(r.updated.keys).size} issues; safe: ${r.safeSubset(r.updated.keys).size} of ${r.updated.size}")
        println("baseline problems: " + CompatReport.problems(r.current).joinToString("\n  ") { "${it.kind} ${it.dependentName} needs ${it.modId} ${it.range} found ${it.foundVersion}" })
    }
}
