package dev.visualpakku.core.configs

import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** A config file of the pack: where it is, its format, and the mod it belongs to (if one could be told). */
data class ConfigFile(val relPath: String, val path: Path, val format: ConfigFormat, val projectId: String?) {
    val fileName: String get() = path.name
}

/**
 * The pack's config files (config/ and defaultconfigs/), each matched to a mod by its name: the
 * file ("example-common.toml", "example/example-client.ini") against the mod's slugs, name and jar name, with
 * suffixes like -client / -common / -server stripped. The longest match wins.
 */
object ConfigCatalog {
    val folders = listOf("config", "defaultconfigs")

    /**
     * [modIds]: the mod ids each project's jar declares (bundled ones included), when known; config
     * files are named after those more often than after the slug.
     */
    fun list(packDir: Path, projects: List<ProjectEntry>, modIds: Map<String, Set<String>> = emptyMap()): List<ConfigFile> {
        val keys = projects.filter { it.kind == ProjectKind.MOD }
            .flatMap { p -> (keysOf(p) + modIds[p.id].orEmpty().map(::norm).filter { it.length >= 2 }).toSet().map { it to p.id } }
            .sortedByDescending { it.first.length }
        return folders.flatMap { folder ->
            val dir = packDir.resolve(folder)
            if (!Files.isDirectory(dir)) emptyList()
            else Files.walk(dir).use { s -> s.filter { it.isRegularFile() && !junk(it.name) }.toList() }.map { f ->
                val rel = packDir.relativize(f).invariantSeparatorsPathString
                ConfigFile(rel, f, ConfigFormat.of(f.name), matchProject(rel.substringAfter('/'), keys))
            }
        }.sortedBy { it.relPath.lowercase() }
    }

    /** The files that belong to [projectId]. */
    fun of(files: List<ConfigFile>, projectId: String) = files.filter { it.projectId == projectId }

    private fun junk(name: String) = name.startsWith('.') || name.endsWith(".bak") || name.endsWith(".old") || name.endsWith(".tmp") ||
        name.endsWith(".lock") || name.endsWith(".log")

    internal fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun keysOf(p: ProjectEntry): Set<String> = buildSet {
        p.slugs.values.forEach { add(norm(it)) }
        add(norm(p.name))
        // "example-forge-19.0.5.jar" → "example", "other-1.21.1-6.0.6.jar" → "other"
        p.fileName?.substringBefore(".jar")?.split('-', '_')?.firstOrNull()?.let { add(norm(it)) }
    }.filter { it.length >= 2 }.toSet()

    /** [path] inside config/ ("example-common.toml", "example/x.ini") → the project whose key it starts with. */
    internal fun matchProject(path: String, keys: List<Pair<String, String>>): String? {
        // the folder ("example/…") first, then the file's own name ("author/example-client.toml")
        val names = listOfNotNull(path.substringBefore('/').takeIf { '/' in path }, path.substringAfterLast('/').substringBeforeLast('.'))
        for (name in names) {
            val n = norm(name.replace(Regex("[-_.]?(client|common|server|startup|general|config|settings)(-\\d+)?$", RegexOption.IGNORE_CASE), ""))
            if (n.isEmpty()) continue
            (keys.firstOrNull { (k, _) -> n == k } ?: keys.firstOrNull { (k, _) -> k.length >= 3 && n.startsWith(k) })?.let { return it.second }
        }
        return null
    }

    /**
     * Copies a config only the instance has ([source], at [relPath] like "config/x.toml") into the
     * pack, and makes sure pakku.json lists its folder among the overrides so syncing carries it.
     */
    fun takeFromInstance(packDir: Path, relPath: String, source: Path) {
        val target = packDir.resolve(relPath)
        Files.createDirectories(target.parent)
        Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        ensureOverride(packDir, relPath.substringBefore('/'))
    }

    internal fun ensureOverride(packDir: Path, folder: String) {
        val f = packDir.resolve("pakku.json")
        if (!Files.exists(f)) return
        val json = kotlinx.serialization.json.Json { prettyPrint = true; prettyPrintIndent = "    " }
        val root = runCatching { json.parseToJsonElement(Files.readString(f)) as kotlinx.serialization.json.JsonObject }.getOrNull() ?: return
        val list = (root["overrides"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
        if (folder in list) return
        val updated = kotlinx.serialization.json.JsonObject(root + ("overrides" to kotlinx.serialization.json.JsonArray((list + folder).map { kotlinx.serialization.json.JsonPrimitive(it) })))
        Files.writeString(f, json.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), updated))
    }
}