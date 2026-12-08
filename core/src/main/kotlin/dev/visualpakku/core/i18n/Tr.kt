package dev.visualpakku.core.i18n

/**
 * English-first messages for core (errors, warnings, step labels). The desktop app sets [german]
 * when the user switches the language; core itself has no UI dependency.
 */
object CoreLanguage {
    @Volatile var german: Boolean = false
    /** How the texts ([S]) ask for the language. The app swaps in a reader of its UI state, so every
     *  screen showing a text redraws when the language changes. */
    @Volatile var isGerman: () -> Boolean = { german }
    fun de(): Boolean = isGerman()
}

/** For texts built at runtime only; everything the app shows lives in strings.*.properties as [S]. */
fun tr(en: String, de: String): String = if (CoreLanguage.de()) de else en

fun trn(n: Int, enOne: String, enMany: String, deOne: String, deMany: String): String =
    if (n == 1) tr(enOne, deOne) else tr(enMany, deMany)
