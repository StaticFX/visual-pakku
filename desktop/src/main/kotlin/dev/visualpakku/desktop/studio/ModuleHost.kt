package dev.visualpakku.desktop.studio

import dev.visualpakku.core.compat.VersionRanges
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.studio.StudioCatalog
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.studio.api.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Why a module can't be used in a project yet. */
sealed interface ModuleLock {
    val text: String
    data class MissingMod(val options: List<ModRequirement>) : ModuleLock {
        override val text get() = if (options.size == 1) tr("Needs ${options[0].name}", "Braucht ${options[0].name}")
            else tr("Needs one of: ${options.joinToString { it.name }}", "Braucht eins von: ${options.joinToString { it.name }}")
    }
    data class WrongLoader(val allowed: Set<String>) : ModuleLock {
        override val text get() = tr("Only for ${allowed.joinToString()}", "Nur für ${allowed.joinToString()}")
    }
    data class WrongMinecraft(val range: String) : ModuleLock {
        override val text get() = tr("Only for Minecraft $range", "Nur für Minecraft $range")
    }
    data class NeedsModule(val id: String, val name: String) : ModuleLock {
        override val text get() = tr("Needs the $name module", "Braucht das Modul $name")
    }
    data class IncompatibleApi(val apiVersion: String) : ModuleLock {
        override val text get() = tr("Made for a newer Visual Pakku (API $apiVersion)", "Für ein neueres Visual Pakku gemacht (API $apiVersion)")
    }
}

/** A module in a project: whether it's turned on there, and whether it can run. */
data class ModuleEntry(val module: StudioModule, val enabled: Boolean, val locks: List<ModuleLock>, val builtIn: Boolean) {
    val id: String get() = module.descriptor.id
    val ready: Boolean get() = enabled && locks.isEmpty()
}

object ModuleRules {
    /** API_VERSION "1.0": same major, minor at most the host's. */
    fun apiCompatible(apiVersion: String): Boolean {
        val (hm, hn) = API_VERSION.split('.').map { it.toInt() }
        val parts = apiVersion.split('.').mapNotNull { it.toIntOrNull() }
        return parts.getOrNull(0) == hm && (parts.getOrNull(1) ?: 0) <= hn
    }

    /** "[1.20.1,1.21.2)", "(,1.21]", "1.20.1" (exactly) → whether [version] is in it. */
    fun inRange(version: String, range: String): Boolean {
        val r = range.trim()
        if (r.isEmpty()) return true
        if (r[0] !in "[(") return VersionRanges.compare(version, r) == 0
        val lowIncl = r[0] == '['; val highIncl = r.last() == ']'
        val bounds = r.substring(1, r.length - 1).split(',').map { it.trim() }
        val low = bounds[0]; val high = bounds.getOrElse(1) { bounds[0] }
        if (low.isNotEmpty()) { val c = VersionRanges.compare(version, low); if (c < 0 || (c == 0 && !lowIncl)) return false }
        if (high.isNotEmpty()) { val c = VersionRanges.compare(version, high); if (c > 0 || (c == 0 && !highIncl)) return false }
        return true
    }

    fun core(r: ModRequirement) = dev.visualpakku.core.studio.ModRequirement(r.name, r.modIds, r.modrinth, r.curseforge, r.loaders)

    /** Every module with its locks in [pack]; [enabled] the project's turned-on module ids. */
    fun entries(modules: List<StudioModule>, builtIns: Set<String>, pack: PackDetails, jarModIds: Map<String, Set<String>>, enabled: Set<String>): List<ModuleEntry> {
        val byId = modules.associateBy { it.descriptor.id }
        val loader = pack.summary.loaders.firstOrNull()?.name?.lowercase()
        val mc = pack.summary.mcVersions.firstOrNull()
        return modules.map { m ->
            val d = m.descriptor
            val r = d.requires
            val locks = buildList {
                if (!apiCompatible(d.apiVersion)) add(ModuleLock.IncompatibleApi(d.apiVersion))
                if (r.loaders.isNotEmpty() && loader != null && loader !in r.loaders) add(ModuleLock.WrongLoader(r.loaders))
                if (r.minecraft != null && mc != null && !inRange(mc, r.minecraft!!)) add(ModuleLock.WrongMinecraft(r.minecraft!!))
                if (r.mods.isNotEmpty() && r.mods.none { StudioCatalog.matches(core(it), pack.projects, jarModIds).isNotEmpty() }) {
                    val fitting = r.mods.filter { it.loaders.isEmpty() || loader == null || loader in it.loaders }
                    add(ModuleLock.MissingMod(fitting.ifEmpty { r.mods }))
                }
                r.modules.filter { it !in enabled }.forEach { add(ModuleLock.NeedsModule(it, byId[it]?.descriptor?.name ?: it)) }
            }
            ModuleEntry(m, d.id in enabled, locks, d.id in builtIns)
        }
    }

