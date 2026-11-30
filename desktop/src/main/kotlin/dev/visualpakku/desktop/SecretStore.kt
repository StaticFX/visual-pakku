package dev.visualpakku.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Where tokens live: the operating system's password store, never settings.json.
 * - macOS: the login keychain (`security`), service "Visual Pakku".
 * - Windows: a file in the app data, each value encrypted with DPAPI for the current user.
 * - Linux: the Secret Service (`secret-tool`), else a file only the user can read.
 * Values are cached after the first read, so asking again doesn't start a process.
 */
interface SecretStore {
    fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)

    companion object {
        const val GITHUB = "github"
        /** The token for a Git server that isn't GitHub, by its host name. */
        fun hostKey(host: String) = "host:${host.lowercase()}"

        fun forThisComputer(dataDir: Path): SecretStore {
            val os = System.getProperty("os.name").lowercase()
            val store = when {
                "mac" in os -> MacKeychain()
                "win" in os -> WindowsDpapiFile(dataDir.resolve("secrets.dat"))
                which("secret-tool") -> LinuxSecretTool()
                else -> PrivateFile(dataDir.resolve("secrets.properties"))
            }
            return Cached(store)
        }

        private fun which(cmd: String): Boolean = System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .any { Files.isExecutable(Path.of(it, cmd)) }
    }
}

private class Cached(private val inner: SecretStore) : SecretStore {
    private val cache = HashMap<String, String?>()
    @Synchronized override fun get(key: String): String? = cache.getOrPut(key) { runCatching { inner.get(key) }.getOrNull() }
    @Synchronized override fun set(key: String, value: String) { inner.set(key, value); cache[key] = value }
    @Synchronized override fun remove(key: String) { runCatching { inner.remove(key) }; cache[key] = null }
}

/** Runs a command; returns stdout and the exit code. [input] goes to stdin (so secrets never show up in `ps`). */
private fun exec(vararg cmd: String, input: String? = null): Pair<String, Int> {
    val p = ProcessBuilder(*cmd).redirectErrorStream(false).start()
    if (input != null) p.outputStream.bufferedWriter().use { it.write(input) } else p.outputStream.close()
    val out = p.inputStream.bufferedReader().readText()
    if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); error("${cmd.first()} didn't finish") }
    return out to p.exitValue()
}

private class MacKeychain : SecretStore {
    private val service = "Visual Pakku"
    override fun get(key: String): String? {
        val (out, code) = exec("/usr/bin/security", "find-generic-password", "-s", service, "-a", key, "-w")
        return if (code == 0) out.trimEnd('\n') else null
    }
    override fun set(key: String, value: String) {
        // interactive mode reads the command from stdin: the token is never a process argument
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val (_, code) = exec("/usr/bin/security", "-i", input = "add-generic-password -U -s ${q(service)} -a ${q(key)} -w ${q(value)}\n")
        check(code == 0) { "Couldn't save to the keychain" }
    }
    override fun remove(key: String) { exec("/usr/bin/security", "delete-generic-password", "-s", service, "-a", key) }
}

private class LinuxSecretTool : SecretStore {
    override fun get(key: String): String? {
        val (out, code) = exec("secret-tool", "lookup", "service", "visualpakku", "key", key)
        return if (code == 0 && out.isNotEmpty()) out.trimEnd('\n') else null
    }
    override fun set(key: String, value: String) {
        val (_, code) = exec("secret-tool", "store", "--label=Visual Pakku ($key)", "service", "visualpakku", "key", key, input = value)
        check(code == 0) { "Couldn't save to the Secret Service" }
    }
    override fun remove(key: String) { exec("secret-tool", "clear", "service", "visualpakku", "key", key) }
}

/** key=value lines; [encode]/[decode] turn a value into what's written and back. */
private open class PrivateFile(private val file: Path) : SecretStore {
    protected open fun encode(value: String): String = Base64.getEncoder().encodeToString(value.toByteArray())
    protected open fun decode(stored: String): String = String(Base64.getDecoder().decode(stored))

    private fun read(): java.util.Properties = java.util.Properties().apply { if (Files.exists(file)) Files.newInputStream(file).use(::load) }
    private fun write(p: java.util.Properties) {
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) {
            Files.createFile(file)
            runCatching { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------")) }
        }
        Files.newOutputStream(file).use { p.store(it, "Visual Pakku tokens") }
    }
    @Synchronized override fun get(key: String): String? = read().getProperty(key)?.let { runCatching { decode(it) }.getOrNull() }
    @Synchronized override fun set(key: String, value: String) = write(read().apply { setProperty(key, encode(value)) })
    @Synchronized override fun remove(key: String) = write(read().apply { remove(key) })
}

/** Only the same Windows user on the same computer can decrypt the values. */
private class WindowsDpapiFile(file: Path) : PrivateFile(file) {
    override fun encode(value: String): String =
        Base64.getEncoder().encodeToString(com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(value.toByteArray()))
    override fun decode(stored: String): String =
        String(com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(stored)))
}
