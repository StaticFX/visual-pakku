package dev.visualpakku.core.config

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** User settings persisted in the app data dir (never in the repo). */
@Serializable
data class Settings(
    @SerialName("curseforge_api_key") val curseForgeApiKey: String? = null,
    @SerialName("default_pack_dir") val defaultPackDir: String? = null,
    /** Pack id -> instance root the user last synced it to. */
    @SerialName("sync_targets") val syncTargets: Map<String, String> = emptyMap(),
    @SerialName("last_export_dir") val lastExportDir: String? = null,
    /** Only read to move an old token into the password store; new tokens are never written here. */
    @SerialName("github_token") val githubToken: String? = null,
    @SerialName("github_login") val githubLogin: String? = null,
    @SerialName("github_user_id") val githubUserId: Long? = null,
    @SerialName("github_client_id") val githubClientId: String? = null,
    /** How the token was obtained (LoginSource name). */
    @SerialName("github_source") val githubSource: String? = null,
    /** The home page setup card (GitHub, CurseForge) was finished or skipped. */
    @SerialName("setup_dismissed") val setupDismissed: Boolean = false,
    /** UI language code ("en", "de"). */
    val language: String = "en",
    /** Look for a new Visual Pakku release at startup (at most about once a day). */
    @SerialName("check_updates") val checkUpdates: Boolean = true,
    /** Epoch millis of the last automatic check. */
    @SerialName("last_update_check") val lastUpdateCheck: Long? = null,
    /** A version the user chose to skip: no banner for it, a newer one shows again. */
    @SerialName("skipped_update") val skippedUpdate: String? = null,
    /** Pack id -> how its linked instance is kept up to date. */
    @SerialName("instance_options") val instanceOptions: Map<String, InstanceOptions> = emptyMap(),
    /** Packs (paths) bound to Studio: worked on there, released to the library. */
    @SerialName("studio_projects") val studioProjects: List<String> = emptyList(),
    /** A Studio project's (path) release folder: what the library shows and syncs. */
    @SerialName("studio_releases") val studioReleases: Map<String, String> = emptyMap(),
    /** Look for mod updates by itself when a pack is opened and the last check is old. */
    @SerialName("auto_check_mod_updates") val autoCheckModUpdates: Boolean = true,
    /** Git servers other than GitHub that have a token in the password store (just the host names; the tokens aren't here). */
    @SerialName("git_token_hosts") val gitTokenHosts: List<String> = emptyList(),
)

/** How a pack's linked launcher instance is kept up to date (the instance's settings in the app). */
@Serializable
data class InstanceOptions(
    /** Also put the pack's config files (overrides) into the instance. */
    @SerialName("sync_configs") val syncConfigs: Boolean = true,
    /** Update the instance by itself when the pack changes and nothing was changed by hand there. */
    @SerialName("auto_update") val autoUpdate: Boolean = false,
)

class SettingsStore(private val dataDir: Path) {
    private val file get() = dataDir.resolve("settings.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun read(): Settings =
        if (!file.exists()) Settings()
        else runCatching { json.decodeFromString<Settings>(file.readText()) }.getOrDefault(Settings())

    suspend fun write(settings: Settings) = withContext(Dispatchers.IO) { writeBlocking(settings) }

    /** [write] on the calling thread (startup, a one-off migration). */
    fun writeBlocking(settings: Settings) {
        dataDir.createDirectories()
        val tmp = dataDir.resolve("settings.json.tmp")
        tmp.writeText(json.encodeToString(settings))
        tmp.moveTo(file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
