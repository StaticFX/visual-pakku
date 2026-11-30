package dev.visualpakku.core.sync

import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.inputStream

internal object Hashing {
    /** A file's SHA-1; unchanged files come from [FileHashCache.shared] instead of being read again. */
    fun sha1(file: Path): String = FileHashCache.shared?.sha1(file) { digest("SHA-1", it) } ?: digest("SHA-1", file)

    fun digest(algorithm: String, file: Path): String {
        val md = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().hex()
    }

    fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}
