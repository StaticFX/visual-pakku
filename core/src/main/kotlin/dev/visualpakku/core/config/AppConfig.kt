package dev.visualpakku.core.config

import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.exists
import kotlin.io.path.inputStream

/**
 * Runtime configuration. Secrets are never hardcoded: the CurseForge API key is read from
 * 1. the environment variable [ENV_CURSEFORGE_KEY], or
 * 2. `visualpakku.local.properties` (key `curseforge.apiKey`) in the current directory (development)
 *    or in the app data directory, or
 * 3. the key the user entered in the app settings (`settings.json` in the app data directory), or
 * 4. the Pakku CLI's own credentials (`~/.pakku/credentials`), so a key set up for Pakku just works.
 */
data class AppConfig(
    val curseForgeApiKey: String?,
    val dataDir: Path,
    /** Where the key came from; a key from env/file can't be edited in the UI. */
    val keySource: KeySource = KeySource.NONE,
) {
    enum class KeySource { NONE, ENVIRONMENT, FILE, SETTINGS, PAKKU_CLI }

    val hasCurseForgeKey: Boolean get() = !curseForgeApiKey.isNullOrBlank()

    companion object {
        const val ENV_CURSEFORGE_KEY = "CURSEFORGE_API_KEY"
        const val LOCAL_PROPERTIES = "visualpakku.local.properties"
        const val PROP_CURSEFORGE_KEY = "curseforge.apiKey"
        const val ENV_GITHUB_CLIENT_ID = "VISUALPAKKU_GITHUB_CLIENT_ID"
        const val PROP_GITHUB_CLIENT_ID = "github.clientId"

        /**
         * Client id of Visual Pakku's GitHub OAuth App, shipped with the app so users can just click
         * "Sign in with GitHub". It is public by design (device flow, no client secret), like the
         * GitHub CLI's own. Empty until the OAuth app is registered.
         */
        const val BUILT_IN_GITHUB_CLIENT_ID = ""

        /** Client id for the device flow (env > local properties > settings > built-in). */
        fun githubClientId(
            dataDir: Path = AppDirs.dataDir(),
            workingDir: Path = Path.of("").toAbsolutePath(),
            env: (String) -> String? = System::getenv,
        ): String? = env(ENV_GITHUB_CLIENT_ID)?.takeIf { it.isNotBlank() }
            ?: listOf(workingDir, dataDir).map { it.resolve(LOCAL_PROPERTIES) }.firstNotNullOfOrNull { readProp(it, PROP_GITHUB_CLIENT_ID) }
            ?: SettingsStore(dataDir).read().githubClientId?.takeIf { it.isNotBlank() }
            ?: BUILT_IN_GITHUB_CLIENT_ID.takeIf { it.isNotBlank() }

        fun load(
            dataDir: Path = AppDirs.dataDir(),
            workingDir: Path = Path.of("").toAbsolutePath(),
            env: (String) -> String? = System::getenv,
            pakkuCredentials: Path? = pakkuCredentialsFile(),
        ): AppConfig {
            env(ENV_CURSEFORGE_KEY)?.takeIf { it.isNotBlank() }
                ?.let { return AppConfig(it, dataDir, KeySource.ENVIRONMENT) }
            listOf(workingDir, dataDir).map { it.resolve(LOCAL_PROPERTIES) }.firstNotNullOfOrNull { readKey(it) }
                ?.let { return AppConfig(it, dataDir, KeySource.FILE) }
            SettingsStore(dataDir).read().curseForgeApiKey?.takeIf { it.isNotBlank() }
                ?.let { return AppConfig(it, dataDir, KeySource.SETTINGS) }
            pakkuCredentials?.let(::readPakkuKey)
                ?.let { return AppConfig(it, dataDir, KeySource.PAKKU_CLI) }
            return AppConfig(null, dataDir)
        }

        private fun readKey(file: Path): String? = readProp(file, PROP_CURSEFORGE_KEY)

        /** Where the Pakku CLI keeps its credentials (same lookup as Pakku's CredentialsFile). */
        fun pakkuCredentialsFile(): Path? =
            (System.getenv("HOME") ?: System.getProperty("user.home"))?.let { Path.of(it, ".pakku", "credentials") }

        @kotlinx.serialization.Serializable
        private data class PakkuCredentials(@kotlinx.serialization.SerialName("curseforge_api_key") val curseForgeApiKey: String? = null)

        private val lenient = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        fun readPakkuKey(file: Path): String? = runCatching {
            if (!file.exists()) return null
            lenient.decodeFromString<PakkuCredentials>(java.nio.file.Files.readString(file)).curseForgeApiKey?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()

        private fun readProp(file: Path, key: String): String? {
            if (!file.exists()) return null
            val props = Properties().apply { file.inputStream().use { load(it) } }
            return props.getProperty(key)?.trim()?.takeIf { it.isNotBlank() }
        }
    }
}
