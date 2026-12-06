package dev.visualpakku.core.studio.items

import kotlinx.serialization.Serializable
import java.nio.file.Path
import java.util.zip.ZipFile

/** The items (and item tags) a jar adds, read from its resources. */
@Serializable
data class JarItems(val items: Set<String> = emptySet(), val tags: Set<String> = emptySet())

/**
 * Every item id and item tag known in a pack: from each mod jar's resources and Minecraft's own
 * jar. For picking items in the Studio's editors and flagging ids that don't exist.
 */
data class ItemIndex(val items: Set<String>, val tags: Set<String>) {
    fun contains(id: String): Boolean = if (id.startsWith("#")) id.removePrefix("#") in tags else id in items

    /** Ids (and "#tags") matching [query], best first: exact path match, then prefix, then contains. */
    fun search(query: String, limit: Int = 12): List<String> {
        val q = query.trim().lowercase().removePrefix("#")
        if (q.isEmpty()) return emptyList()
        val wantTags = query.trim().startsWith("#")
        val pool = if (wantTags) tags.map { "#$it" } else items + tags.map { "#$it" }
        return pool.asSequence().filter { q in it.lowercase() }
            .sortedWith(compareBy<String>({ !it.substringAfter(':').equals(q, true) }, { !it.substringAfter(':').startsWith(q) }, { it.length }, { it }))
            .take(limit).toList()
    }

    companion object {
        val EMPTY = ItemIndex(emptySet(), emptySet())

        /** Items and tags in [jar]: item models (old layout), item definitions (1.21.4+) and item tag files. */
        fun read(jar: Path): JarItems = runCatching {
            ZipFile(jar.toFile()).use { zip ->
                val items = mutableSetOf<String>(); val tags = mutableSetOf<String>()
                for (e in zip.entries()) {
                    if (e.isDirectory || !e.name.endsWith(".json")) continue
                    val parts = e.name.split('/')
                    // assets/<ns>/models/item/<path>.json  ·  assets/<ns>/items/<path>.json
                    if (parts.size >= 5 && parts[0] == "assets" && parts[2] == "models" && parts[3] == "item") items += "${parts[1]}:${parts.drop(4).joinToString("/").removeSuffix(".json")}"
                    else if (parts.size >= 4 && parts[0] == "assets" && parts[2] == "items") items += "${parts[1]}:${parts.drop(3).joinToString("/").removeSuffix(".json")}"
                    // data/<ns>/tags/item(s)/<path>.json
                    else if (parts.size >= 5 && parts[0] == "data" && parts[2] == "tags" && (parts[3] == "item" || parts[3] == "items")) tags += "${parts[1]}:${parts.drop(4).joinToString("/").removeSuffix(".json")}"
                }
                JarItems(items, tags)
            }
        }.getOrDefault(JarItems())

        fun of(jars: Collection<JarItems>) = ItemIndex(jars.flatMap { it.items }.toSet(), jars.flatMap { it.tags }.toSet())
    }
}
