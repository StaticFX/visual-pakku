package dev.visualpakku.core.config

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.net.HttpJson.HttpError
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.CancellationException

/** Helpers for the user's CurseForge API key (from console.curseforge.com). */
object CurseForgeKey {
    const val CONSOLE_URL = "https://console.curseforge.com/"

    /** Checks the key against the CurseForge API. Returns null if it works, else a message. */
    suspend fun verify(key: String): String? {
        if (key.isBlank()) return tr("Enter a key first.", "Zuerst einen Key eingeben.")
        return try {
            HttpJson.get("https://api.curseforge.com/v1/games/432", mapOf("x-api-key" to key.trim()))
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpError) {
            if (e.status == 401 || e.status == 403) tr("CurseForge rejected this key.", "CurseForge lehnt diesen Key ab.")
            else tr("CurseForge answered with HTTP ${e.status}.", "CurseForge antwortet mit HTTP ${e.status}.")
        } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
            tr("Couldn't reach CurseForge: ${e.message}", "CurseForge nicht erreichbar: ${e.message}")
        }
    }
}
