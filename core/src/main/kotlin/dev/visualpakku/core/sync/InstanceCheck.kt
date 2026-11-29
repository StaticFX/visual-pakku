package dev.visualpakku.core.sync

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.instances.GameInstance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

enum class CheckState {
    /** There, with the right content. */
    OK,
    /** Not there at all. */
    MISSING,
    /** There, but switched off in the launcher (`.disabled`). */
    DISABLED,
    /** A file with this name is there, but its content differs (e.g. replaced by hand). */
    DIFFERENT,
    /** Not there; another version of the same mod probably is ([CheckedFile.otherFile]). */
    OTHER_VERSION,
}

data class CheckedFile(
    val relPath: String,
    val label: String,
    val category: SyncCategory,
    val state: CheckState,
    /** For OTHER_VERSION: the file that's there instead. */
    val otherFile: String? = null,
    /** CurseForge blocks third-party downloads of this file: it has to be downloaded in the browser. */
    val needsBrowser: Boolean = false,
)

/** What an instance has compared to what the pack says it should have (mods, resource packs, shaders). */
data class InstanceCheckReport(
    val instanceName: String,
    val gameDir: Path,
    val files: List<CheckedFile>,
    /** Jars/zips in the instance that aren't part of the pack. */
    val extra: List<String>,
    /** Mods that are in the mods folder more than once. */
    val duplicates: List<InstanceDuplicate> = emptyList(),
) {
    fun of(state: CheckState) = files.filter { it.state == state }
    val ok: Int get() = files.count { it.state == CheckState.OK }
    val problems: List<CheckedFile> get() = files.filter { it.state != CheckState.OK }

    /** Plain text to share, e.g. in a chat with whoever is missing mods. */
    fun asText(packName: String): String = buildString {
        appendLine("$packName → $instanceName: $ok/${files.size} OK")
        for ((state, title) in listOf(
            CheckState.MISSING to "Missing", CheckState.OTHER_VERSION to "Other version", CheckState.DISABLED to "Disabled",
            CheckState.DIFFERENT to "Different content",
        )) {
            val list = of(state)
            if (list.isEmpty()) continue
            appendLine(); appendLine("$title (${list.size}):")
            list.forEach { f -> appendLine("- ${f.label}: ${f.relPath.substringAfterLast('/')}" + (f.otherFile?.let { " (has $it)" } ?: "")) }
        }
        if (extra.isNotEmpty()) { appendLine(); appendLine("Not in the pack (${extra.size}):"); extra.forEach { appendLine("- $it") } }
    }
}

/**
 * Compares an instance's files with the pack, independent of who put them there (Visual Pakku,
 * a launcher importing an .mrpack, or by hand). Configs aren't checked: players change them.
 */
object InstanceCheck {
    private val folders = listOf("mods", "resourcepacks", "shaderpacks")

    suspend fun check(packDir: Path, instance: GameInstance, manual: ManualDownloads? = null): Outcome<InstanceCheckReport> =
        when (val r = PakkuDesiredState.clientFiles(packDir, manual)) {
            is Outcome.Failure -> r
            is Outcome.Ok -> Outcome.Ok(compare(r.value, instance))
        }

    suspend fun compare(desired: List<DesiredFile>, instance: GameInstance): InstanceCheckReport = withContext(Dispatchers.IO) {
        val dir = instance.gameDir
        val wanted = desired.filter { it.category != SyncCategory.CONFIG }
        val present = folders.flatMap { f ->
            val d = dir.resolve(f)
            if (!d.isDirectory()) emptyList() else d.listDirectoryEntries().filter { it.isRegularFile() && !it.name.startsWith(".") }.map { "$f/${it.name}" }
        }.toSet()
        val wantedPaths = wanted.map { it.relPath }.toSet()
        val claimed = HashSet<String>()

        val files = wanted.map { w ->
            val path = dir.resolve(w.relPath)
            val needsBrowser = w.source is FileSource.Manual
            when {
                path.exists() -> {
                    claimed += w.relPath
                    val same = w.sha1 == null || sha1(path) == w.sha1.lowercase()
                    CheckedFile(w.relPath, w.label, w.category, if (same) CheckState.OK else CheckState.DIFFERENT)
                }
                "${w.relPath}.disabled" in present -> {
                    claimed += "${w.relPath}.disabled"
                    CheckedFile(w.relPath, w.label, w.category, CheckState.DISABLED)
                }
                else -> {
                    val other = otherVersionOf(w.relPath, present - wantedPaths - claimed)
                    if (other != null) claimed += other
                    CheckedFile(w.relPath, w.label, w.category, if (other != null) CheckState.OTHER_VERSION else CheckState.MISSING,
                        other?.substringAfterLast('/'), needsBrowser)
                }
            }
        }
        val extra = (present - wantedPaths - claimed).filter { p -> p.substringAfterLast('.').lowercase() in setOf("jar", "zip", "disabled") }.sorted()
        InstanceCheckReport(instance.name, dir, files.sortedWith(compareBy({ it.state.ordinal }, { it.label.lowercase() })), extra,
            InstanceDuplicates.find(dir))
    }

    /**
     * A file in the same folder that looks like another version of [relPath]: same name up to the
     * first version number ("sodium-neoforge-0.6.13.jar" vs "sodium-neoforge-0.6.9.jar").
     */
    fun otherVersionOf(relPath: String, candidates: Collection<String>): String? {
        val folder = relPath.substringBeforeLast('/')
        val stem = stem(relPath.substringAfterLast('/'))
        if (stem.length < 3) return null
        return candidates.filter { it.substringBeforeLast('/') == folder }.firstOrNull { stem(it.substringAfterLast('/')) == stem }
    }

    /** "Sodium-NeoForge-0.6.13+mc1.21.1.jar" -> "sodiumneoforge" (letters before the first version-ish digit). */
    internal fun stem(fileName: String): String {
        val base = fileName.removeSuffix(".disabled").substringBeforeLast('.')
        val cut = Regex("""[-_ +]v?\d""").find(base)?.range?.first ?: base.length
        return base.substring(0, cut).lowercase().filter { it.isLetter() }
    }

    private fun sha1(p: Path): String {
        val md = MessageDigest.getInstance("SHA-1")
        p.inputStream().use { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
