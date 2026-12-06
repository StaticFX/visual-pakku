package dev.visualpakku.core.debug

import dev.visualpakku.core.compat.ModInfo
import dev.visualpakku.core.compat.ModMetadata
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * Switching mods in an instance off and on for debugging, the way launchers do it: `x.jar` becomes
 * `x.jar.disabled` and back. Nothing is deleted. The mods Visual Pakku switched off are remembered in
 * `<instance>/.visualpakku/switched-off.json`, so they can all be switched back on in one go without
 * touching mods someone switched off in the launcher.
 */
object ModSwitches {
    const val SUFFIX = ".disabled"
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    /** One jar in `mods/`. [file] is the name without `.disabled`. */
    data class InstalledMod(
        val file: String,
        val name: String,
        val on: Boolean,
        /** The mod ids this jar provides (its own, `provides`, and mods bundled inside it). */
        val ids: Set<String>,
        /** Mod ids it can't start without. */
        val needs: Set<String>,
        /** Switched off here (not in the launcher). */
        val offHere: Boolean = false,
    )

    @Serializable private data class Remembered(val files: List<String> = emptyList())

    private fun mods(gameDir: Path) = gameDir.resolve("mods")
    private fun memory(gameDir: Path) = gameDir.resolve(".visualpakku/switched-off.json")

    fun remembered(gameDir: Path): Set<String> = runCatching {
        memory(gameDir).takeIf { it.exists() }?.let { json.decodeFromString<Remembered>(it.readText()).files.toSet() }
    }.getOrNull().orEmpty()

    private fun remember(gameDir: Path, files: Set<String>) {
        val f = memory(gameDir)
        if (files.isEmpty()) { Files.deleteIfExists(f); return }
        Files.createDirectories(f.parent)
        Files.writeString(f, json.encodeToString(Remembered(files.sorted())))
    }

    /**
     * All mod jars of the instance, on and off, sorted by name. With [metadata] it reads every jar (names,
     * ids, dependencies; call it off the UI thread); without, only the file names, at once.
     */
    fun list(gameDir: Path, metadata: Boolean = true): List<InstalledMod> {
        val dir = mods(gameDir)
        if (!dir.isDirectory()) return emptyList()
        val here = remembered(gameDir)
        return dir.listDirectoryEntries().filter { p ->
            p.isRegularFile() && !p.name.startsWith(".") && (p.name.endsWith(".jar") || p.name.endsWith(".jar$SUFFIX"))
        }.map { p ->
            val on = !p.name.endsWith(SUFFIX)
            val file = p.name.removeSuffix(SUFFIX)
            val infos = if (metadata) ModMetadata.read(p) else emptyList()
            val name = (if (metadata) dev.visualpakku.core.local.ModMetadata.read(p)?.name else null) ?: infos.firstOrNull()?.id ?: file.removeSuffix(".jar")
            InstalledMod(file, name, on, idsOf(infos), needsOf(infos), offHere = !on && file in here)
        }
            // a jar that is there twice (x.jar and x.jar.disabled): the one that loads counts
            .sortedBy { !it.on }.distinctBy { it.file }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.file }))
    }

    internal fun idsOf(infos: List<ModInfo>): Set<String> {
        fun all(i: ModInfo): List<String> = listOf(i.id) + i.provides + i.bundled.flatMap(::all)
        return infos.flatMap(::all).map { it.lowercase() }.toSet()
    }

    internal fun needsOf(infos: List<ModInfo>): Set<String> {
        val own = idsOf(infos)
        return infos.flatMap { it.dependencies }.filter { it.mandatory && !it.incompatible }.map { it.modId.lowercase() }
            .filter { it !in ModMetadata.PLATFORM_IDS && it !in own }.toSet()
    }

    /**
     * The mods that stop working when [off] are switched off: they need an id that only a switched-off
     * mod provides. Follows the chain (A needs B needs C). Mods already missing something before are not counted.
     */
    fun dependents(mods: List<InstalledMod>, off: Set<String>): List<InstalledMod> {
        val gone = off.toMutableSet()
        while (true) {
            val provided = mods.filter { it.on && it.file !in gone }.flatMap { it.ids }.toSet()
            val goneIds = mods.filter { it.file in gone }.flatMap { it.ids }.toSet()
            val broken = mods.filter { m -> m.on && m.file !in gone && m.needs.any { it !in provided && it in goneIds } }
            if (broken.isEmpty()) break
            gone += broken.map { it.file }
        }
        return mods.filter { it.file in gone && it.file !in off }
    }

    /** The switched-off mods [on] need to start, following the chain. */
    fun requirements(mods: List<InstalledMod>, on: Set<String>): List<InstalledMod> {
        val coming = on.toMutableSet()
        while (true) {
            val provided = mods.filter { it.on || it.file in coming }.flatMap { it.ids }.toSet()
            val missing = mods.filter { it.file in coming }.flatMap { it.needs }.filter { it !in provided }.toSet()
            val add = mods.filter { m -> !m.on && m.file !in coming && m.ids.any { it in missing } }
            if (add.isEmpty()) break
            coming += add.map { it.file }
        }
        return mods.filter { it.file in coming && it.file !in on }
    }

    /** Mods that are on but miss something they need (e.g. switched off in the launcher). */
    fun broken(mods: List<InstalledMod>): List<Pair<InstalledMod, Set<String>>> {
        val provided = mods.filter { it.on }.flatMap { it.ids }.toSet()
        return mods.filter { it.on }.mapNotNull { m -> (m.needs - provided).takeIf { it.isNotEmpty() }?.let { m to it } }
    }

    data class Result(val switched: List<String>, val failed: List<String>)

    /** Renames the jars [files] (names without `.disabled`) on or off. Files that are already so are skipped. */
    fun set(gameDir: Path, files: Collection<String>, on: Boolean): Result {
        val dir = mods(gameDir).normalize()
        val switched = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (file in files) {
            val jar = dir.resolve(file).normalize()
            val off = dir.resolve(file + SUFFIX).normalize()
            if (jar.parent != dir || !file.endsWith(".jar")) { failed += file; continue }
            val (from, to) = if (on) off to jar else jar to off
            if (!from.exists() || to.exists()) continue
            runCatching { Files.move(from, to) }.onSuccess { switched += file }.onFailure { failed += file }
        }
        val here = remembered(gameDir)
        remember(gameDir, if (on) here - (files.toSet() - failed.toSet()) else here + switched)
        return Result(switched, failed)
    }

    /** Switches back on everything switched off here. */
    fun reset(gameDir: Path): Result = set(gameDir, remembered(gameDir), on = true)
}
