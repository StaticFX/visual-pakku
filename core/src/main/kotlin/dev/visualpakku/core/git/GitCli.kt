package dev.visualpakku.core.git

import dev.visualpakku.core.i18n.tr
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** How packs talk to their remote: picked per repo, or the app's default. */
enum class GitTransport {
    /** The installed git for SSH remotes and hosts without a token; the built-in one otherwise. */
    AUTO,
    /** Always the installed git: its SSH keys, credential helpers, proxy settings. */
    CLI,
    /** Always the built-in JGit with the token over HTTPS: no installed git needed. */
    BUILTIN;

    companion object {
        fun of(name: String?): GitTransport? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/**
 * The git installed on this computer, used for the network steps (fetch, push, ls-remote, clone)
 * when a pack goes over the user's own setup. Never waits for input: no terminal prompts, SSH in
 * batch mode (unless the user configured their own SSH command), stdin closed, and a timeout. A
 * missing login or an unknown host key is reported as a clear error instead.
 */
class GitCli(val executable: String, val version: String) {

    class Failure(message: String, val output: String) : Exception(message)

    /** Runs git with [args] in [dir]; returns its output, or throws [Failure] with a readable message. */
    fun run(dir: Path?, vararg args: String, timeoutSeconds: Long = 180): String {
        val pb = ProcessBuilder(listOf(executable) + args).redirectErrorStream(true)
            .redirectInput(ProcessBuilder.Redirect.from(File(if (isWindows) "NUL" else "/dev/null")))
        dir?.let { pb.directory(it.toFile()) }
        pb.environment().apply {
            put("GIT_TERMINAL_PROMPT", "0")
            put("GCM_INTERACTIVE", "auto")
            // SSH must never sit on a question; keep a user's own SSH command if they set one
            if (get("GIT_SSH_COMMAND").isNullOrBlank() && !hasOwnSshCommand(dir)) put("GIT_SSH_COMMAND", "ssh -o BatchMode=yes -o ConnectTimeout=15")
            put("LC_ALL", "C")   // English messages, so errors can be recognised
        }
        val p = pb.start()
        val out = StringBuilder()
        val reader = Thread { p.inputStream.bufferedReader().useLines { lines -> lines.forEach { synchronized(out) { out.appendLine(it) } } } }.apply { isDaemon = true; start() }
        if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            throw Failure(tr("git took too long and was stopped.", "git hat zu lange gebraucht und wurde abgebrochen."), out.toString())
        }
        reader.join(2000)
        val text = synchronized(out) { out.toString() }
        if (p.exitValue() != 0) throw Failure(explain(text), text)
        return text
    }

    /** `user.name` / `user.email` from the user's git config, if both are set. */
    fun identity(dir: Path?): PackGit.Identity? {
        val name = runCatching { run(dir, "config", "--get", "user.name", timeoutSeconds = 10).trim() }.getOrNull()
        val email = runCatching { run(dir, "config", "--get", "user.email", timeoutSeconds = 10).trim() }.getOrNull()
        return if (!name.isNullOrBlank() && !email.isNullOrBlank()) PackGit.Identity(name, email) else null
    }

    private fun hasOwnSshCommand(dir: Path?): Boolean = runCatching {
        val pb = ProcessBuilder(executable, "config", "--get", "core.sshCommand").redirectErrorStream(true)
        dir?.let { pb.directory(it.toFile()) }
        val p = pb.start()
        p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0 && p.inputStream.bufferedReader().readText().isNotBlank()
    }.getOrDefault(false)

    companion object {
        private val isWindows = System.getProperty("os.name").lowercase().contains("win")
        private val isMac = System.getProperty("os.name").lowercase().contains("mac")

        /** Is this remote reached over SSH ("git@host:o/r", "ssh://…")? */
        fun isSsh(url: String?): Boolean = url != null && (url.startsWith("ssh://") || Regex("^[\\w.-]+@[\\w.-]+:").containsMatchIn(url))

        /**
         * The installed git, or null. On macOS /usr/bin/git is only a stub that offers to install the
         * developer tools, so it counts only when those are installed.
         */
        fun detect(): GitCli? {
            val candidates = buildList {
                if (isMac) { add("/opt/homebrew/bin/git"); add("/usr/local/bin/git") }
                System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
                    .forEach { add(Path.of(it, if (isWindows) "git.exe" else "git").toString()) }
                if (isWindows) { add("C:\\Program Files\\Git\\cmd\\git.exe"); add("C:\\Program Files\\Git\\bin\\git.exe") }
                if (!isMac) add("/usr/bin/git")
            }.distinct()
            for (c in candidates) {
                val path = Path.of(c)
                if (!Files.isExecutable(path)) continue
                if (isMac && c == "/usr/bin/git" && !developerToolsInstalled()) continue
                val version = runCatching {
                    val p = ProcessBuilder(c, "--version").redirectErrorStream(true).start()
                    if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroyForcibly(); null }
                    else p.inputStream.bufferedReader().readText().trim().takeIf { p.exitValue() == 0 && it.startsWith("git version") }
                }.getOrNull() ?: continue
                return GitCli(c, version.removePrefix("git version").trim())
            }
            return null
        }

        private fun developerToolsInstalled(): Boolean = runCatching {
            val p = ProcessBuilder("/usr/bin/xcode-select", "-p").redirectErrorStream(true).start()
            p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)

        /** git's own output, turned into what to do about it. */
        fun explain(output: String): String {
            val o = output.lowercase()
            val host = Regex("(?:host key for |for host |to host |@)([\\w.-]+\\.[a-z]{2,})").find(output)?.groupValues?.get(1)
            return when {
                "host key verification failed" in o || "authenticity of host" in o ->
                    tr("SSH doesn't know ${host ?: "this server"} yet. Connect once in a terminal (ssh -T git@${host ?: "<server>"}) and accept it, then try again.",
                        "SSH kennt ${host ?: "diesen Server"} noch nicht. Verbinde dich einmal im Terminal (ssh -T git@${host ?: "<server>"}) und bestätige ihn, dann nochmal versuchen.")
                "permission denied (publickey" in o ->
                    tr("The server didn't accept your SSH key. Check that it's added to your account there and loaded (ssh-add).",
                        "Der Server hat deinen SSH-Key nicht akzeptiert. Prüfe, ob er dort in deinem Konto hinterlegt und geladen ist (ssh-add).")
                "terminal prompts disabled" in o || "could not read username" in o || "could not read password" in o ->
                    tr("Your git has no login for this server. Set one up in git (credential helper or SSH), or use HTTPS with a token in Settings.",
                        "Dein git hat keine Anmeldung für diesen Server. Richte eine in git ein (Credential-Helper oder SSH), oder nutze HTTPS mit Token in den Einstellungen.")
                "could not resolve host" in o -> tr("The server couldn't be reached (no network, or a wrong address).", "Der Server ist nicht erreichbar (kein Netz oder falsche Adresse).")
                else -> output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("hint:") }.lastOrNull { it.startsWith("fatal:") || it.startsWith("error:") || it.startsWith("!") }
                    ?.removePrefix("fatal: ")?.removePrefix("error: ") ?: output.trim().lines().lastOrNull().orEmpty()
            }
        }
    }
}
