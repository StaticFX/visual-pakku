package dev.visualpakku.core.local

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * What a mod jar says about itself, from its mods.toml / neoforge.mods.toml (Forge, NeoForge) or
 * fabric.mod.json / quilt.mod.json: its mod id, display name and links. Used to find out which mod
 * a file is when its checksum isn't known anywhere.
 */
data class ModMetadata(
    val id: String?, val name: String?, val urls: List<String>,
    /** The license the mod states (mods.toml `license`, fabric.mod.json `license`); null if it states none. */
    val license: String? = null,
) {
    companion object {
        /** Null when the file isn't a mod jar or can't be read. */
        fun read(file: Path): ModMetadata? = runCatching {
            ZipFile(file.toFile()).use { zip ->
                fun text(entry: String) = zip.getEntry(entry)?.let { e -> zip.getInputStream(e).use { it.readBytes().decodeToString() } }
                (text("META-INF/neoforge.mods.toml") ?: text("META-INF/mods.toml"))?.let { toml ->
                    // the first [[mods]] entry; commented lines (#displayURL=…) don't count
                    fun value(key: String) = Regex("""(?m)^\s*$key\s*=\s*"([^"]*)"""").find(toml)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                    // license is a top-level key, in "…", '…' or '''…'''
                    val license = Regex("""(?m)^\s*license\s*=\s*(?:'''([\s\S]*?)'''|"([^"]*)"|'([^']*)')""").find(toml)
                        ?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
                    return@use ModMetadata(value("modId"), value("displayName"), listOfNotNull(value("displayURL"), value("issueTrackerURL")), license)
                }
                (text("fabric.mod.json") ?: text("quilt.mod.json"))?.let { json ->
                    val o = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return@use null
                    fun str(el: JsonElement?) = (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
                    val contact = o["contact"] as? JsonObject
                    val quilt = o["quilt_loader"] as? JsonObject
                    val quiltMeta = quilt?.get("metadata") as? JsonObject
                    // a string, a list (all of them apply) or, in quilt, objects with an id
                    fun licenses(el: JsonElement?): List<String> = when (el) {
                        is JsonPrimitive -> listOfNotNull(str(el))
                        is JsonArray -> el.flatMap(::licenses)
                        is JsonObject -> listOfNotNull(str(el["id"]) ?: str(el["name"]))
                        else -> emptyList()
                    }
                    val license = licenses(o["license"] ?: quiltMeta?.get("license")).takeIf { it.isNotEmpty() }?.joinToString(" AND ")
                    return@use ModMetadata(str(o["id"]) ?: str(quilt?.get("id")), str(o["name"]) ?: str(quiltMeta?.get("name")),
                        (contact ?: quiltMeta?.get("contact") as? JsonObject)?.values?.mapNotNull { str(it) }.orEmpty(), license)
                }
                null
            }
        }.getOrNull()
    }
}
