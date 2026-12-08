package dev.visualpakku.core.instances

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.i18n.tr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.reader

enum class LauncherKind(private val name_: String) {
    PRISM("Prism Launcher"),
    CURSEFORGE("CurseForge"),
    MODRINTH_APP("Modrinth App"),
    GDLAUNCHER("GDLauncher"),
    FOLDER("Folder"),
    ;

    val displayName: String get() = if (this == FOLDER) S.folder else name_
}

/** A launcher instance we can sync into. [gameDir] is the folder that contains `mods/`, `config/`, … */
data class GameInstance(
    val launcher: LauncherKind,
    val name: String,
    /** The instance's root folder (what the user picks / what identifies it). */
    val root: Path,
    val gameDir: Path,
    val mcVersion: String? = null,
    val loader: String? = null,
    val loaderVersion: String? = null,
    /** The instance's own picture as the launcher shows it (null if it uses a built-in icon). */
    val iconPath: Path? = null,
)

/**
 * Finds instances of Prism Launcher, the CurseForge app and the Modrinth App in their default
 * locations, and recognizes any folder the user picks. Reads launcher metadata only, never writes.
 */
class InstanceDiscovery(
    private val os: String = System.getProperty("os.name"),
    private val home: Path = Path.of(System.getProperty("user.home")),
    private val env: (String) -> String? = System::getenv,
) {
    private val isMac get() = os.lowercase().contains("mac")
    private val isWindows get() = os.lowercase().contains("win")
    private val appData: Path get() = env("APPDATA")?.let(Path::of) ?: home.resolve("AppData/Roaming")
    private val xdgData: Path get() = env("XDG_DATA_HOME")?.let(Path::of) ?: home.resolve(".local/share")

    /** Default data folders per launcher (may not exist). */
    fun prismDataDirs(): List<Path> = when {
        isMac -> listOf(home.resolve("Library/Application Support/PrismLauncher"))
        isWindows -> listOf(appData.resolve("PrismLauncher"))
        else -> listOf(xdgData.resolve("PrismLauncher"), home.resolve(".var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher"))
    }

    fun curseForgeInstanceDirs(): List<Path> = when {
        isMac -> listOf(home.resolve("Documents/curseforge/minecraft/Instances"))
        else -> listOf(home.resolve("curseforge/minecraft/Instances"), home.resolve("Documents/curseforge/minecraft/Instances"))
    }

    fun modrinthProfileDirs(): List<Path> {
        val base = when {
            isMac -> home.resolve("Library/Application Support")
            isWindows -> appData
            else -> xdgData
        }
        return listOf("ModrinthApp", "com.modrinth.theseus").map { base.resolve(it).resolve("profiles") }
    }

    /**
     * GDLauncher keeps its data in Electron's userData folder: `gdlauncher_carbon` (current app,
     * instances under `data/instances`) and `gdlauncher_next` (legacy, instances under `instances`).
     */
    fun gdLauncherInstanceDirs(): List<Path> {
        val base = when {
            isMac -> home.resolve("Library/Application Support")
            isWindows -> appData
            else -> env("XDG_CONFIG_HOME")?.let(Path::of) ?: home.resolve(".config")
        }
        return listOf(base.resolve("gdlauncher_carbon/data/instances"), base.resolve("gdlauncher_next/instances"))
    }

    fun discover(): List<GameInstance> = buildList {
        for (data in prismDataDirs()) addAll(prismInstances(data))
        for (dir in curseForgeInstanceDirs()) addAll(children(dir).mapNotNull(::curseForge))
        for (dir in modrinthProfileDirs()) addAll(children(dir).map(::modrinth))
        for (dir in gdLauncherInstanceDirs()) addAll(children(dir).mapNotNull(::gdLauncher))
    }.distinctBy { it.root.normalize() }.sortedWith(compareBy({ it.launcher.ordinal }, { it.name.lowercase() }))

    /** Recognizes a folder the user picked: a launcher instance, or a plain `.minecraft`-style folder. */
    fun inspect(dir: Path): GameInstance? {
        if (!dir.isDirectory()) return null
        prism(dir)?.let { return it }
        curseForge(dir)?.let { return it }
        gdLauncher(dir)?.let { return it }
        // Picked the game folder inside a GDLauncher Carbon instance
        if (dir.name == "instance") gdLauncher(dir.parent)?.let { return it }
        if (modrinthProfileDirs().any { dir.parent == it }) return modrinth(dir)
        return GameInstance(LauncherKind.FOLDER, dir.name, dir, dir)
    }

    // -- PRISM --

    private fun prismInstances(dataDir: Path): List<GameInstance> =
        children(prismInstanceDir(dataDir)).mapNotNull { prism(it, dataDir) }

    /** Prism's instances folder (honours a custom InstanceDir in prismlauncher.cfg). */
    private fun prismInstanceDir(dataDir: Path): Path {
        val cfg = dataDir.resolve("prismlauncher.cfg")
        return if (cfg.exists()) {
            val value = readProps(cfg).getProperty("InstanceDir")?.trim()?.takeIf { it.isNotEmpty() } ?: "instances"
            Path.of(value).let { if (it.isAbsolute) it else dataDir.resolve(it) }
        } else dataDir.resolve("instances")
    }

    /** Where a new Prism instance goes: the first Prism data folder that exists. */
    fun prismInstancesFolder(): Path? = prismDataDirs().firstOrNull { it.isDirectory() }?.let(::prismInstanceDir)

    private fun prism(root: Path, dataDir: Path? = null): GameInstance? {
        val cfg = root.resolve("instance.cfg")
        if (!cfg.exists()) return null
        val gameDir = listOf("minecraft", ".minecraft").map(root::resolve).firstOrNull { it.isDirectory() }
            ?: root.resolve("minecraft")
        val props = readProps(cfg)
        val name = props.getProperty("name") ?: root.name
        val (mc, loader, loaderVersion) = prismComponents(root.resolve("mmc-pack.json"))
        // Custom icons live in <data>/icons/<iconKey>.<ext>; built-in keys ("default", "flame", …) have no file.
        val iconsDir = (dataDir ?: root.parent?.parent)?.resolve("icons")
        val icon = props.getProperty("iconKey")?.let { key ->
            iconsDir?.takeIf { it.isDirectory() }?.let { dir -> listOf("png", "jpeg", "jpg", "webp", "gif").map { dir.resolve("$key.$it") }.firstOrNull { it.exists() } }
        }
        return GameInstance(LauncherKind.PRISM, name, root, gameDir, mc, loader, loaderVersion, icon)
    }

    private fun prismComponents(file: Path): Triple<String?, String?, String?> {
        if (!file.exists()) return Triple(null, null, null)
        return runCatching {
            val components = json.parseToJsonElement(file.readText()).jsonObject["components"]!!.jsonArray.map { it.jsonObject }
            fun version(uid: String) = components.firstOrNull { it["uid"]?.jsonPrimitive?.content == uid }?.get("version")?.jsonPrimitive?.content
            val loader = PRISM_LOADERS.entries.firstOrNull { (uid, _) -> version(uid) != null }
            Triple(version("net.minecraft"), loader?.value, loader?.let { version(it.key) })
        }.getOrDefault(Triple(null, null, null))
    }

    // -- CURSEFORGE --

    private fun curseForge(root: Path): GameInstance? {
        val meta = root.resolve("minecraftinstance.json")
        if (!meta.exists()) return null
        val obj = runCatching { json.parseToJsonElement(meta.readText()).jsonObject }.getOrNull()
        val name = obj?.string("name") ?: root.name
        val mc = obj?.string("gameVersion")
        // e.g. "neoforge-21.1.172", "fabric-0.16.14-1.21.1", "forge-47.3.0"
        val loaderName = (obj?.get("baseModLoader") as? JsonObject)?.string("name")
        val loader = loaderName?.substringBefore('-')?.lowercase()
        // "fabric-0.16.14-1.21.1" -> "0.16.14", "neoforge-21.1.172" -> "21.1.172"
        val loaderVersion = loaderName?.substringAfter('-', "")?.removeSuffix("-$mc")?.takeIf { it.isNotBlank() }
        val icon = obj?.string("profileImagePath")?.let { Path.of(it) }?.takeIf { it.exists() }
        return GameInstance(LauncherKind.CURSEFORGE, name, root, root, mc, loader, loaderVersion, icon)
    }

    // -- GDLAUNCHER --

    private fun gdLauncher(root: Path): GameInstance? {
        // Carbon: <root>/instance.json + game files in <root>/instance/
        val carbon = root.resolve("instance.json")
        if (carbon.exists()) {
            val obj = runCatching { json.parseToJsonElement(carbon.readText()).jsonObject }.getOrNull() ?: return null
            val version = (obj["game_configuration"] as? JsonObject)?.get("version") as? JsonObject
            val modloader = (version?.get("modloaders") as? kotlinx.serialization.json.JsonArray)?.firstOrNull()?.jsonObject
            return GameInstance(
                LauncherKind.GDLAUNCHER, obj.string("name") ?: root.name, root, root.resolve("instance"),
                version?.string("release"), modloader?.string("type")?.lowercase(), modloader?.string("version"),
                obj.string("icon")?.let(root::resolve)?.takeIf { it.exists() },
            )
        }
        // Legacy GDLauncher: <root>/config.json with a "loader" block, game files directly in <root>
        val legacy = root.resolve("config.json")
        if (legacy.exists()) {
            val loaderObj = runCatching { json.parseToJsonElement(legacy.readText()).jsonObject["loader"] as? JsonObject }.getOrNull()
                ?: return null
            return GameInstance(
                LauncherKind.GDLAUNCHER, root.name, root, root,
                loaderObj.string("mcVersion"), loaderObj.string("loaderType")?.lowercase()?.takeIf { it != "vanilla" },
                loaderObj.string("loaderVersion"),
            )
        }
        return null
    }

    // -- MODRINTH APP --

    /** The Modrinth App keeps instance metadata in its database; we only use the folder. */
    private fun modrinth(root: Path) = GameInstance(LauncherKind.MODRINTH_APP, root.name, root, root)

    // -- HELPERS --

    private fun children(dir: Path): List<Path> =
        if (dir.isDirectory()) runCatching { dir.listDirectoryEntries().filter { it.isDirectory() && !it.name.startsWith(".") } }.getOrDefault(emptyList())
        else emptyList()

    private fun readProps(file: Path) = Properties().apply { runCatching { file.reader().use { load(it) } } }

    private fun JsonObject.string(key: String) = runCatching { this[key]?.jsonPrimitive?.content }.getOrNull()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val PRISM_LOADERS = linkedMapOf(
            "net.neoforged" to "neoforge",
            "net.minecraftforge" to "forge",
            "net.fabricmc.fabric-loader" to "fabric",
            "org.quiltmc.quilt-loader" to "quilt",
        )
    }
}

