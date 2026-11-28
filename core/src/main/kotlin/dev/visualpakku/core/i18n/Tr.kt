package dev.visualpakku.core.i18n

/**
 * English-first messages for core (errors, warnings, step labels). The desktop app sets [german]
 * when the user switches the language; core itself has no UI dependency.
 */
object CoreLanguage {
    @Volatile var german: Boolean = false
}

fun tr(en: String, de: String): String = if (CoreLanguage.german) de else en

fun trn(n: Int, enOne: String, enMany: String, deOne: String, deMany: String): String =
    if (n == 1) tr(enOne, deOne) else tr(enMany, deMany)
