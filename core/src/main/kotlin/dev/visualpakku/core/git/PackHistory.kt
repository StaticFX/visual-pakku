package dev.visualpakku.core.git

import dev.visualpakku.core.changes.ProjectChange
import dev.visualpakku.core.changes.ProjectChangeKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevSort
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk
import org.eclipse.jgit.util.io.DisabledOutputStream

/** One commit in the history, with where to draw it in the graph and what it did to the pack. */
data class HistoryEntry(
    val id: String,
    val shortId: String,
    val subject: String,
    /** Message lines after the first, if any. */
    val body: String,
    val author: String,
    val authorEmail: String,
    val timeEpochSeconds: Long,
    val parents: List<String>,
    /** Local branches pointing here. */
    val branches: List<String>,
    /** Remote branches pointing here ("origin/main"). */
    val remoteBranches: List<String>,
    val isHead: Boolean,
    /** Reachable from a remote branch, i.e. on GitHub. */
    val pushed: Boolean,
    val graph: GraphRow,
    /** Part of the current branch (an ancestor of HEAD, or HEAD): it can be reset to. */
    val onCurrentBranch: Boolean = false,
    val changes: CommitChanges,
)

/**
 * The commit graph for one row: lanes are columns of the graph. [before] holds the commit each lane
 * is heading for at the top of the row, [after] at the bottom; the commit sits in lane [lane].
 */
data class GraphRow(val lane: Int, val before: List<String?>, val after: List<String?>) {
    val width: Int get() = maxOf(before.size, after.size, lane + 1)
}

/** What a commit changed, in pack terms. */
data class CommitChanges(
    val projects: List<ProjectChange> = emptyList(),
    /** Changed files other than the lockfile (configs, pakku.json, …). */
    val otherFiles: List<String> = emptyList(),
    /** The first commit: the pack was created with this many projects. */
    val createdWith: Int? = null,
) {
    fun count(kind: ProjectChangeKind) = projects.count { it.kind == kind }
}

internal object PackHistory {
    private const val LOCK = "pakku-lock.json"

    fun read(git: Git, max: Int): List<HistoryEntry> {
        val repo = git.repository
        if (repo.resolve(Constants.HEAD) == null) return emptyList()
        val refs = repo.refDatabase.refs
        val local = refs.filter { it.name.startsWith(Constants.R_HEADS) }
        val remote = refs.filter { it.name.startsWith(Constants.R_REMOTES) && !it.name.endsWith("/HEAD") }
        val head = repo.resolve(Constants.HEAD)

        val pushed = HashSet<ObjectId>()
        RevWalk(repo).use { w ->
            remote.forEach { r -> r.objectId?.let { runCatching { w.markStart(w.parseCommit(it)) } } }
            var n = 0
            for (c in w) { pushed += c.id.copy(); if (++n > 5000) break }
        }

        val mine = HashSet<ObjectId>()
        RevWalk(repo).use { w ->
            w.markStart(w.parseCommit(head))
            var n = 0
            for (c in w) { mine += c.id.copy(); if (++n > 5000) break }
        }

        val commits = RevWalk(repo).use { w ->
            w.sort(RevSort.TOPO, true)
            w.sort(RevSort.COMMIT_TIME_DESC, true)
            (local + remote).forEach { r -> r.objectId?.let { runCatching { w.markStart(w.parseCommit(it)) } } }
            w.markStart(w.parseCommit(head))
            w.take(max).toList()
        }

        val rows = layout(commits.map { it.name to it.parents.map { p -> p.name } })
        return commits.mapIndexed { i, c ->
            val lines = c.fullMessage.trim().lines()
            HistoryEntry(
                id = c.name, shortId = c.name.take(7),
                subject = lines.first(), body = lines.drop(1).joinToString("\n").trim(),
                author = c.authorIdent.name, authorEmail = c.authorIdent.emailAddress.orEmpty(),
                timeEpochSeconds = c.commitTime.toLong(),
                parents = c.parents.map { it.name },
                branches = local.filter { it.objectId == c.id }.map { Repository.shortenRefName(it.name) },
                remoteBranches = remote.filter { it.objectId == c.id }.map { Repository.shortenRefName(it.name) },
                isHead = c.id == head,
                pushed = c.id in pushed,
                graph = rows[i],
                onCurrentBranch = c.id in mine,
                changes = runCatching { changes(repo, c) }.getOrDefault(CommitChanges()),
            )
        }
    }

    /**
     * Lane assignment for a topologically sorted list (newest first) of (commit, parents).
     * Each lane waits for one commit; a commit takes the lane waiting for it (or a new one), hands it
     * to its first parent, and opens lanes for further parents of merges.
     */
    fun layout(commits: List<Pair<String, List<String>>>): List<GraphRow> {
        val lanes = mutableListOf<String?>()
        return commits.map { (id, parents) ->
            var lane = lanes.indexOf(id)
            if (lane < 0) {
                lane = lanes.indexOf(null).takeIf { it >= 0 } ?: lanes.size.also { lanes += null }
            }
            val before = lanes.toList() // a branch tip has nothing above it: its lane is null here
            // other lanes that were also waiting for this commit (branches joining) end here
            for (j in lanes.indices) if (j != lane && lanes[j] == id) lanes[j] = null
            lanes[lane] = parents.firstOrNull()
            for (p in parents.drop(1)) {
                if (p in lanes) continue
                val free = lanes.indexOf(null)
                if (free >= 0) lanes[free] = p else lanes += p
            }
            while (lanes.isNotEmpty() && lanes.last() == null) lanes.removeAt(lanes.lastIndex)
            GraphRow(lane, before, lanes.toList())
        }
    }

