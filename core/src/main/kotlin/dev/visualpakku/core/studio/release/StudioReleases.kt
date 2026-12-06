package dev.visualpakku.core.studio.release

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.git.PackGit.Identity
import dev.visualpakku.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** A released version of a Studio project: its git tag, when, and the notes. */
data class Release(val version: String, val tag: String, val date: Long, val notes: String)

/** What changed in the pack's mods since a release, from the two lock files. */
data class ReleaseChanges(val added: List<String>, val removed: List<String>, val updated: List<String>, val otherFiles: Int) {
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && updated.isEmpty() && otherFiles == 0

    /** The changelog as Markdown, for the release notes. */
    fun markdown(): String = buildString {
        if (added.isNotEmpty()) { append(tr("### Added\n", "### Neu\n")); added.forEach { append("- $it\n") }; append("\n") }
        if (updated.isNotEmpty()) { append(tr("### Updated\n", "### Aktualisiert\n")); updated.forEach { append("- $it\n") }; append("\n") }
        if (removed.isNotEmpty()) { append(tr("### Removed\n", "### Entfernt\n")); removed.forEach { append("- $it\n") }; append("\n") }
        if (otherFiles > 0) append(tr("Configs and other files: $otherFiles changed.\n", "Configs und andere Dateien: $otherFiles geändert.\n"))
    }.trim()
}

/**
 * Releases of a Studio project: each is an annotated git tag "v<version>" in the project's repository
 * with the release notes as its message. The latest one is exported into the release folder, a plain
 * pack folder that the library shows and syncs to launchers; work in progress never gets there.
 */
