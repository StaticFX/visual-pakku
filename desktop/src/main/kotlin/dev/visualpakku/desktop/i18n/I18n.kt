package dev.visualpakku.desktop.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.visualpakku.core.i18n.CoreLanguage

enum class Language(val code: String, val label: String) { EN("en", "English"), DE("de", "Deutsch") }

/** App language. A snapshot state, so every composable using [tr] recomposes when it changes. */
object I18n {
    private var current by mutableStateOf(Language.EN)
    // the texts (S) read the language through this, so a switch recomposes what shows them
    init { CoreLanguage.isGerman = { current == Language.DE } }
    var language: Language
        get() = current
        set(value) { current = value; CoreLanguage.german = value == Language.DE }
}

/**
 * For texts built at runtime only (tests, previews). The app's texts live in
 * core/src/main/i18n/strings.*.properties and are used as S.<key>.
 */
fun tr(en: String, de: String): String = if (I18n.language == Language.DE) de else en

/** Plural helper: trn(n, "1 mod", "$n mods", "1 Mod", "$n Mods"). */
fun trn(n: Int, enOne: String, enMany: String, deOne: String, deMany: String): String =
    if (n == 1) tr(enOne, deOne) else tr(enMany, deMany)
