package dev.modmanager.core.config

import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.exists
import kotlin.io.path.inputStream

/**
 * Runtime configuration. Secrets are never hardcoded: the CurseForge API key is read from
 * 1. the environment variable [ENV_CURSEFORGE_KEY], or
 * 2. `modmanager.local.properties` (key `curseforge.apiKey`) in the current directory (development)
 *    or in the app data directory (installed app).
 */
data class AppConfig(
    val curseForgeApiKey: String?,
    val dataDir: Path,
) {
    val hasCurseForgeKey: Boolean get() = !curseForgeApiKey.isNullOrBlank()

    companion object {
        const val ENV_CURSEFORGE_KEY = "CURSEFORGE_API_KEY"
        const val LOCAL_PROPERTIES = "modmanager.local.properties"
        const val PROP_CURSEFORGE_KEY = "curseforge.apiKey"

        fun load(
            dataDir: Path = AppDirs.dataDir(),
            workingDir: Path = Path.of("").toAbsolutePath(),
            env: (String) -> String? = System::getenv,
        ): AppConfig {
            val fromEnv = env(ENV_CURSEFORGE_KEY)?.takeIf { it.isNotBlank() }
            val fromFile = fromEnv ?: listOf(workingDir, dataDir)
                .map { it.resolve(LOCAL_PROPERTIES) }
                .firstNotNullOfOrNull { readKey(it) }
            return AppConfig(curseForgeApiKey = fromFile, dataDir = dataDir)
        }

        private fun readKey(file: Path): String? {
            if (!file.exists()) return null
            val props = Properties().apply { file.inputStream().use { load(it) } }
            return props.getProperty(PROP_CURSEFORGE_KEY)?.trim()?.takeIf { it.isNotBlank() }
        }
    }
}
