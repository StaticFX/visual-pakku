package dev.visualpakku.core.local

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Path
import java.util.zip.ZipFile

/** Reads the mod ids a jar declares (Fabric, Quilt, Forge, NeoForge). Empty if it can't tell. */
object JarModIds {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val tomlModId = Regex("""^\s*modId\s*=\s*"([^"]+)"""")

    /** Only `modId`s inside `[[mods]]` tables; `[[dependencies.x]]` tables list other mods' ids. */
    internal fun tomlModIds(toml: String): Set<String> {
        var inMods = false
        return buildSet {
            for (line in toml.lineSequence()) {
                val t = line.trim()
                if (t.startsWith("[")) inMods = t.replace(" ", "") == "[[mods]]"
                else if (inMods) tomlModId.find(t)?.let { add(it.groupValues[1]) }
            }
        }
    }

    fun read(jar: Path): Set<String> = runCatching {
        ZipFile(jar.toFile()).use { zip ->
            fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes().decodeToString() } }
            buildSet {
                text("fabric.mod.json")?.let { t -> json.parseToJsonElement(t).jsonObject["id"]?.jsonPrimitive?.content?.let(::add) }
                text("quilt.mod.json")?.let { t ->
                    json.parseToJsonElement(t).jsonObject["quilt_loader"]?.jsonObject?.get("id")?.jsonPrimitive?.content?.let(::add)
                }
                listOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml").forEach { name ->
                    text(name)?.let { t -> addAll(tomlModIds(t)) }
                }
            }
        }
    }.getOrDefault(emptySet())
}
