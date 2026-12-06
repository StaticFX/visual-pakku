package dev.visualpakku.core.update

import dev.visualpakku.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.Properties
import kotlin.coroutines.coroutineContext
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream

/** The running app's version (from gradle.properties, baked in at build time). */
object AppVersion {
    val current: String by lazy {
        runCatching {
            AppVersion::class.java.getResourceAsStream("/dev/visualpakku/core/version.properties")!!.use { s ->
                Properties().apply { load(s) }.getProperty("version")
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.0"
    }
}

/** Semantic version: `1.2.3`, `v1.2.3`, `1.2.3-beta.1` (a pre-release sorts before its release). */
data class Version(val numbers: List<Int>, val preRelease: String?) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val c = numbers.getOrElse(i) { 0 }.compareTo(other.numbers.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return when {
            preRelease == other.preRelease -> 0
            preRelease == null -> 1
            other.preRelease == null -> -1
            else -> preRelease.compareTo(other.preRelease)
        }
    }

    override fun toString() = numbers.joinToString(".") + (preRelease?.let { "-$it" } ?: "")

    companion object {
        fun parse(text: String): Version? {
            val core = text.trim().removePrefix("v").removePrefix("V")
            val main = core.substringBefore('-').substringBefore('+')
            val numbers = main.split('.').map { it.toIntOrNull() ?: return null }
            if (numbers.isEmpty()) return null
            val pre = core.substringAfter('-', "").substringBefore('+').ifBlank { null }
            return Version(numbers, pre)
        }
    }
}

/** Which installer fits this computer. */
enum class UpdatePlatform(val label: String) {
    MAC_ARM("mac-arm64"), MAC_INTEL("mac-x64"),
    WINDOWS("windows-x64"), WINDOWS_ARM("windows-arm64"),
    LINUX("linux-x64"), LINUX_ARM("linux-arm64"),
    OTHER("");

    val isMac: Boolean get() = this == MAC_ARM || this == MAC_INTEL
    val isWindows: Boolean get() = this == WINDOWS || this == WINDOWS_ARM
    val isLinux: Boolean get() = this == LINUX || this == LINUX_ARM

    companion object {
        fun current(): UpdatePlatform {
            val os = System.getProperty("os.name").lowercase()
            val arm = System.getProperty("os.arch").lowercase().let { it == "aarch64" || it == "arm64" }
            return when {
                os.contains("mac") -> if (arm) MAC_ARM else MAC_INTEL
                os.contains("win") -> if (arm) WINDOWS_ARM else WINDOWS
                os.contains("linux") -> if (arm) LINUX_ARM else LINUX
                else -> OTHER
            }
        }
    }
}

/** How this copy of Visual Pakku was installed: decides which file an update uses and how it's applied. */
enum class InstallKind {
    /** macOS app bundle. */
    MAC_APP,
    /** Windows, per-user Inno Setup install (no admin prompt). */
    WINDOWS_SETUP,
    /** Windows MSI (1.0/1.1 installs, per machine). */
    WINDOWS_MSI,
    LINUX_APPIMAGE, LINUX_DEB, LINUX_RPM,
    /** Running from source (gradle run): updates only via the release page. */
    DEV;

    companion object {
        fun current(platform: UpdatePlatform = UpdatePlatform.current(), env: (String) -> String? = System::getenv): InstallKind {
            val appPath = System.getProperty("jpackage.app-path") ?: return if (platform.isLinux && env("APPIMAGE") != null) LINUX_APPIMAGE else DEV
            return when {
                platform.isMac -> MAC_APP
                platform.isWindows -> if ("\\AppData\\Local\\Programs\\" in appPath || appPath.contains("/AppData/Local/Programs/")) WINDOWS_SETUP else WINDOWS_MSI
                platform.isLinux -> when {
                    env("APPIMAGE") != null -> LINUX_APPIMAGE
                    java.io.File("/usr/bin/dpkg").exists() -> LINUX_DEB
                    else -> LINUX_RPM
                }
                else -> DEV
            }
        }
    }
}

data class UpdateAsset(val name: String, val url: String, val size: Long, val sha256: String?)

data class AvailableUpdate(
    val version: String,
    val title: String,
    /** Release notes (Markdown as written on GitHub). */
    val notes: String,
    val pageUrl: String,
    /** The installer for this computer; null if the release has none (then: open [pageUrl]). */
    val asset: UpdateAsset?,
)

class UpdateException(message: String) : Exception(message)

/**
 * Checks GitHub Releases for a newer version and downloads the matching installer.
 * Talks only to the public GitHub API without any account or personal data.
 */
class Updater(
    private val repo: String = REPO,
    private val current: String = AppVersion.current,
    private val platform: UpdatePlatform = UpdatePlatform.current(),
    private val apiBase: String = "https://api.github.com",
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL) // release assets redirect to a CDN
        .build()

