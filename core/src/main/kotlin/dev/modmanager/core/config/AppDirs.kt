package dev.modmanager.core.config

import java.nio.file.Path

/** Per-user application data directory, following each OS's conventions. */
object AppDirs {
    const val APP_NAME = "ModManager"

    fun dataDir(
        os: String = System.getProperty("os.name"),
        home: String = System.getProperty("user.home"),
        env: (String) -> String? = System::getenv,
    ): Path {
        val lower = os.lowercase()
        return when {
            lower.contains("mac") -> Path.of(home, "Library", "Application Support", APP_NAME)
            lower.contains("win") -> Path.of(env("APPDATA") ?: Path.of(home, "AppData", "Roaming").toString(), APP_NAME)
            else -> Path.of(env("XDG_CONFIG_HOME") ?: Path.of(home, ".config").toString(), APP_NAME.lowercase())
        }
    }
}
