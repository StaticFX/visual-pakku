package dev.visualpakku.core.compat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.nio.file.Path
import java.util.jar.Manifest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** How a dependency's version requirement is written: Forge/NeoForge use Maven ranges, Fabric/Quilt semver predicates. */
enum class RangeSyntax { MAVEN, FABRIC }

/** "This mod needs [modId] in [range]" (or must not have it, when [incompatible]). */
@kotlinx.serialization.Serializable
data class ModDependency(
    val modId: String,
    /** Null or blank: any version. Fabric: alternatives (any of them may match). */
    val ranges: List<String>,
    val syntax: RangeSyntax,
    val mandatory: Boolean,
    val incompatible: Boolean = false,
)

/** One mod declared in a jar: its id, its own version, what it needs. */
@kotlinx.serialization.Serializable
data class ModInfo(
    val id: String,
    /** Null when the jar doesn't say (or only a placeholder we couldn't resolve). */
    val version: String?,
    val dependencies: List<ModDependency>,
    /** Other ids this mod also counts as (Fabric `provides`). */
    val provides: Set<String> = emptySet(),
    /** Mods bundled inside this jar (jar-in-jar); they count as present. */
    val bundled: List<ModInfo> = emptyList(),
)

/**
 * Reads what a mod jar declares about itself and its dependencies, straight from its metadata
 * (fabric.mod.json, quilt.mod.json, META-INF/(neoforge.)mods.toml). Platforms often leave out
 * dependencies or their versions; the jar is what the loader actually checks at startup.
 */
object ModMetadata {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Ids the loader provides itself: never a mod in the pack. */
    val PLATFORM_IDS = setOf("minecraft", "java", "forge", "neoforge", "fabricloader", "fabric-loader", "quilt_loader", "javafml", "lowcodefml", "mixinextras")