    @Serializable private data class GhAsset(
        val name: String,
        @SerialName("browser_download_url") val url: String,
        val size: Long = 0,
        /** "sha256:<hex>", set by GitHub for newer uploads. */
        val digest: String? = null,
    )
    @Serializable private data class GhRelease(
        @SerialName("tag_name") val tag: String,
        val name: String? = null,
        val body: String? = null,
        @SerialName("html_url") val htmlUrl: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<GhAsset> = emptyList(),
    )

    /** The newest release if it's newer than this app, else null. */
    suspend fun check(): AvailableUpdate? {
        val release = json.decodeFromString<GhRelease>(get("$apiBase/repos/$repo/releases/latest", "application/vnd.github+json")
            ?: return null) // 404: no release published yet
        if (release.draft || release.prerelease) return null
        val latest = Version.parse(release.tag) ?: return null
        val mine = Version.parse(current) ?: return null
        if (latest <= mine) return null
        val asset = pickAsset(release.assets.map { it.name }, platform)?.let { name -> release.assets.first { it.name == name } }
        val sha = asset?.let { a ->
            a.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
                ?: release.assets.firstOrNull { it.name.equals("SHA256SUMS.txt", true) || it.name.equals("SHA256SUMS", true) }
                    ?.let { sums -> get(sums.url, "application/octet-stream")?.let { parseSums(it)[a.name] } }
        }
        return AvailableUpdate(
            version = latest.toString(),
            title = release.name?.takeIf { it.isNotBlank() } ?: "Visual Pakku $latest",
            notes = release.body.orEmpty().trim(),
            pageUrl = release.htmlUrl,
            asset = asset?.let { UpdateAsset(it.name, it.url, it.size, sha) },
        )
    }

