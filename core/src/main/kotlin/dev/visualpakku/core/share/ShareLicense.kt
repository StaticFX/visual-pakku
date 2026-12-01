package dev.visualpakku.core.share

import dev.visualpakku.core.i18n.tr

/**
 * What a file states about sharing it: an open license, or not (anything else, including no
 * license, a custom one, or an author who opted out on CurseForge). Only ever what the mod itself
 * declares; it can be wrong, and it's no judgement of ours.
 */
sealed interface Sharing {
    /** The text shown next to the file. */
    val label: String

    data class OpenLicense(val license: String) : Sharing {
        override val label: String get() = tr("open license ($license)", "offene Lizenz ($license)")
    }

    data class NotShareable(
        /** The license as the mod states it; null: it states none. */
        val license: String?,
        /** CurseForge says the author doesn't allow other apps to distribute the file. */
        val optedOut: Boolean = false,
    ) : Sharing {
        override val label: String get() = when {
            optedOut -> tr("According to CurseForge, its author doesn't allow sharing it outside CurseForge.",
                "Laut CurseForge erlaubt der Autor nicht, die Datei außerhalb von CurseForge zu teilen.")
            license == null -> tr("According to its own information (no license given), this mod doesn't allow sharing.",
                "Laut eigenen Angaben (keine Lizenz angegeben) erlaubt dieser Mod kein Teilen.")
            else -> tr("According to its own information (license: $license), this mod doesn't allow sharing.",
                "Laut eigenen Angaben (Lizenz: $license) erlaubt dieser Mod kein Teilen.")
        }
        /** Short form for lists: "All Rights Reserved", "no license", "opted out on CurseForge". */
        val short: String get() = when {
            optedOut -> tr("opted out on CurseForge", "auf CurseForge gesperrt")
            license == null -> tr("no license given", "keine Lizenz angegeben")
            else -> license
        }
    }
}

object ShareLicense {
    /**
     * [license] as the jar states it; [allowDistribution] from CurseForge where known. Open only when
     * every part of the license is one of the open licenses ("MIT OR Apache-2.0" is, "MIT (code), All
     * Rights Reserved (assets)" isn't), and CurseForge doesn't say otherwise.
     */
    fun classify(license: String?, allowDistribution: Boolean? = null): Sharing {
        val declared = license?.trim()?.takeIf { it.isNotEmpty() }
        if (allowDistribution == false) return Sharing.NotShareable(declared, optedOut = true)
        if (declared == null) return Sharing.NotShareable(null)
        return if (isOpen(declared)) Sharing.OpenLicense(declared) else Sharing.NotShareable(declared)
    }

    fun isOpen(license: String): Boolean {
        val joined = license.lowercase()
            .replace(Regex(""",\s*(version|v)\b"""), " $1")   // "Apache License, Version 2.0" is one license
        val parts = joined.split(Regex("""\s+(or|and|with)\s+|[,;/()&|+\[\]]""")).map(::normalize).filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.all { p -> OPEN.any { it.matches(p) } }
    }

    /** Lowercase, "-" and "_" as spaces, filler words dropped: "GNU GPL-3.0-or-later" → "gpl 3.0". */
    private fun normalize(part: String): String = part.lowercase()
        .replace(Regex("""[_\-]"""), " ")
        .replace(Regex("""\b(the|license|licence|licensed|version|only|or later|later|international|gnu|spdx|identifier)\b"""), " ")
        .replace(Regex("""v(?=\d)"""), " ")
        .replace(Regex("""\s+"""), " ").trim().trimEnd('.')

    private const val VER = """( ?\d(\.\d)*)?"""

    /** The open licenses, after [normalize]. */
    val OPEN: List<Regex> = listOf(
        "mit( 0)?", "expat",
        "apache$VER", "asl$VER",
        "0bsd", "bsd( [0-4] clause)?( (new|simplified|revised|modified))?", "(new|simplified|revised|modified) bsd",
        "mpl$VER", "mozilla public$VER",
        "l?gpl$VER", "agpl$VER", "(lesser |library |affero )?general public$VER",
        "cc0$VER", "public domain", "unlicense",
        "cc by$VER", "cc by sa$VER", "creative commons attribution( share ?alike)?$VER", "creative commons zero$VER",
        "zlib", "libpng", "isc", "eupl$VER", "classpath exception$VER",
    ).map { Regex(it) }
}
