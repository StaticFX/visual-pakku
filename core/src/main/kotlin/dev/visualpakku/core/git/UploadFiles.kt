package dev.visualpakku.core.git

import dev.visualpakku.core.local.ModMetadata
import dev.visualpakku.core.share.ShareLicense
import dev.visualpakku.core.share.SharedFile
import dev.visualpakku.core.share.Sharing
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.dircache.DirCache
import org.eclipse.jgit.dircache.DirCacheEntry
import org.eclipse.jgit.lib.CommitBuilder
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevSort
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk

/**
 * The jars and zips an upload would put online (in the commits the remote doesn't have yet, not
 * already on it), what each states about sharing, and taking files out of those commits.
 */
internal object UploadFiles {
    private val sharingByBlob = ConcurrentHashMap<ObjectId, Pair<String, Sharing>>()

    private fun isArchive(path: String) = path.lowercase().let { it.endsWith(".jar") || it.endsWith(".zip") }

    /** Commits on HEAD the remote's branches don't have, oldest first. */
    private fun unpushed(repo: Repository, walk: RevWalk, remote: String): List<RevCommit> {
        val head = repo.resolve(Constants.HEAD) ?: return emptyList()
        walk.sort(RevSort.TOPO, true); walk.sort(RevSort.REVERSE, true)
        walk.markStart(walk.parseCommit(head))
        remoteTips(repo, remote).forEach { walk.markUninteresting(walk.parseCommit(it)) }
        return walk.toList()
    }

    private fun remoteTips(repo: Repository, remote: String): List<ObjectId> =
        repo.refDatabase.getRefsByPrefix("refs/remotes/$remote/").mapNotNull { r -> r.objectId?.takeIf { runCatching { repo.parseCommit(it) }.isSuccess } }

    private fun archives(repo: Repository, tree: ObjectId, into: MutableMap<ObjectId, String>) {
        TreeWalk(repo).use { tw ->
            tw.addTree(tree); tw.isRecursive = true
            while (tw.next()) if (isArchive(tw.pathString)) into.putIfAbsent(tw.getObjectId(0), tw.pathString)
        }
    }

    /** The jars / zips an upload of HEAD to [remote] would add, with what each states. */
    fun toPush(git: Git, remote: String, optedOut: (String) -> Boolean?): List<SharedFile> {
        val repo = git.repository
        val online = HashMap<ObjectId, String>()
        RevWalk(repo).use { w -> remoteTips(repo, remote).forEach { archives(repo, w.parseCommit(it).tree, online) } }
        val adding = LinkedHashMap<ObjectId, String>()
        RevWalk(repo).use { w -> unpushed(repo, w, remote).forEach { c -> archives(repo, c.tree, adding) } }
        return adding.filterKeys { it !in online }.map { (blob, path) ->
            val (sha1, sharing) = sharingByBlob.getOrPut(blob) { classify(repo, blob) }
            // CurseForge knows the file and its author opted out: that counts, whatever the jar says
            val declared = when (sharing) { is Sharing.NotShareable -> sharing.license; is Sharing.OpenLicense -> sharing.license }
            SharedFile(path, sha1, if (optedOut(sha1) == true) ShareLicense.classify(declared, allowDistribution = false) else sharing)
        }
    }

    private fun classify(repo: Repository, blob: ObjectId): Pair<String, Sharing> {
        val tmp = Files.createTempFile("vp-upload", ".jar")
        try {
            val md = MessageDigest.getInstance("SHA-1")
            repo.open(blob).openStream().use { input ->
                Files.newOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n); out.write(buf, 0, n) }
                }
            }
            val sha1 = md.digest().joinToString("") { "%02x".format(it) }
            return sha1 to ShareLicense.classify(ModMetadata.read(tmp)?.license)
        } finally { Files.deleteIfExists(tmp) }
    }

    /**
     * Takes [paths] out of every commit [remote] doesn't have yet (the files stay on disk), puts
     * them into .gitignore and commits that. Commits already online aren't touched. The same file
     * under another name in those commits (a copy, or the file after a rename) goes too: what's kept
     * local is the file, not just one path to it. Returns every path that was taken out.
     */
    fun keepLocal(git: Git, remote: String, paths: Set<String>, message: String): Set<String> {
        val repo = git.repository
        val branch = repo.branch
        val mapped = HashMap<ObjectId, ObjectId>()
        // the blobs at [paths] in any unpushed commit, then every path they appear at
        val blobs = HashSet<ObjectId>()
        RevWalk(repo).use { w ->
            for (c in unpushed(repo, w, remote)) TreeWalk(repo).use { tw ->
                tw.addTree(c.tree); tw.isRecursive = true
                while (tw.next()) if (tw.pathString in paths) blobs += tw.getObjectId(0)
            }
        }
        val removed = HashSet<String>(paths)
        repo.newObjectInserter().use { ins ->
            RevWalk(repo).use { w ->
                for (c in unpushed(repo, w, remote)) {
                    val dc = DirCache.newInCore()
                    val b = dc.builder()
                    TreeWalk(repo).use { tw ->
                        tw.addTree(c.tree); tw.isRecursive = true
                        while (tw.next()) {
                            if (tw.pathString in paths || tw.getObjectId(0) in blobs) { removed += tw.pathString; continue }
                            b.add(DirCacheEntry(tw.pathString).apply { fileMode = tw.getFileMode(0); setObjectId(tw.getObjectId(0)) })
                        }
                    }
                    b.finish()
                    val cb = CommitBuilder().apply {
                        setTreeId(dc.writeTree(ins))
                        setParentIds(c.parents.map { p -> mapped[p.id] ?: p.id })
                        author = c.authorIdent; committer = c.committerIdent
                        setEncoding(c.encoding); this.message = c.fullMessage
                    }
                    mapped[c.id] = ins.insert(cb)
                }
            }
            ins.flush()
        }
        val head = repo.resolve(Constants.HEAD)
        mapped[head]?.let { newHead ->
            repo.updateRef("refs/heads/$branch").apply { setNewObjectId(newHead); isForceUpdate = true }.update()
        }
        // the index follows the new commits; the files on disk stay as they are
        git.reset().setMode(ResetCommand.ResetType.MIXED).call()
        val ignore = git.repository.workTree.toPath().resolve(".gitignore")
        val existing = if (Files.exists(ignore)) Files.readString(ignore) else ""
        val lines = removed.sorted().map { "/$it" }.filter { it !in existing.lines() }
        if (lines.isNotEmpty()) Files.writeString(ignore, existing.let { if (it.isEmpty() || it.endsWith("\n")) it else it + "\n" } + lines.joinToString("\n") + "\n")
        git.add().addFilepattern(".gitignore").call()
        val who = repo.parseCommit(repo.resolve(Constants.HEAD)).committerIdent
        git.commit().setSign(false).setGpgConfig(org.eclipse.jgit.lib.GpgConfig(org.eclipse.jgit.lib.Config())).setMessage(message).setAuthor(who).setCommitter(who).call()
        return removed
    }
}
