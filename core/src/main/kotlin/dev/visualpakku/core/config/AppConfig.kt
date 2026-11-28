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
 * 3. the key the user entered in the app settings (`settings.json` in the app data directory).
 */
data class AppConfig(
    val curseForgeApiKey: String?,
    val dataDir: Path,
    /** Where the key came from; a key from env/file can't be edited in the UI. */
    val keySource: KeySource = KeySource.NONE,
) {
    enum class KeySource { NONE, ENVIRONMENT, FILE, SETTINGS }

    val hasCurseForgeKey: Boolean get() = !curseForgeApiKey.isNullOrBlank()

    companion object {
        const val ENV_CURSEFORGE_KEY = "CURSEFORGE_API_KEY"
        const val LOCAL_PROPERTIES = "visualpakku.local.properties"
        const val PROP_CURSEFORGE_KEY = "curseforge.apiKey"

        fun load(
            dataDir: Path = AppDirs.dataDir(),
            workingDir: Path = Path.of("").toAbsolutePath(),
            env: (String) -> String? = System::getenv,
        ): AppConfig {
            env(ENV_CURSEFORGE_KEY)?.takeIf { it.isNotBlank() }
                ?.let { return AppConfig(it, dataDir, KeySource.ENVIRONMENT) }
            listOf(workingDir, dataDir).map { it.resolve(LOCAL_PROPERTIES) }.firstNotNullOfOrNull { readKey(it) }
                ?.let { return AppConfig(it, dataDir, KeySource.FILE) }
            SettingsStore(dataDir).read().curseForgeApiKey?.takeIf { it.isNotBlank() }
                ?.let { return AppConfig(it, dataDir, KeySource.SETTINGS) }
            return AppConfig(null, dataDir)
        }

        private fun readKey(file: Path): String? {
            if (!file.exists()) return null
            val props = Properties().apply { file.inputStream().use { load(it) } }
            return props.getProperty(PROP_CURSEFORGE_KEY)?.trim()?.takeIf { it.isNotBlank() }
        }
    }
}
