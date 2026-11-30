package dev.visualpakku.core.changes

import kotlinx.serialization.builtins.serializer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The change lists of all packs, kept on disk ([file]) so staged changes survive a restart. Keyed
 * by the pack's folder. A change that can't be read back (from an older version) is dropped.
 */
class ChangeStore(private val file: Path) {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true; classDiscriminator = "type" }
    private val serializer = kotlinx.serialization.builtins.MapSerializer(
        String.serializer(), kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.json.JsonElement.serializer()))

    fun load(): Map<Path, List<Change>> = runCatching {
        if (!Files.exists(file)) return emptyMap()
        json.decodeFromString(serializer, Files.readString(file)).mapNotNull { (dir, items) ->
            val changes = items.mapNotNull { runCatching { json.decodeFromJsonElement(Change.serializer(), it) }.getOrNull() }
            if (changes.isEmpty()) null else Path.of(dir) to changes
        }.toMap()
    }.getOrDefault(emptyMap())

    @Synchronized fun save(all: Map<Path, List<Change>>) {
        runCatching {
            Files.createDirectories(file.parent)
            val data = all.filterValues { it.isNotEmpty() }.map { (dir, list) -> dir.toString() to list.map { json.encodeToJsonElement(Change.serializer(), it) } }.toMap()
            val tmp = file.resolveSibling(file.fileName.toString() + ".tmp")
            Files.writeString(tmp, json.encodeToString(serializer, data))
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }
}
