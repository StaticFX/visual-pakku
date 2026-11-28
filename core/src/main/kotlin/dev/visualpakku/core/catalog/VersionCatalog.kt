package dev.visualpakku.core.catalog

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class McVersion(val id: String, val isRelease: Boolean)

enum class LoaderKind(val id: String, val displayName: String) {
    FABRIC("fabric", "Fabric"),
    NEOFORGE("neoforge", "NeoForge"),
    FORGE("forge", "Forge"),
    QUILT("quilt", "Quilt"),
}

/** Minecraft and loader versions for the "new pack" dialog, from the public meta APIs. */
interface VersionCatalog {
    suspend fun minecraftVersions(): Outcome<List<McVersion>>
    /** Newest first. */
    suspend fun loaderVersions(loader: LoaderKind, mcVersion: String): Outcome<List<String>>
}

class HttpVersionCatalog : VersionCatalog {
    @Serializable private data class MrGameVersion(val version: String, @SerialName("version_type") val type: String)
    @Serializable private data class LoaderEntry(val version: String, val stable: Boolean? = null)
    @Serializable private data class MavenVersions(val versions: List<String>)

    private val mutex = Mutex()
    private var mcCache: List<McVersion>? = null
    private val loaderCache = mutableMapOf<String, List<String>>()

    override suspend fun minecraftVersions(): Outcome<List<McVersion>> = cached({ mcCache }, { mcCache = it }) {
        HttpJson.getJson<List<MrGameVersion>>("https://api.modrinth.com/v2/tag/game_version")
            .map { McVersion(it.version, it.type == "release") }
    }

    override suspend fun loaderVersions(loader: LoaderKind, mcVersion: String): Outcome<List<String>> {
        val key = "${loader.id}:$mcVersion"
        return cached({ loaderCache[key] }, { loaderCache[key] = it }) {
            when (loader) {
                LoaderKind.FABRIC -> HttpJson.getJson<List<LoaderEntry>>("https://meta.fabricmc.net/v2/versions/loader")
                    .sortedByDescending { it.stable == true }.map { it.version }.let { stableFirst(it) }
                LoaderKind.QUILT -> HttpJson.getJson<List<LoaderEntry>>("https://meta.quiltmc.org/v3/versions/loader")
                    .map { it.version }.let { stableFirst(it) }
                LoaderKind.NEOFORGE -> HttpJson.getJson<MavenVersions>(
                    "https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge"
                ).versions.let { neoForgeVersionsFor(mcVersion, it) }
                LoaderKind.FORGE -> HttpJson.getJson<Map<String, List<String>>>(
                    "https://files.minecraftforge.net/net/minecraftforge/forge/maven-metadata.json"
                )[mcVersion].orEmpty().map { it.removePrefix("$mcVersion-") }.reversed()
            }
        }
    }

    private suspend fun <T> cached(get: () -> T?, put: (T) -> Unit, load: suspend () -> T): Outcome<T> =
        mutex.withLock {
            get()?.let { return@withLock Outcome.Ok(it) }
            try {
                load().also(put).let { Outcome.Ok(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
                Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
            }
        }

    companion object {
        /** Keeps the API order (newest first) but moves pre-releases behind stable versions. */
        internal fun stableFirst(versions: List<String>): List<String> =
            versions.filterNot(::isPreRelease) + versions.filter(::isPreRelease)

        private fun isPreRelease(v: String) = listOf("beta", "alpha", "rc", "pre").any { it in v.lowercase() }

        /**
         * NeoForge encodes the Minecraft version in its own: MC 1.21.1 -> 21.1.x, MC 1.21 -> 21.0.x,
         * and since the year-based scheme MC 26.3 -> 26.3.0.x, MC 26.3.1 -> 26.3.1.x.
         */
        internal fun neoForgePrefix(mcVersion: String): String {
            val parts = mcVersion.split('.')
            return if (parts.first() == "1") {
                "${parts.getOrElse(1) { "0" }}.${parts.getOrElse(2) { "0" }}."
            } else {
                (if (parts.size == 2) parts + "0" else parts).joinToString(".") + "."
            }
        }

        internal fun neoForgeVersionsFor(mcVersion: String, all: List<String>): List<String> {
            val prefix = neoForgePrefix(mcVersion)
            return stableFirst(all.filter { it.startsWith(prefix) }.reversed())
        }
    }
}
