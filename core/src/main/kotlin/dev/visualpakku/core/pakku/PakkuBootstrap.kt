package dev.visualpakku.core.pakku

import dev.visualpakku.core.config.AppConfig
import teksturepako.pakku.api.pakku
import kotlin.time.Duration.Companion.minutes

/** Configures Pakku's global API settings. Call once at startup and again when the API key changes. */
object PakkuBootstrap {
    /** Deliberately generic: no personal contact data is sent to Modrinth/CurseForge. */
    const val USER_AGENT = "VisualPakku/0.1.0 (desktop modpack manager built on Pakku)"

    fun configure(config: AppConfig) {
        pakku {
            withUserAgent(USER_AGENT)
            withTimeout(3.minutes)
            curseForge(config.curseForgeApiKey)
        }
    }
}