    private fun changes(repo: Repository, c: RevCommit): CommitChanges {
        val parent = c.parents.firstOrNull()?.let { p -> RevWalk(repo).use { it.parseCommit(p) } }
        val files = DiffFormatter(DisabledOutputStream.INSTANCE).use { f ->
            f.setRepository(repo)
            f.scan(parent?.tree, c.tree).map { if (it.changeType == org.eclipse.jgit.diff.DiffEntry.ChangeType.DELETE) it.oldPath else it.newPath }
        }
        val after = lockOf(repo, c)
        if (parent == null) return CommitChanges(otherFiles = files.filter { it != LOCK }, createdWith = after.size)
        if (LOCK !in files) return CommitChanges(otherFiles = files)
        val before = lockOf(repo, parent)
        val out = mutableListOf<ProjectChange>()
        for ((key, p) in after) {
            val o = before[key]
            when {
                o == null -> out += ProjectChange(ProjectChangeKind.ADDED, p.name, after = p.file, entryId = key, slug = p.slug)
                o.file != p.file -> out += ProjectChange(ProjectChangeKind.UPDATED, p.name, o.file, p.file, entryId = key, slug = p.slug)
                o.side != p.side -> out += ProjectChange(ProjectChangeKind.SIDE_CHANGED, p.name, o.side, p.side, entryId = key, slug = p.slug)
            }
        }
        for ((key, o) in before) if (key !in after) out += ProjectChange(ProjectChangeKind.REMOVED, o.name, before = o.file, entryId = key, slug = o.slug)
        return CommitChanges(out.sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() })), files.filter { it != LOCK })
    }

    /** What isn't saved yet, in pack terms: the working tree against the last saved version. */
    fun unsaved(git: Git): CommitChanges {
        val repo = git.repository
        val st = git.status().call()
        val files = (st.added + st.changed + st.modified + st.removed + st.missing + st.untracked).distinct().sorted()
        val head = repo.resolve(Constants.HEAD)?.let { id -> RevWalk(repo).use { it.parseCommit(id) } }
        val lockFile = repo.workTree.resolve(LOCK)
        if (LOCK !in files) return CommitChanges(otherFiles = files)
        val before = head?.let { lockOf(repo, it) }.orEmpty()
        val after = if (lockFile.isFile) parseLock(lockFile.readText()) else emptyMap()
        return CommitChanges(diff(before, after), files.filter { it != LOCK })
    }

    private fun diff(before: Map<String, LockEntry>, after: Map<String, LockEntry>): List<ProjectChange> {
        val out = mutableListOf<ProjectChange>()
        for ((key, p) in after) {
            val o = before[key]
            when {
                o == null -> out += ProjectChange(ProjectChangeKind.ADDED, p.name, after = p.file, entryId = key, slug = p.slug)
                o.file != p.file -> out += ProjectChange(ProjectChangeKind.UPDATED, p.name, o.file, p.file, entryId = key, slug = p.slug)
                o.side != p.side -> out += ProjectChange(ProjectChangeKind.SIDE_CHANGED, p.name, o.side, p.side, entryId = key, slug = p.slug)
            }
        }
        for ((key, o) in before) if (key !in after) out += ProjectChange(ProjectChangeKind.REMOVED, o.name, before = o.file, entryId = key, slug = o.slug)
        return out.sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() }))
    }

    /** The mod file names in the pack at commit [id] (from its lockfile); null when there is no such commit. */
    fun filesAt(git: Git, id: String): Set<String>? {
        val repo = git.repository
        val oid = repo.resolve(id) ?: return null
        val c = RevWalk(repo).use { it.parseCommit(oid) }
        return lockOf(repo, c).values.mapNotNull { it.file }.toSet()
    }

    private data class LockEntry(val name: String, val file: String?, val side: String?, val slug: String?)

    /** pakku-lock.json at a commit, by Pakku id (stable within a pack's history), else slug. */
    private fun lockOf(repo: Repository, c: RevCommit): Map<String, LockEntry> {
        val text = TreeWalk.forPath(repo, LOCK, c.tree)?.use { tw -> String(repo.open(tw.getObjectId(0)).bytes) } ?: return emptyMap()
        return parseLock(text)
    }

    private fun parseLock(text: String): Map<String, LockEntry> {
        val projects = runCatching { Json.parseToJsonElement(text).jsonObject["projects"] as? JsonArray }.getOrNull() ?: return emptyMap()
        return projects.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun first(key: String) = (o[key] as? JsonObject)?.values?.firstNotNullOfOrNull { (it as? JsonPrimitive)?.content }
            val key = (o["pakku_id"] as? JsonPrimitive)?.content ?: first("slug") ?: return@mapNotNull null
            val file = ((o["files"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("file_name")?.let { (it as? JsonPrimitive)?.content }
            key to LockEntry(first("name") ?: first("slug") ?: key, file, (o["side"] as? JsonPrimitive)?.content,
                (o["slug"] as? JsonObject)?.let { s -> ((s["modrinth"] ?: s.values.firstOrNull()) as? JsonPrimitive)?.content })
        }.toMap()
    }
}