    /** Ready modules in an order where each comes after the modules it needs (their services exist first). */
    fun startOrder(entries: List<ModuleEntry>): List<ModuleEntry> {
        val ready = entries.filter { it.ready }.associateBy { it.id }
        val out = linkedMapOf<String, ModuleEntry>()
        fun visit(e: ModuleEntry, path: Set<String>) {
            if (e.id in out || e.id in path) return
            e.module.descriptor.requires.modules.mapNotNull { ready[it] }.forEach { visit(it, path + e.id) }
            out[e.id] = e
        }
        ready.values.forEach { visit(it, emptySet()) }
        return out.values.toList()
    }
}

/** A project's Studio settings, kept in the pack (shared with everyone working on it). */
@Serializable
data class StudioProjectFile(val modules: List<String>? = null) {
    companion object {
        const val PATH = "visualpakku/studio.json"
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = false }
        fun read(packDir: Path): StudioProjectFile = packDir.resolve(PATH).takeIf { it.exists() }
            ?.let { runCatching { json.decodeFromString(serializer(), it.readText()) }.getOrNull() } ?: StudioProjectFile()
        fun write(packDir: Path, f: StudioProjectFile) {
            val p = packDir.resolve(PATH); Files.createDirectories(p.parent); p.writeText(json.encodeToString(serializer(), f) + "\n")
        }
    }
}

/**
 * The modules running on one open project: created in dependency order (so services exist before
 * the modules that use them), each with its own scope; all disposed when the project is closed.
 */
class ModuleSession {
    private val instances = linkedMapOf<String, ModuleInstance>()
    private val scopes = mutableMapOf<String, CoroutineScope>()
    val services = object : ServiceRegistry {
        private val map = mutableMapOf<String, Any>()
        override fun <T : Any> provide(key: ServiceKey<T>, impl: T) { map[key.id] = impl }
        @Suppress("UNCHECKED_CAST") override fun <T : Any> get(key: ServiceKey<T>): T? = map[key.id] as T?
    }

    fun scopeFor(id: String): CoroutineScope = scopes.getOrPut(id) { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    /** Starts every ready module not running yet, in dependency order; stops those that aren't ready anymore. */
    fun sync(entries: List<ModuleEntry>, context: (ModuleEntry) -> ModuleContext) {
        val readyIds = entries.filter { it.ready }.map { it.id }.toSet()
        (instances.keys - readyIds).toList().forEach(::stop)
        for (e in ModuleRules.startOrder(entries)) if (e.id !in instances) {
            instances[e.id] = withModuleLoader(e.module) { e.module.create(context(e)) }
        }
    }

    fun instance(id: String): ModuleInstance? = instances[id]
    val running: Collection<ModuleInstance> get() = instances.values

    private fun stop(id: String) {
        instances.remove(id)?.let { runCatching { it.dispose() } }
        scopes.remove(id)?.cancel()
    }

    fun dispose() { instances.keys.toList().forEach(::stop) }

    /** Runs [block] with the module's class loader as the thread's context loader (some libraries look things up through it). */
    private fun <T> withModuleLoader(m: StudioModule, block: () -> T): T {
        val t = Thread.currentThread(); val old = t.contextClassLoader
        t.contextClassLoader = m.javaClass.classLoader
        try { return block() } finally { t.contextClassLoader = old }
    }
}
