package dev.visualpakku.core.studio.options

import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.studio.ModRequirement

/** Where a pack keeps the options players start with. */
enum class DefaultsLocation(val optionsPath: String, val keybindsPath: String? = null) {
    /** options.txt in the pack's root: copied over the player's own file on every pack update. */
    ROOT("options.txt"),
    /** YOSBR: copied only when the player has no options.txt yet. */
    YOSBR("config/yosbr/options.txt"),
    /** Default Options: also only when missing; keybinds in their own file. */
    DEFAULT_OPTIONS("config/defaultoptions/options.txt", "config/defaultoptions/keybindings.txt");

    /** Players keep their own settings on updates. */
    val respectsPlayers: Boolean get() = this != ROOT
}

/** The pack's default options: where they are, and the file(s) as one model. */
data class PackDefaults(val location: DefaultsLocation, val options: OptionsTxt) {
    companion object {
        val YOSBR_MOD = ModRequirement("YOSBR", setOf("yosbr"), modrinth = "yosbr", curseforge = "yosbr", loaders = setOf("fabric", "quilt"))
        val DEFAULT_OPTIONS_MOD = ModRequirement("Default Options", setOf("defaultoptions"), modrinth = "default-options", curseforge = "default-options")

        /** The mod that keeps players' settings, for this loader: YOSBR on Fabric/Quilt, Default Options elsewhere. */
        fun suggestedMod(loader: String?): ModRequirement = if (loader in setOf("fabric", "quilt")) YOSBR_MOD else DEFAULT_OPTIONS_MOD

        fun locationOf(mod: ModRequirement) = if (mod == YOSBR_MOD) DefaultsLocation.YOSBR else DefaultsLocation.DEFAULT_OPTIONS

        /** Every place the pack has defaults in, the one that wins first (YOSBR / Default Options over the root file). */
        fun found(read: (String) -> String?): List<PackDefaults> = listOf(DefaultsLocation.YOSBR, DefaultsLocation.DEFAULT_OPTIONS, DefaultsLocation.ROOT).mapNotNull { loc ->
            val options = read(loc.optionsPath)
            val keys = loc.keybindsPath?.let(read)
            if (options == null && keys == null) null
            else PackDefaults(loc, merge(options, keys))
        }

        /** Default Options' keybindings.txt lines are options.txt key lines; one model for both. */
        private fun merge(options: String?, keys: String?): OptionsTxt {
            val o = OptionsTxt.parse(options ?: "")
            keys?.let { OptionsTxt.parse(it).values.forEach { (k, v) -> if (k.startsWith("key_")) o[k] = v } }
            return o
        }

        /** The files that hold [options] at [location] (Default Options splits off the keybinds). */
        fun files(location: DefaultsLocation, options: OptionsTxt): Map<String, String> = when (location) {
            DefaultsLocation.DEFAULT_OPTIONS -> mapOf(location.optionsPath to options.withoutKeybinds().text(), location.keybindsPath!! to options.onlyKeybinds().text())
            else -> mapOf(location.optionsPath to options.text())
        }

        /**
         * Moves defaults from [from] to [to]: the new files written, the old ones deleted. YOSBR and
         * Default Options are client mods' configs: listed as client overrides.
         */
        fun move(from: PackDefaults, to: DefaultsLocation): Map<String, String?> {
            val old = buildMap<String, String?> { put(from.location.optionsPath, null); from.location.keybindsPath?.let { put(it, null) } }
            return old + files(to, from.options)
        }

        fun overrideFor(location: DefaultsLocation): Pair<String, OverrideScope> = when (location) {
            DefaultsLocation.ROOT -> "options.txt" to OverrideScope.CLIENT
            else -> "config" to OverrideScope.COMMON
        }
    }
}