    fun read(jar: Path): List<ModInfo> = runCatching { ZipFile(jar.toFile()).use { zip ->
        val entries = zip.entries().asSequence().map { it.name }.toList()
        read({ name -> zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes() } } }, entries, depth = 0)
    } }.getOrDefault(emptyList())

    private fun readBytes(bytes: ByteArray, depth: Int): List<ModInfo> = runCatching {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (!e.isDirectory && (e.name.endsWith(".json") || e.name.endsWith(".toml") || e.name.endsWith(".MF") || e.name.endsWith(".jar")))
                    files[e.name] = zin.readBytes()
            }
        }
        read({ files[it] }, files.keys.toList(), depth)
    }.getOrDefault(emptyList())

    private fun read(bytes: (String) -> ByteArray?, entries: List<String>, depth: Int): List<ModInfo> {
        fun text(name: String) = bytes(name)?.decodeToString()
        val manifestVersion = bytes("META-INF/MANIFEST.MF")?.let { b ->
            runCatching { Manifest(ByteArrayInputStream(b)).mainAttributes.getValue("Implementation-Version") }.getOrNull()
        }
        val bundled = if (depth >= 2) emptyList() else entries
            .filter { it.endsWith(".jar") && (it.startsWith("META-INF/jars/") || it.startsWith("META-INF/jarjar/") || it.startsWith("META-INF/jarjar")) }
            .flatMap { name -> bytes(name)?.let { readBytes(it, depth + 1) }.orEmpty() }
        val mods = buildList {
            text("fabric.mod.json")?.let { addAll(fabric(it)) }
            text("quilt.mod.json")?.let { addAll(quilt(it)) }
            listOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml").firstNotNullOfOrNull { text(it) }?.let { addAll(toml(it, manifestVersion)) }
        }.distinctBy { it.id }
        if (mods.isEmpty()) return bundled // a library jar: what's inside still counts
        // bundled mods hang off the first mod of the jar
        return listOf(mods.first().copy(bundled = bundled)) + mods.drop(1)
    }

    // -- Fabric --

    internal fun fabric(text: String): List<ModInfo> = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val id = o["id"]?.jsonPrimitive?.content ?: return emptyList()
        fun deps(key: String, mandatory: Boolean, incompatible: Boolean = false) = (o[key] as? JsonObject)?.map { (dep, v) ->
            val ranges = when (v) {
                is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content }
                is JsonPrimitive -> listOf(v.content)
                else -> listOf("*")
            }
            ModDependency(dep, ranges, RangeSyntax.FABRIC, mandatory, incompatible)
        }.orEmpty()
        listOf(ModInfo(
            id = id,
            version = o["version"]?.jsonPrimitive?.content?.takeUnless { it.contains("\${") },
            dependencies = deps("depends", true) + deps("breaks", false, incompatible = true),
            provides = (o["provides"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }?.toSet().orEmpty(),
        ))
    }.getOrDefault(emptyList())

    // -- Quilt --

    internal fun quilt(text: String): List<ModInfo> = runCatching {
        val q = json.parseToJsonElement(text).jsonObject["quilt_loader"]?.jsonObject ?: return emptyList()
        val id = q["id"]?.jsonPrimitive?.content ?: return emptyList()
        val deps = (q["depends"] as? JsonArray)?.mapNotNull { d ->
            when (d) {
                is JsonPrimitive -> ModDependency(d.content.substringAfter(':'), listOf("*"), RangeSyntax.FABRIC, true)
                is JsonObject -> {
                    val depId = d["id"]?.jsonPrimitive?.content?.substringAfter(':') ?: return@mapNotNull null
                    val versions = when (val v = d["versions"]) {
                        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content }
                        is JsonPrimitive -> listOf(v.content)
                        else -> listOf("*")
                    }
                    val optional = d["optional"]?.jsonPrimitive?.content == "true"
                    ModDependency(depId, versions, RangeSyntax.FABRIC, !optional)
                }
                else -> null
            }
        }.orEmpty()
        listOf(ModInfo(id, q["version"]?.jsonPrimitive?.content?.takeUnless { it.contains("\${") }, deps))
    }.getOrDefault(emptyList())

    // -- Forge / NeoForge --

    private val keyValue = Regex("""^\s*([A-Za-z_]+)\s*=\s*(.+?)\s*(#.*)?$""")

    private fun tomlValue(raw: String): String = raw.trim().let { v ->
        when {
            v.startsWith("\"\"\"") -> v.removePrefix("\"\"\"").substringBefore("\"\"\"")
            v.startsWith("\"") -> v.removePrefix("\"").substringBefore("\"")
            v.startsWith("'") -> v.removePrefix("'").substringBefore("'")
            else -> v.substringBefore('#').trim()
        }
    }

    /**
     * A tolerant reader for the parts of mods.toml we need: `[[mods]]` tables (modId, version) and
     * `[[dependencies.<id>]]` tables (modId, versionRange, mandatory / type).
     */
    internal fun toml(text: String, manifestVersion: String?): List<ModInfo> {
        data class Table(val kind: String, val owner: String?, val values: MutableMap<String, String> = mutableMapOf())
        val tables = mutableListOf<Table>()
        var current: Table? = null
        for (line in text.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("#") || t.isEmpty()) continue
            if (t.startsWith("[")) {
                // "[[mods]] #mandatory": the name is what's between the brackets
                val name = t.substringBefore("]").trim('[', ' ').replace(" ", "")
                current = when {
                    name == "mods" -> Table("mods", null)
                    name.startsWith("dependencies.") -> Table("dep", name.removePrefix("dependencies.").trim('"', '\''))
                    else -> null
                }?.also { tables += it }
                continue
            }
            val m = keyValue.find(t) ?: continue
            current?.values?.put(m.groupValues[1], tomlValue(m.groupValues[2]))
        }
        val mods = tables.filter { it.kind == "mods" }
        return mods.mapNotNull { mod ->
            val id = mod.values["modId"] ?: return@mapNotNull null
            val version = mod.values["version"]?.let { v ->
                if (v.contains("\${")) manifestVersion else v
            }
            val deps = tables.filter { it.kind == "dep" && (it.owner == id || (mods.size == 1 && it.owner != null)) }.mapNotNull { d ->
                val depId = d.values["modId"] ?: return@mapNotNull null
                val type = d.values["type"]?.lowercase()
                val mandatory = type?.let { it == "required" } ?: (d.values["mandatory"]?.lowercase() == "true")
                ModDependency(depId, listOf(d.values["versionRange"] ?: ""), RangeSyntax.MAVEN, mandatory, incompatible = type == "incompatible")
            }
            ModInfo(id, version, deps)
        }
    }
}
