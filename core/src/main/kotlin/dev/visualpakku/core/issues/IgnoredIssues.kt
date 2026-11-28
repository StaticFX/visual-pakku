package dev.visualpakku.core.issues

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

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

    fun file(packDir: Path): Path = packDir.resolve(".visualpakku").resolve("ignored-issues.json")

    fun read(packDir: Path): List<IgnoredIssue> {
        val f = file(packDir)
        if (!f.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<IgnoredIssue>>(f.readText()) }.getOrDefault(emptyList())
    }

    suspend fun write(packDir: Path, list: List<IgnoredIssue>) = withContext(Dispatchers.IO) {
        val f = file(packDir)
        if (list.isEmpty()) { f.deleteIfExists(); return@withContext }
        f.parent.createDirectories()
        val tmp = f.resolveSibling("ignored-issues.json.tmp")
        tmp.writeText(json.encodeToString(list.distinctBy { it.key }.sortedBy { it.title.lowercase() }) + "\n")
        tmp.moveTo(f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    suspend fun ignore(packDir: Path, issue: PackIssue, now: Long = System.currentTimeMillis()): List<IgnoredIssue> =
        (read(packDir).filterNot { it.key == issue.key } + IgnoredIssue(issue.key, issue.title, now)).also { write(packDir, it) }

    suspend fun restore(packDir: Path, key: String): List<IgnoredIssue> =
        read(packDir).filterNot { it.key == key }.also { write(packDir, it) }
}
