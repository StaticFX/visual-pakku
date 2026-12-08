package dev.visualpakku.core.config

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.net.HttpJson.HttpError
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.CancellationException

/** Helpers for the user's CurseForge API key (from console.curseforge.com). */
object CurseForgeKey {
    const val CONSOLE_URL = "https://console.curseforge.com/"

    /** Checks the key against the CurseForge API. Returns null if it works, else a message. */
    suspend fun verify(key: String): String? {
        if (key.isBlank()) return S.enter
        return try {
            HttpJson.get("https://api.curseforge.com/v1/games/432", mapOf("x-api-key" to key.trim()))
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpError) {
            if (e.status == 401 || e.status == 403) S.curseForgeRejected
            else S.curseForgeAnswered(e.status)
        } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
            S.couldntReach(e.message)
        }
    }
}
