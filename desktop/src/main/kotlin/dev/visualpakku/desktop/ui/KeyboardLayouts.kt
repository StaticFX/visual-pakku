package dev.visualpakku.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.visualpakku.core.studio.options.Keybinds
import dev.visualpakku.desktop.i18n.tr
import java.util.Locale

/**
 * Keyboard layouts for drawing and naming keys. Minecraft stores keys by their place on a US keyboard
 * (GLFW's names): "key.keyboard.z" is the key left of X, which says Y on a German keyboard. A layout
 * only changes what a place is called, and on ISO keyboards adds the key left of Z and the tall Enter.
 */
enum class KbLayout(val iso: Boolean, private val relabel: Map<String, String>, private val typed: Map<Char, String> = emptyMap()) {
    US(false, emptyMap()),
    UK(true, mapOf("backslash" to "#", "world.2" to "\\", "right.alt" to "Alt Gr")),
    DE(true, mapOf(
        "grave.accent" to "^", "minus" to "ß", "equal" to "´", "y" to "Z", "z" to "Y", "left.bracket" to "Ü", "right.bracket" to "+",
        "semicolon" to "Ö", "apostrophe" to "Ä", "backslash" to "#", "slash" to "-", "world.2" to "<", "right.alt" to "Alt Gr",
    )),
    FR(true, mapOf(
        "grave.accent" to "²", "minus" to ")", "equal" to "=", "q" to "A", "w" to "Z", "a" to "Q", "z" to "W", "left.bracket" to "^",
        "right.bracket" to "$", "semicolon" to "M", "apostrophe" to "Ù", "backslash" to "*", "m" to ",", "comma" to ";", "period" to ":",
        "slash" to "!", "world.2" to "<", "right.alt" to "Alt Gr",
    ), typed = mapOf('&' to "1", 'é' to "2", '"' to "3", '\'' to "4", '(' to "5", '-' to "6", 'è' to "7", '_' to "8", 'ç' to "9", 'à' to "0"));

    val title: String get() = when (this) {
        US -> tr("English (US)", "Englisch (US)")
        UK -> tr("English (UK)", "Englisch (UK)")
        DE -> tr("German (QWERTZ)", "Deutsch (QWERTZ)")
        FR -> tr("French (AZERTY)", "Französisch (AZERTY)")
    }

    /** What the key at GLFW place [name] ("z", "semicolon") says on this layout; null: as on a US keyboard. */
    fun label(name: String): String? = relabel[name]

    /** The GLFW key a typed character comes from on this layout ("y" on QWERTZ -> "key.keyboard.z"). */
    fun keyFor(c: Char): String? {
        val ch = c.lowercaseChar()
        typed[ch]?.let { return "key.keyboard.$it" }
        relabel.entries.firstOrNull { (_, l) -> l.length == 1 && l.lowercase()[0] == ch }?.let { return "key.keyboard.${it.key}" }
        // a place this layout doesn't rename types what it says on a US keyboard
        if ((ch in 'a'..'z' || ch in '0'..'9') && relabel.values.none { it.length == 1 && it.lowercase()[0] == ch } &&
            relabel[ch.toString()] == null) return "key.keyboard.$ch"
        return null
    }

    companion object {
        /** The layout the system types with (the keyboard input locale, else the system language). */
        fun detect(): KbLayout {
            val loc = runCatching { java.awt.im.InputContext.getInstance()?.locale }.getOrNull() ?: Locale.getDefault()
            return when (loc.language) {
                "de" -> DE
                "fr" -> FR
                "en" -> if (loc.country in setOf("GB", "IE")) UK else US
                else -> US
            }
        }
    }
}

/** The layout keys are drawn and named with: chosen in the keyboard editor, or the system's. */
object KeyboardLayouts {
    /** The user's choice; null: follow the system. */
    var chosen by mutableStateOf<KbLayout?>(null)
        private set
    val detected: KbLayout by lazy { KbLayout.detect() }
    val active: KbLayout get() = chosen ?: detected
    private var save: (KbLayout?) -> Unit = {}

    /** Called once at startup with the stored choice and how to store a new one. */
    fun init(stored: String?, save: (KbLayout?) -> Unit) {
        chosen = stored?.let { s -> KbLayout.entries.firstOrNull { it.name == s } }
        this.save = save
    }

    fun choose(layout: KbLayout?) { chosen = layout; save(layout) }

    /** "key.keyboard.z" -> "Y" on QWERTZ; anything else as Keybinds names it. */
    fun keyLabel(key: String): String =
        key.removePrefix("key.keyboard.").takeIf { key.startsWith("key.keyboard.") }?.let { active.label(it) } ?: Keybinds.keyLabel(key)
}