object StudioReleases {
    fun releases(dir: Path): List<Release> = runCatching {
        if (!dir.resolve(".git").exists()) return emptyList()
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            RevWalk(repo).use { walk ->
                git.tagList().call().filter { it.name.removePrefix(Constants.R_TAGS).startsWith("v") }.mapNotNull { ref ->
                    val obj = walk.parseAny(ref.objectId)
                    val tag = obj as? org.eclipse.jgit.revwalk.RevTag
                    val commit = walk.parseCommit(ref.objectId)
                    val name = ref.name.removePrefix(Constants.R_TAGS)
                    Release(name.removePrefix("v"), name, (tag?.taggerIdent?.`when`?.time ?: commit.commitTime * 1000L), tag?.fullMessage?.trim() ?: "")
                }.sortedWith { a, b -> dev.visualpakku.core.compat.VersionRanges.compare(b.version, a.version).takeIf { it != 0 } ?: b.date.compareTo(a.date) }
            }
        }
    }.getOrDefault(emptyList())

    /** The next versions after [last]: patch, minor, major (semver-ish; "1.2" counts as 1.2.0). */
    fun suggestions(last: String?): List<String> {
        if (last == null) return listOf("1.0.0", "0.1.0")
        val p = last.split('.', '-', '+').take(3).map { it.toIntOrNull() ?: 0 } + List(3) { 0 }
        val (ma, mi, pa) = p
        return listOf("$ma.$mi.${pa + 1}", "$ma.${mi + 1}.0", "${ma + 1}.0.0")
    }

    /** What changed since [tag] (null: since nothing), comparing its lock file with the one on disk. */
    fun changesSince(dir: Path, tag: String?): ReleaseChanges {
        val now = runCatching { dir.resolve("pakku-lock.json").readText() }.getOrNull()
        val before = tag?.let { fileAt(dir, it, "pakku-lock.json") }
        val a = projects(before); val b = projects(now)
        val added = (b.keys - a.keys).map { b.getValue(it).first }.sorted()
        val removed = (a.keys - b.keys).map { a.getValue(it).first }.sorted()
        val updated = (a.keys intersect b.keys).filter { a.getValue(it).second != b.getValue(it).second }.map { b.getValue(it).first }.sorted()
        val other = tag?.let { changedFilesSince(dir, it).count { f -> f != "pakku-lock.json" && f != "pakku.json" } } ?: 0
        return ReleaseChanges(added, removed, updated, other)
    }

    /**
     * Releases [version]: writes it into pakku.json, applies [extraFiles] (module release hooks),
     * commits everything as "Release v<version>", tags it with [notes], and exports the tag into
     * [releaseDir] (replacing what was there).
     */
    suspend fun release(dir: Path, version: String, notes: String, who: Identity, extraFiles: Map<String, String?>, releaseDir: Path): Outcome<Release> = withContext(Dispatchers.IO) {
        try {
            val tagName = "v$version"
            val git = if (dir.resolve(".git").exists()) Git.open(dir.toFile()) else Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()
            git.use { g ->
                if (g.tagList().call().any { it.name == Constants.R_TAGS + tagName }) return@withContext Outcome.Failure(CoreError.Stale(
                    tr("Version $version was released already. Pick a new version.", "Version $version wurde schon veröffentlicht. Wähle eine neue Version.")))
                setVersion(dir, version)
                for ((rel, text) in extraFiles) {
                    // inside the project for real: a cloned project can contain links to anywhere
                    val f = dev.visualpakku.core.local.SafePaths.inside(dir, rel) ?: continue
                    if (dev.visualpakku.core.local.SafePaths.touchesGit(rel)) continue
                    if (text == null) Files.deleteIfExists(f) else dev.visualpakku.core.local.SafePaths.writeAtomically(f, text)
                }
                val ident = PersonIdent(who.name, who.email)
                g.add().addFilepattern(".").call()
                g.add().addFilepattern(".").setUpdate(true).call()
                // never read the user's signing settings: JGit can't handle e.g. gpg.format=ssh (like PackGit's commits)
                val noSigning = org.eclipse.jgit.lib.GpgConfig(org.eclipse.jgit.lib.Config())
                g.commit().setMessage("Release $tagName").setAuthor(ident).setCommitter(ident).setAllowEmpty(true).setSign(false).setGpgConfig(noSigning).call()
                g.tag().setName(tagName).setAnnotated(true).setMessage(notes.ifBlank { "Release $tagName" }).setTagger(ident).setSigned(false).setGpgConfig(noSigning).call()
            }
            export(dir, tagName, releaseDir)
            Outcome.Ok(releases(dir).first { it.tag == tagName })
        } catch (e: Exception) { dev.visualpakku.core.CoreLog.caught(e)
            Outcome.Failure(CoreError.Io(e.message ?: e.toString()))
        }
    }

    /** The files of [rev] (a tag) written into [into]: everything else there removed, so it's exactly that release. */
    fun export(dir: Path, rev: String, into: Path) {
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            val commit = RevWalk(repo).use { it.parseCommit(repo.resolve("$rev^{commit}")) }
            val written = mutableSetOf<Path>()
            Files.createDirectories(into)
            TreeWalk(repo).use { tw ->
                tw.addTree(commit.tree); tw.isRecursive = true
                while (tw.next()) {
                    val target = into.resolve(tw.pathString).normalize()
                    if (!target.startsWith(into)) continue
                    Files.createDirectories(target.parent)
                    Files.newOutputStream(target).use { out -> repo.open(tw.getObjectId(0)).copyTo(out) }
                    written.add(target)
                }
            }
            // what the release doesn't have anymore goes (the folder is only ever written by this)
            Files.walk(into).use { s -> s.sorted(Comparator.reverseOrder()).forEach { p ->
                if (p != into && Files.isRegularFile(p) && p !in written) Files.deleteIfExists(p)
                else if (p != into && Files.isDirectory(p) && Files.list(p).use { it.findFirst().isEmpty }) Files.deleteIfExists(p)
            } }
        }
    }

    private fun fileAt(dir: Path, rev: String, path: String): String? = runCatching {
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            val commit = RevWalk(repo).use { it.parseCommit(repo.resolve("$rev^{commit}")) }
            TreeWalk.forPath(repo, path, commit.tree)?.use { tw -> String(repo.open(tw.getObjectId(0)).bytes) }
        }
    }.getOrNull()

    /** Files that differ between [rev] and the working folder (committed or not). */
    private fun changedFilesSince(dir: Path, rev: String): Set<String> = runCatching {
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            val commit = RevWalk(repo).use { it.parseCommit(repo.resolve("$rev^{commit}")) }
            val inRelease = mutableMapOf<String, String>()
            TreeWalk(repo).use { tw -> tw.addTree(commit.tree); tw.isRecursive = true; while (tw.next()) inRelease[tw.pathString] = tw.getObjectId(0).name }
            val now = mutableMapOf<String, String>()
            Files.walk(dir).use { s -> s.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) && !dir.relativize(it).toString().startsWith(".git") }.forEach { f ->
                val rel = dir.relativize(f).toString().replace('\\', '/')
                now[rel] = org.eclipse.jgit.lib.ObjectInserter.Formatter().idFor(Constants.OBJ_BLOB, Files.readAllBytes(f)).name
            } }
            (inRelease.keys + now.keys).filter { inRelease[it] != now[it] }.toSet()
        }
    }.getOrDefault(emptySet())

    /** Project key → (name, file names) from a pakku-lock.json. */
    private fun projects(lock: String?): Map<String, Pair<String, String>> {
        if (lock == null) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(lock) as JsonObject }.getOrNull() ?: return emptyMap()
        return (root["projects"] as? JsonArray).orEmpty().mapNotNull { p ->
            val o = p as? JsonObject ?: return@mapNotNull null
            val id = (o["pakku_id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val name = (o["name"] as? JsonObject)?.values?.firstOrNull()?.jsonPrimitive?.content ?: id
            val files = (o["files"] as? JsonArray).orEmpty().mapNotNull { f -> ((f as? JsonObject)?.get("file_name") as? JsonPrimitive)?.content }.sorted().joinToString()
            id to (name to files)
        }.toMap()
    }

    /** pakku.json's "version", changed in place (nothing else in the file moves). */
    private fun setVersion(dir: Path, version: String) {
        val f = dir.resolve("pakku.json")
        if (!f.exists()) return
        val text = f.readText()
        val re = Regex("(\"version\"\\s*:\\s*)\"[^\"]*\"")
        val out = if (re.containsMatchIn(text)) re.replaceFirst(text, "$1\"${version.replace("\"", "")}\"")
            else text.replaceFirst("{", "{\n    \"version\": \"$version\",")
        f.writeText(out)
    }
}
