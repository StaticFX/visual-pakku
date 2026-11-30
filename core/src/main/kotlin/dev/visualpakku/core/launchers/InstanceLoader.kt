package dev.visualpakku.core.launchers

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Sets the mod loader version of a launcher instance, the way the launcher itself stores it; the
 * launcher installs that version on the next start.
 * - GDLauncher: `instance.json` → game_configuration.version.modloaders[].version
 * - Prism Launcher: `mmc-pack.json` → the loader component's version
 * The CurseForge app and the Modrinth App keep it where we can't safely write: the user changes
 * it there ([canSet] false).
 */
object InstanceLoader {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val PRISM_UIDS = mapOf(
        "neoforge" to "net.neoforged", "forge" to "net.minecraftforge",
        "fabric" to "net.fabricmc.fabric-loader", "quilt" to "org.quiltmc.quilt-loader",
    )

    fun canSet(instance: GameInstance): Boolean = when (instance.launcher) {
        LauncherKind.GDLAUNCHER -> Files.exists(instance.root.resolve("instance.json"))
        LauncherKind.PRISM -> Files.exists(instance.root.resolve("mmc-pack.json"))
        else -> false
    }

    fun set(instance: GameInstance, loader: String, version: String): Outcome<Unit> = runCatching {
        when (instance.launcher) {
            LauncherKind.GDLAUNCHER -> edit(instance.root.resolve("instance.json")) { root ->
                root.with("game_configuration") { gc ->
                    gc.with("version") { v ->
                        val loaders = (v["modloaders"] as? JsonArray).orEmpty()
                        val updated = loaders.map { l ->
                            val o = l.jsonObject
                            if (o["type"]?.jsonPrimitive?.content.equals(loader, ignoreCase = true))
                                JsonObject(o + ("version" to JsonPrimitive(version))) else l
                        }
                        check(updated != loaders || loaders.isEmpty()) { "no $loader in instance.json" }
                        JsonObject(v + ("modloaders" to JsonArray(updated)))
                    }
                }
            }
            LauncherKind.PRISM -> edit(instance.root.resolve("mmc-pack.json")) { root ->
                val uid = PRISM_UIDS[loader.lowercase()] ?: error("unknown loader $loader")
                val components = (root["components"] as? JsonArray).orEmpty()
                check(components.any { it.jsonObject["uid"]?.jsonPrimitive?.content == uid }) { "no $uid in mmc-pack.json" }
                JsonObject(root + ("components" to JsonArray(components.map { c ->
                    val o = c.jsonObject
                    if (o["uid"]?.jsonPrimitive?.content != uid) c
                    // Prism re-resolves the cached fields on start; a stale cachedVersion would only confuse it
                    else JsonObject(o + ("version" to JsonPrimitive(version)) - "cachedVersion" - "cachedRequires")
                })))
            }
            else -> error("unsupported")
        }
        Outcome.Ok(Unit)
    }.getOrElse { e ->
        dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Io(tr("Couldn't set the loader version of ${instance.name}: ${e.message}",
            "Die Loader-Version von ${instance.name} ließ sich nicht setzen: ${e.message}")))
    }

    private fun JsonObject.with(key: String, block: (JsonObject) -> JsonObject): JsonObject =
        JsonObject(this + (key to block(this[key] as? JsonObject ?: error("no $key"))))

    /** Rewrites [file] (a backup next to it first, then an atomic replace). */
    private fun edit(file: Path, change: (JsonObject) -> JsonElement) {
        val root = json.parseToJsonElement(Files.readString(file)).jsonObject
        val out = json.encodeToString(JsonElement.serializer(), change(root))
        Files.copy(file, file.resolveSibling(file.fileName.toString() + ".visualpakku-backup"), StandardCopyOption.REPLACE_EXISTING)
        val tmp = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.writeString(tmp, out)
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
