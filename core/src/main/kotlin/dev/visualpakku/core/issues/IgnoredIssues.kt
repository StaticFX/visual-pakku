package dev.visualpakku.core.issues

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import dev.visualpakku.core.local.SafePaths
import java.nio.file.Path
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readText

/** A problem the user chose to ignore (e.g. a dependency a mod declares wrongly). */
@Serializable
data class IgnoredIssue(
    /** [PackIssue.key]: stable across machines and languages (project ids come from the lockfile). */
    val key: String,
    /** The title when it was ignored, to show in the "ignored" list even if the wording changes. */
    val title: String,
    val ignoredAt: Long,
)

/**
 * Ignored problems live in the pack (`.visualpakku/ignored-issues.json`), so they're committed and
 * everyone working on the pack shares them.
 */
object IgnoredIssues {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun file(packDir: Path): Path = packDir.resolve(DIR).resolve(FILE)

    fun read(packDir: Path): List<IgnoredIssue> {
        val f = file(packDir)
        if (!f.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<IgnoredIssue>>(f.readText()) }.getOrDefault(emptyList())
    }

    /** Only inside the pack for real: a shared pack could make `.visualpakku` a link to somewhere else. */
    suspend fun write(packDir: Path, list: List<IgnoredIssue>) = withContext(Dispatchers.IO) {
        val f = SafePaths.require(packDir, "$DIR/$FILE")
        if (list.isEmpty()) { f.deleteIfExists(); return@withContext }
        SafePaths.writeAtomically(f, json.encodeToString(list.distinctBy { it.key }.sortedBy { it.title.lowercase() }) + "\n")
    }

    private const val DIR = ".visualpakku"
    private const val FILE = "ignored-issues.json"

    suspend fun ignore(packDir: Path, issue: PackIssue, now: Long = System.currentTimeMillis()): List<IgnoredIssue> =
        (read(packDir).filterNot { it.key == issue.key } + IgnoredIssue(issue.key, issue.title, now)).also { write(packDir, it) }

    suspend fun restore(packDir: Path, key: String): List<IgnoredIssue> =
        read(packDir).filterNot { it.key == key }.also { write(packDir, it) }
}
