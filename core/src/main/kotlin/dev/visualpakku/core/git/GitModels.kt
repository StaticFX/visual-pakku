package dev.visualpakku.core.git

data class GitHubUser(val login: String, val id: Long, val name: String?, val avatarUrl: String?) {
    /** GitHub's privacy-preserving commit email for this account. */
    val noreplyEmail: String get() = "$id+$login@users.noreply.github.com"
}

data class GitHubRepo(val fullName: String, val cloneUrl: String, val htmlUrl: String, val isPrivate: Boolean, val description: String?)

/** First step of the device flow: the user enters [userCode] at [verificationUri]. */
data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val intervalSeconds: Int, val expiresInSeconds: Int)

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
