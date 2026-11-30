package dev.visualpakku.core.launchers

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile

enum class LauncherState { NOT_INSTALLED, CLOSED, RUNNING }

/** What a launcher can do from the outside. Only Prism can start a specific instance (documented `--launch`). */
data class LauncherInfo(val kind: LauncherKind, val state: LauncherState, val canLaunchInstance: Boolean)

/**
 * Talks to the launchers on this computer: is it installed, is it running, open it, start an instance
 * (Prism only), and is Minecraft running in a given instance right now (from the game's `--gameDir`).
 * Uses the process list and fixed install locations; no launcher API exists for any of them.
 */
class LauncherControl(
    private val os: String = System.getProperty("os.name"),
    private val home: Path = Path.of(System.getProperty("user.home")),
    private val env: (String) -> String? = System::getenv,
    private val processes: () -> List<ProcessView> = ::liveProcesses,
    private val exec: (List<String>) -> Unit = { ProcessBuilder(it).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() },
    /** Where macOS apps are installed. */
    private val macAppDirs: List<Path> = listOf(Path.of("/Applications"), home.resolve("Applications")),
) {
    /** A running process: its executable and arguments. */
    data class ProcessView(val command: String, val arguments: List<String>)

    private val isMac get() = os.lowercase().contains("mac")
    private val isWindows get() = os.lowercase().contains("win")

    private data class Spec(val macApp: String, val macExe: String, val windows: List<String>, val linux: List<String>, val processNames: List<String>)

    private fun spec(kind: LauncherKind): Spec? = when (kind) {
        LauncherKind.PRISM -> Spec("Prism Launcher.app", "prismlauncher",
            listOf("%LOCALAPPDATA%/Programs/PrismLauncher/prismlauncher.exe", "%PROGRAMFILES%/PrismLauncher/prismlauncher.exe"),
            listOf("prismlauncher"), listOf("prismlauncher"))
        LauncherKind.MODRINTH_APP -> Spec("Modrinth App.app", "Modrinth App",
            listOf("%LOCALAPPDATA%/Modrinth App/Modrinth App.exe", "%PROGRAMFILES%/Modrinth App/Modrinth App.exe"),
            listOf("modrinth-app", "ModrinthApp"), listOf("modrinth app", "modrinthapp", "modrinth-app"))
        LauncherKind.CURSEFORGE -> Spec("CurseForge.app", "CurseForge",
            listOf("%LOCALAPPDATA%/Programs/CurseForge Windows/CurseForge.exe", "%LOCALAPPDATA%/Overwolf/OverwolfLauncher.exe"),
            listOf("curseforge"), listOf("curseforge"))
        LauncherKind.GDLAUNCHER -> Spec("GDLauncher.app", "GDLauncher",
            listOf("%LOCALAPPDATA%/Programs/gdlauncher/GDLauncher.exe", "%LOCALAPPDATA%/Programs/GDLauncher/GDLauncher.exe"),
            listOf("gdlauncher", "GDLauncher"), listOf("gdlauncher"))
        LauncherKind.FOLDER -> null
    }

    private fun expand(p: String) = Regex("%([A-Z]+)%").replace(p) { env(it.groupValues[1]) ?: "" }

    /** Path of the launcher's executable, if installed. */
    fun executable(kind: LauncherKind): Path? {
        val s = spec(kind) ?: return null
        return when {
            isMac -> macAppDirs
                .map { it.resolve(s.macApp) }.firstOrNull { it.isDirectory() }
                ?.resolve("Contents/MacOS/${s.macExe}")?.takeIf { Files.exists(it) }
            isWindows -> s.windows.map { Path.of(expand(it)) }.firstOrNull { it.isRegularFile() }
            else -> s.linux.firstNotNullOfOrNull { name ->
                env("PATH").orEmpty().split(':').map { Path.of(it, name) }.firstOrNull { Files.isExecutable(it) }
            }
        }
    }

    fun state(kind: LauncherKind): LauncherState {
        val s = spec(kind) ?: return LauncherState.NOT_INSTALLED
        val exe = executable(kind)
        val running = processes().any { p ->
            val c = p.command.lowercase()
            (exe != null && c == exe.toString().lowercase()) ||
                (isMac && c.contains("/${s.macApp.lowercase()}/")) ||
                s.processNames.any { n -> c.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".exe") == n }
        }
        return when {
            running -> LauncherState.RUNNING
            exe == null -> LauncherState.NOT_INSTALLED
            else -> LauncherState.CLOSED
        }
    }

    fun info(kind: LauncherKind) = LauncherInfo(kind, state(kind), canLaunchInstance = canLaunchInstance(kind))

    /** The launcher can start an instance itself (Prism, installed); cheap: no process list. */
    fun canLaunchInstance(kind: LauncherKind): Boolean = kind == LauncherKind.PRISM && executable(kind) != null

    /** Minecraft is running from this instance's game folder right now (files may be in use). */
    fun gameRunning(instance: GameInstance): Boolean {
        val dir = instance.gameDir.toAbsolutePath().normalize().toString()
        return processes().any { p ->
            val i = p.arguments.indexOf("--gameDir")
            i >= 0 && i + 1 < p.arguments.size && runCatching { Path.of(p.arguments[i + 1]).toAbsolutePath().normalize().toString() == dir }.getOrDefault(false)
        }
    }

    fun open(kind: LauncherKind): Outcome<Unit> = run {
        val exe = executable(kind) ?: return notInstalled(kind)
        if (isMac) exec(listOf("open", exe.parent.parent.parent.toString())) else exec(listOf(exe.toString()))
        Outcome.Ok(Unit)
    }

    /** Opens [file] (e.g. an .mrpack) with the launcher, which imports it as a new profile. */
    fun openFile(kind: LauncherKind, file: Path): Outcome<Unit> {
        val exe = executable(kind) ?: return notInstalled(kind)
        if (isMac) exec(listOf("open", "-a", exe.parent.parent.parent.toString(), file.toString())) else exec(listOf(exe.toString(), file.toString()))
        return Outcome.Ok(Unit)
    }

    /** Starts the instance (Prism); for the other launchers opens the app, the user presses Play there. */
    fun launch(instance: GameInstance): Outcome<Boolean> = run {
        val exe = executable(instance.launcher) ?: return notInstalled(instance.launcher)
        if (instance.launcher == LauncherKind.PRISM) {
            // Prism forwards the request to an already running Prism, so this works whether it's open or not.
            exec(listOf(exe.toString(), "--launch", instance.root.fileName.toString()))
            Outcome.Ok(true)
        } else {
            open(instance.launcher)
            Outcome.Ok(false)
        }
    }

    private fun notInstalled(kind: LauncherKind) = Outcome.Failure(CoreError.Io(tr("${kind.displayName} isn't installed (or not where it usually is).", "${kind.displayName} ist nicht installiert (oder nicht am üblichen Ort).")))

    companion object {
        @Volatile private var cache: Pair<Long, List<ProcessView>>? = null

        /** The process list, reused for a second so many status checks don't each walk it. */
        fun liveProcesses(): List<ProcessView> {
            val now = System.currentTimeMillis()
            cache?.let { (at, list) -> if (now - at < 1_000) return list }
            return readProcesses().also { cache = now to it }
        }

        private fun readProcesses(): List<ProcessView> = ProcessHandle.allProcesses().toList().mapNotNull { h ->
            val info = runCatching { h.info() }.getOrNull() ?: return@mapNotNull null
            val cmd = info.command().orElse(null) ?: return@mapNotNull null
            ProcessView(cmd, info.arguments().map { it.toList() }.orElse(emptyList()))
        }
    }
}
