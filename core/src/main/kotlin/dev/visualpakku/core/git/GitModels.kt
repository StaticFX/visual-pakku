package dev.visualpakku.core.git

/** An account on a Git host (GitHub, or a Gitea/Forgejo/GitLab server; [email] where the server tells it). */
data class GitHubUser(val login: String, val id: Long, val name: String?, val avatarUrl: String?, val email: String? = null) {
    /** GitHub's privacy-preserving commit email for this account. */
    val noreplyEmail: String get() = "$id+$login@users.noreply.github.com"
}

data class GitHubRepo(
    val fullName: String, val cloneUrl: String, val htmlUrl: String, val isPrivate: Boolean, val description: String?,
    /** Whether the signed-in user may push (owner, collaborator, org member with write access). */
    val canPush: Boolean = true,
)

/**
 * What's in a repository before linking a local pack to it, and how its pack compares to the local one.
 * Projects are matched by their Modrinth/CurseForge slugs (Pakku ids differ between separately made packs).
 */
data class RemotePack(
    val isEmpty: Boolean,
    val defaultBranch: String?,
    val packName: String? = null,
    val theirMods: Int = 0,
    val myMods: Int = 0,
    val same: Int = 0,
    val onlyTheirs: List<String> = emptyList(),
    val onlyMine: List<String> = emptyList(),
    val branches: List<String> = emptyList(),
)

/** First step of the device flow: the user enters [userCode] at [verificationUri]. */
data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val intervalSeconds: Int, val expiresInSeconds: Int)

/** Why push/pull can't continue. */
enum class GitProblem {
    /** The account may not push to this repository. */
    NO_PERMISSION,
    /** GitHub has commits the local branch doesn't, and the other way round. */
    DIVERGED,
    /** Pulling would conflict; nothing was changed. */
    CONFLICT,
}

enum class FileChange { ADDED, MODIFIED, REMOVED, UNTRACKED, CONFLICT }

data class GitCommit(val id: String, val message: String, val author: String, val timeEpochSeconds: Long)

data class GitStatus(
    val isRepo: Boolean,
    val branch: String? = null,
    val remoteUrl: String? = null,
    val changes: Map<String, FileChange> = emptyMap(),
    /** Commits not yet pushed / not yet pulled, relative to the remote branch as of the last fetch. */
    val ahead: Int = 0,
    val behind: Int = 0,
    val hasUpstream: Boolean = false,
    val recent: List<GitCommit> = emptyList(),
) {
    val isClean: Boolean get() = changes.isEmpty()
}

data class BranchInfo(
    val current: String,
    val local: List<String>,
    /** Branches that only exist on the remote (as of the last fetch). */
    val remoteOnly: List<String>,
)

/** After a reset to GitHub: the branch now checked out, and where unpushed commits were kept (if any). */
data class ResetResult(val branch: String, val backupBranch: String?)
