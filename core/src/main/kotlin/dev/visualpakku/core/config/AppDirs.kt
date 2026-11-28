package dev.visualpakku.core.config

import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory

/** Per-user application data directory, following each OS's conventions. */
object AppDirs {
    const val APP_NAME = "Visual Pakku"
    private const val LINUX_NAME = "visual-pakku"
    /** Name used by early development builds; its data is migrated once. */
    private const val LEGACY_NAME = "ModManager"

    fun dataDir(
        os: String = System.getProperty("os.name"),
        home: String = System.getProperty("user.home"),
        env: (String) -> String? = System::getenv,
    ): Path = base(os, home, env).let { (dir, linux) -> dir.resolve(if (linux) LINUX_NAME else APP_NAME) }

    /** Moves the data dir of an earlier build (`ModManager`) to the current name, if needed. */
    fun migrateLegacy(
        os: String = System.getProperty("os.name"),
        home: String = System.getProperty("user.home"),
        env: (String) -> String? = System::getenv,
    ): Boolean {
        val (dir, linux) = base(os, home, env)
        val legacy = dir.resolve(if (linux) LEGACY_NAME.lowercase() else LEGACY_NAME)
        val current = dataDir(os, home, env)
        if (current.exists() || !legacy.isDirectory()) return false
        return runCatching { legacy.toFile().renameTo(current.toFile()) }.getOrDefault(false)
    }

    private fun base(os: String, home: String, env: (String) -> String?): Pair<Path, Boolean> {
        val lower = os.lowercase()
        return when {
            lower.contains("mac") -> Path.of(home, "Library", "Application Support") to false
            lower.contains("win") -> Path.of(env("APPDATA") ?: Path.of(home, "AppData", "Roaming").toString()) to false
            else -> Path.of(env("XDG_CONFIG_HOME") ?: Path.of(home, ".config").toString()) to true
        }
    }
}
