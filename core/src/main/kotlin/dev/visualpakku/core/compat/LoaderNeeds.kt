package dev.visualpakku.core.compat

/** "[name] needs [loader] in [range]", read from the mod's jar (e.g. NeoForge `[21.1.200,)`). */
data class LoaderNeed(val projectId: String, val name: String, val loader: String, val range: String, internal val dep: ModDependency) {
    fun fits(version: String): Boolean = VersionRanges.matches(version, dep) != false
}

/**
 * What the mods of a pack require of its mod loader's version. Jars state it as a dependency on the
 * loader's id; the loader refuses to start when it doesn't fit, so this is what to check before a
 * mod or a loader version changes.
 */
object LoaderNeeds {
    /** The ids a loader's version goes by in mod metadata. */
    private val IDS = mapOf(
        "neoforge" to setOf("neoforge"),
        "forge" to setOf("forge"),
        "fabric" to setOf("fabricloader", "fabric-loader"),
        "quilt" to setOf("quilt_loader"),
    )

    /** Every requirement on [loader]'s version declared by [mods] ("any version" left out). */
    fun of(mods: Collection<PackMod>, loader: String): List<LoaderNeed> {
        val ids = IDS[loader.lowercase()] ?: return emptyList()
        return mods.flatMap { m ->
            m.mods.flatMap { info ->
                info.dependencies.filter { it.modId in ids && it.mandatory && !it.incompatible }
                    .filter { d -> d.ranges.any { r -> r.isNotBlank() && r != "*" && r != "[0,)" } }
                    .map { d -> LoaderNeed(m.projectId, m.name, loader, d.ranges.joinToString(" || "), d) }
            }
        }.distinctBy { it.projectId to it.range }
    }

    /** The requirements [version] doesn't meet. */
    fun unmet(needs: List<LoaderNeed>, version: String?): List<LoaderNeed> =
        if (version.isNullOrBlank()) emptyList() else needs.filterNot { it.fits(version) }

    /** The first of [versions] (newest first) that meets all [needs]; null when none does. */
    fun fitting(needs: List<LoaderNeed>, versions: List<String>): String? = versions.firstOrNull { v -> needs.all { it.fits(v) } }

    /** The pack's loader and its version from `pakku-lock.json`. */
    fun packLoader(packDir: java.nio.file.Path): Pair<String, String>? = runCatching {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(java.nio.file.Files.readString(packDir.resolve("pakku-lock.json")))
        val loaders = (o as kotlinx.serialization.json.JsonObject)["loaders"] as? kotlinx.serialization.json.JsonObject
        loaders?.entries?.firstOrNull()?.let { (k, v) -> k.lowercase() to (v as kotlinx.serialization.json.JsonPrimitive).content }
    }.getOrNull()
}
