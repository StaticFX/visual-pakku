package dev.visualpakku.core.git

import dev.visualpakku.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Where an existing GitHub login was found. */
enum class LoginSource {
    GH_CLI, GIT_CREDENTIALS, DEVICE_FLOW, TOKEN;

    val displayName: String
        get() = when (this) {
            GH_CLI -> tr("GitHub CLI", "GitHub CLI")
            GIT_CREDENTIALS -> tr("Git credentials", "Git-Zugangsdaten")
            DEVICE_FLOW -> tr("Browser sign-in", "Browser-Anmeldung")
            TOKEN -> tr("Access token", "Zugriffstoken")
        }
}

data class FoundLogin(val source: LoginSource, val token: String)

/**
 * Reuses a GitHub login the user already has, so no OAuth app or client id is needed:
 * the GitHub CLI (`gh auth token`) and git's credential store (`git credential fill`:
 * macOS keychain, Git Credential Manager on Windows, …). Nothing is ever prompted for;
 * both commands run non-interactively with a short timeout.
 */
class ExistingLogins(
    private val run: (List<String>, String?) -> String? = ::runCommand,
    private val find: (String) -> String? = ::findExecutable,
) {
    suspend fun detect(): List<FoundLogin> = withContext(Dispatchers.IO) {
        coroutineScope {
            listOf(async { fromGhCli() }, async { fromGitCredentials() }).awaitAll().filterNotNull()
                .distinctBy { it.token }
        }
    }

    fun fromGhCli(): FoundLogin? {
        val gh = find("gh") ?: return null
        val token = run(listOf(gh, "auth", "token", "--hostname", "github.com"), null)?.trim()
        return token?.takeIf(::looksLikeToken)?.let { FoundLogin(LoginSource.GH_CLI, it) }
    }

    fun fromGitCredentials(): FoundLogin? {
        val git = find("git") ?: return null
        val out = run(listOf(git, "credential", "fill"), "protocol=https\nhost=github.com\n\n") ?: return null
        val token = parseCredential(out)
        return token?.takeIf(::looksLikeToken)?.let { FoundLogin(LoginSource.GIT_CREDENTIALS, it) }
    }

    companion object {
        /** `password=` line of git's credential protocol output. */
        fun parseCredential(output: String): String? =
            output.lineSequence().firstOrNull { it.startsWith("password=") }?.removePrefix("password=")?.trim()?.ifBlank { null }

        /** GitHub tokens (gho_, ghp_, github_pat_, ghu_, …) or classic 40-hex tokens; not plain passwords. */
        fun looksLikeToken(s: String): Boolean =
            s.isNotBlank() && !s.contains(' ') && (Regex("^(gh[opusr]_|github_pat_)[A-Za-z0-9_]+$").matches(s) || Regex("^[0-9a-f]{40}$").matches(s))

        private val isWindows = System.getProperty("os.name").lowercase().contains("win")

        /**
         * Finds a tool on PATH or in common install locations. Apps started from Finder don't get
         * the shell's PATH, so Homebrew and the default Windows locations are checked explicitly.
         */
        fun findExecutable(name: String): String? {
            val exe = if (isWindows) "$name.exe" else name
            val pathDirs = System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
            val extra = if (isWindows) listOf(
                System.getenv("ProgramFiles")?.let { "$it\\GitHub CLI" },
                System.getenv("ProgramFiles")?.let { "$it\\Git\\cmd" },
                System.getenv("LOCALAPPDATA")?.let { "$it\\Programs\\Git\\cmd" },
            ).filterNotNull() else listOf("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin")
            return (pathDirs + extra).asSequence().map { Path.of(it, exe) }
                .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }?.toString()
        }

        /** Runs a command non-interactively; returns stdout on exit code 0, else null. */
        fun runCommand(cmd: List<String>, stdin: String?): String? = runCatching {
            val pb = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD)
            pb.environment().apply {
                put("GIT_TERMINAL_PROMPT", "0")   // never ask for a username/password
                put("GCM_INTERACTIVE", "never")   // Git Credential Manager: no login windows
                put("GH_PROMPT_DISABLED", "1")
                put("GIT_ASKPASS", "")
                put("SSH_ASKPASS", "")
            }
            val p = pb.start()
            p.outputStream.use { out -> stdin?.let { out.write(it.toByteArray()) } }
            val output = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(8, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            output.takeIf { p.exitValue() == 0 }
        }.getOrNull()
    }
}
