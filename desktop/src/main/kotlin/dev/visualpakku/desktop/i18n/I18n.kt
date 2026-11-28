package dev.visualpakku.desktop.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.visualpakku.core.i18n.CoreLanguage

enum class Language(val code: String, val label: String) { EN("en", "English"), DE("de", "Deutsch") }

/** App language. A snapshot state, so every composable using [tr] recomposes when it changes. */
object I18n {
    private var current by mutableStateOf(Language.EN)
    var language: Language
        get() = current
        set(value) { current = value; CoreLanguage.german = value == Language.DE }
}

/**
 * English-first translation: the English text is the source of truth and sits right in the code,
 * the German text next to it. Works in composables and in ViewModels (toasts) alike.
 */
fun tr(en: String, de: String): String = if (I18n.language == Language.DE) de else en

/** Plural helper: trn(n, "1 mod", "$n mods", "1 Mod", "$n Mods"). */
fun trn(n: Int, enOne: String, enMany: String, deOne: String, deMany: String): String =
    if (n == 1) tr(enOne, deOne) else tr(enMany, deMany)
