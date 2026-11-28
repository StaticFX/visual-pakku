package dev.visualpakku.core.net

import java.net.URI

object Urls {
    /** Characters that may appear in download URLs from lockfiles but not in a java.net.URI. */
    private val illegal = setOf(' ', '"', '<', '>', '[', ']', '^', '`', '{', '|', '}', '\\')

    /**
     * A URI for a download URL as platforms store it. Lockfiles contain raw file names in URLs
     * ("…/AE2 Molecular Assembler Plus-1.2.1.jar", "…-[NEOFORGE].jar"), which java.net.URI rejects.
     * Characters that aren't allowed in a URI are percent-encoded (UTF-8); existing escapes stay.
     */
    fun toUri(url: String): URI = URI(encodeIllegal(url))

    fun encodeIllegal(url: String): String = buildString {
        for (ch in url) {
            if (ch.code in 0x21..0x7E && ch !in illegal) append(ch)
            else ch.toString().toByteArray(Charsets.UTF_8).forEach { b -> append('%').append("%02X".format(b.toInt() and 0xFF)) }
        }
    }
}