    /**
     * Downloads [asset] into [dir], checking size and SHA-256 (when the release provides one).
     * Reuses an already downloaded, verified file.
     */
    suspend fun download(asset: UpdateAsset, dir: Path, onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }): Path = withContext(Dispatchers.IO) {
        dir.createDirectories()
        val target = dir.resolve(asset.name)
        if (target.exists() && verify(target, asset) == null) return@withContext target.also { onProgress(asset.size, asset.size) }
        val part = dir.resolve(asset.name + ".part")
        val request = HttpRequest.newBuilder(URI.create(asset.url)).timeout(Duration.ofMinutes(30))
            .header("User-Agent", USER_AGENT).header("Accept", "application/octet-stream").GET().build()
        val response = http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).await()
        if (response.statusCode() !in 200..299) {
            response.body().close()
            throw UpdateException(tr("Download failed (HTTP ${response.statusCode()})", "Download fehlgeschlagen (HTTP ${response.statusCode()})"))
        }
        val total = asset.size.takeIf { it > 0 } ?: response.headers().firstValueAsLong("Content-Length").orElse(-1)
        try {
            response.body().use { input ->
                Files.newOutputStream(part).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
            verify(part, asset)?.let { throw UpdateException(it) }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Throwable) {
            part.deleteIfExists()
            throw e
        }
        target
    }

    /** What [install] did. */
    enum class InstallResult {
        /** A helper installs the update once the app has quit, then starts the new version: quit now. */
        RESTARTING,
        /** The installer/package was opened for the user to finish (e.g. deb/rpm need root). */
        OPENED,
    }

    /**
     * Installs a downloaded update without the user going through an installer:
     * - macOS: a helper waits for the app to quit, replaces the .app bundle and opens the new one
     *   (falls back to opening the disk image if the bundle's folder isn't writable)
     * - Windows: the installer runs silently and relaunches the app (/RELAUNCH); the MSI with a progress bar
     * - Linux AppImage: a helper replaces the file and starts it; deb/rpm are opened in the software installer
     */
    fun install(file: Path, kind: InstallKind = InstallKind.current(platform)): InstallResult {
        val pid = ProcessHandle.current().pid()
        val appPath = System.getProperty("jpackage.app-path")
        val log = file.resolveSibling("update-install.log").toFile()
        fun detached(vararg cmd: String) = ProcessBuilder(*cmd).redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log)).start()
        when (kind) {
            InstallKind.MAC_APP -> {
                val bundle = appPath?.substringBefore(".app/")?.let { java.io.File("$it.app") }
                if (bundle == null || !bundle.parentFile.canWrite()) {
                    ProcessBuilder("open", file.toString()).start(); return InstallResult.OPENED
                }
                val script = file.resolveSibling("install-update.sh").toFile()
                script.writeText(MAC_SCRIPT); script.setExecutable(true)
                detached("/usr/bin/nohup", "/bin/bash", script.path, pid.toString(), file.toString(), bundle.path)
                return InstallResult.RESTARTING
            }
            InstallKind.WINDOWS_SETUP -> {
                detached(file.toString(), "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS", "/RELAUNCH")
                return InstallResult.RESTARTING
            }
            InstallKind.WINDOWS_MSI -> {
                val exe = appPath ?: throw UpdateException(tr("Can't find the installed app.", "Die installierte App wurde nicht gefunden."))
                detached("cmd", "/c", "start \"\" /wait msiexec /i \"$file\" /passive & start \"\" \"$exe\"")
                return InstallResult.RESTARTING
            }
            InstallKind.LINUX_APPIMAGE -> {
                val target = System.getenv("APPIMAGE") ?: throw UpdateException(tr("Can't find the AppImage.", "Das AppImage wurde nicht gefunden."))
                val script = file.resolveSibling("install-update.sh").toFile()
                script.writeText(APPIMAGE_SCRIPT); script.setExecutable(true)
                detached("/usr/bin/nohup", "/bin/bash", script.path, pid.toString(), file.toString(), target)
                return InstallResult.RESTARTING
            }
            InstallKind.LINUX_DEB, InstallKind.LINUX_RPM -> {
                ProcessBuilder("xdg-open", file.toString()).start(); return InstallResult.OPENED
            }
            InstallKind.DEV -> throw UpdateException(tr("This copy runs from source code. Update it with git.", "Diese Kopie läuft aus dem Quellcode. Aktualisiere sie mit git."))
        }
    }

    /** Back-compat for callers that only open the installer. */
    fun openInstaller(file: Path) { install(file) }

    /** Null if fine, else why not. */
    private fun verify(file: Path, asset: UpdateAsset): String? {
        if (asset.size > 0 && file.fileSize() != asset.size) return tr("The download is incomplete. Please try again.", "Der Download ist unvollständig. Bitte erneut versuchen.")
        val expected = asset.sha256?.lowercase() ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; digest.update(buf, 0, n) } }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return if (actual == expected) null
        else tr("The download doesn't match its checksum and was discarded.", "Der Download passt nicht zur Prüfsumme und wurde verworfen.")
    }

    /** Body of a GET, or null on 404. */
    private suspend fun get(url: String, accept: String): String? = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
            .header("User-Agent", USER_AGENT).header("Accept", accept).GET().build()
        val response = http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        when (response.statusCode()) {
            in 200..299 -> response.body()
            404 -> null
            403, 429 -> throw UpdateException(tr("GitHub is rate limiting update checks right now. Try again later.",
                "GitHub begrenzt Update-Prüfungen gerade. Später erneut versuchen."))
            else -> throw UpdateException(tr("Update check failed (HTTP ${response.statusCode()})", "Update-Prüfung fehlgeschlagen (HTTP ${response.statusCode()})"))
        }
    }

    companion object {
        /** Waits for the app to quit, swaps the bundle from the disk image, opens the new version. */
        internal val MAC_SCRIPT = """
            #!/bin/bash
            pid="${'$'}1"; dmg="${'$'}2"; target="${'$'}3"
            for i in ${'$'}(seq 1 300); do kill -0 "${'$'}pid" 2>/dev/null || break; sleep 0.2; done
            mnt="${'$'}(mktemp -d)"
            hdiutil attach -nobrowse -readonly -mountpoint "${'$'}mnt" "${'$'}dmg" >/dev/null || { open "${'$'}dmg"; exit 1; }
            new="${'$'}(ls -d "${'$'}mnt"/*.app | head -1)"
            rm -rf "${'$'}target.new" && ditto "${'$'}new" "${'$'}target.new"
            hdiutil detach -quiet "${'$'}mnt"
            if [ -d "${'$'}target.new" ]; then
              rm -rf "${'$'}target.old"; mv "${'$'}target" "${'$'}target.old" && mv "${'$'}target.new" "${'$'}target" && rm -rf "${'$'}target.old"
              xattr -dr com.apple.quarantine "${'$'}target" 2>/dev/null
            fi
            [ -n "${'$'}VP_UPDATE_NO_OPEN" ] || open "${'$'}target"
        """.trimIndent() + "\n"

        /** Waits for the app to quit, replaces the AppImage, starts it. */
        internal val APPIMAGE_SCRIPT = """
            #!/bin/bash
            pid="${'$'}1"; new="${'$'}2"; target="${'$'}3"
            for i in ${'$'}(seq 1 300); do kill -0 "${'$'}pid" 2>/dev/null || break; sleep 0.2; done
            cp "${'$'}new" "${'$'}target.new" && chmod +x "${'$'}target.new" && mv -f "${'$'}target.new" "${'$'}target"
            [ -n "${'$'}VP_UPDATE_NO_OPEN" ] || nohup "${'$'}target" >/dev/null 2>&1 &
        """.trimIndent() + "\n"

        const val REPO = "StaticFX/visual-pakku"
        const val RELEASES_URL = "https://github.com/$REPO/releases"
        private val USER_AGENT get() = "VisualPakku/${AppVersion.current} (update check)"

        /**
         * Installer names from the release workflow: `Visual-Pakku-<v>-<os>-<arch>.<ext>` (mac: dmg;
         * windows: exe, msi; linux: AppImage, deb, rpm). Falls back to the only one if unlabelled.
         */
        fun pickAsset(names: List<String>, platform: UpdatePlatform, kind: InstallKind = InstallKind.current(platform)): String? {
            fun String.l() = lowercase()
            val arm = listOf("arm64", "aarch64", "apple-silicon")
            val intel = listOf("x64", "x86_64", "amd64", "intel")
            val wanted = if (platform in setOf(UpdatePlatform.MAC_ARM, UpdatePlatform.WINDOWS_ARM, UpdatePlatform.LINUX_ARM)) arm else intel
            fun pick(ext: String): String? {
                val files = names.filter { it.l().endsWith(ext) }
                // never an installer for the wrong architecture; unlabelled ones only if there's exactly one
                return files.firstOrNull { n -> wanted.any { n.l().contains(it) } }
                    ?: files.singleOrNull()?.takeIf { n -> (arm + intel).none { n.l().contains(it) } }
            }
            return when {
                platform.isMac -> pick(".dmg")
                platform.isWindows -> if (kind == InstallKind.WINDOWS_MSI) pick(".msi") ?: pick(".exe") else pick(".exe") ?: pick(".msi")
                platform.isLinux -> when (kind) {
                    InstallKind.LINUX_DEB -> pick(".deb")
                    InstallKind.LINUX_RPM -> pick(".rpm")
                    else -> pick(".appimage")
                }
                else -> null
            }
        }

        /** `sha256sum` output: "<hex>  <name>" per line. */
        fun parseSums(text: String): Map<String, String> = text.lines().mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2 && parts[0].length == 64) parts[1].removePrefix("*") to parts[0].lowercase() else null
        }.toMap()
    }
}
