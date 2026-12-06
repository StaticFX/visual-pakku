package dev.visualpakku.desktop.ui

import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.keybinds.KeybindSync
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.studio.StudioCatalog
import dev.visualpakku.core.studio.options.DefaultsLocation
import dev.visualpakku.core.studio.options.OptionsTxt
import dev.visualpakku.core.studio.options.PackDefaults
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import java.nio.file.Files

/**
 * The keybinds a pack ships to every player, in the files of the mod that applies them only on a
 * player's first start (YOSBR on Fabric/Quilt, Default Options elsewhere), so players keep their own.
 * Saving plans a change of those files; [stage] gets the files, a summary and the override entry.
 */
class ShippedKeybinds private constructor(
    val keys: PackDefaultKeys,
    private val existing: PackDefaults?,
    private val location: DefaultsLocation,
    private val loader: String?,
    private val stage: (Map<String, String?>, String, Pair<String, OverrideScope>) -> Unit,
) {
    /** Plans the shipped keybinds as exactly [binds]. [instance] lends the options file's data version when there's no file yet. */
    fun save(binds: Map<String, String>, instance: GameInstance?) {
        val base = existing?.takeIf { it.location == location }?.options?.copy() ?: OptionsTxt.parse(versionLine(instance))
        base.values.keys.filter { it.startsWith("key_") }.forEach(base::remove)
        // a modifier only where the game reads it (Forge/NeoForge); elsewhere "key:SHIFT" would leave the action unbound
        val modifiers = loader?.lowercase() in setOf("forge", "neoforge")
        binds.toSortedMap().forEach { (a, v) -> base["key_$a"] = if (modifiers) v else KeybindSync.split(v).first }
        val files = when {
            location == DefaultsLocation.DEFAULT_OPTIONS && existing?.location != location -> mapOf(location.keybindsPath!! to base.onlyKeybinds().text())
            else -> PackDefaults.files(location, base)
        }
        // YOSBR copies the whole options.txt: without the data version the game would throw it away
        if (location == DefaultsLocation.YOSBR && base.version == null) {
            throw IllegalStateException(tr("Start the game from the linked instance once first: the pack's options file needs its version.",
                "Starte das Spiel zuerst einmal aus der verknüpften Instanz: Die Options-Datei des Packs braucht ihre Version."))
        }
        stage(files, trn(binds.size, "1 keybind → ${keys.where}", "${binds.size} keybinds → ${keys.where}", "1 Keybind → ${keys.where}", "${binds.size} Keybinds → ${keys.where}"),
            PackDefaults.overrideFor(location))
    }

    private fun versionLine(instance: GameInstance?): String =
        instance?.gameDir?.resolve("options.txt")?.takeIf { Files.isRegularFile(it) }
            ?.let { runCatching { OptionsTxt.parse(Files.readString(it)).version }.getOrNull() }
            ?.let { "version:$it\n" } ?: ""

    companion object {
        fun of(id: PackId, details: PackDetails?, read: (String) -> String?,
               stage: (Map<String, String?>, String, Pair<String, OverrideScope>) -> Unit): ShippedKeybinds {
            val found = runCatching { PackDefaults.found(read) }.getOrDefault(emptyList())
            val projects = details?.projects.orEmpty()
            fun has(m: dev.visualpakku.core.studio.ModRequirement) = StudioCatalog.matches(m, projects, emptyMap()).isNotEmpty()
            val loader = details?.summary?.loaders?.firstOrNull()?.name
            // where they go: the mod the pack has, else the one that fits its loader
            val location = found.firstOrNull { it.location.respectsPlayers }?.location ?: when {
                has(PackDefaults.YOSBR_MOD) -> DefaultsLocation.YOSBR
                has(PackDefaults.DEFAULT_OPTIONS_MOD) -> DefaultsLocation.DEFAULT_OPTIONS
                else -> PackDefaults.locationOf(PackDefaults.suggestedMod(loader))
            }
            val existing = found.firstOrNull { it.location == location }
            val mod = if (location == DefaultsLocation.YOSBR) PackDefaults.YOSBR_MOD else PackDefaults.DEFAULT_OPTIONS_MOD
            val binds = existing?.options?.values?.filterKeys { it.startsWith("key_") }?.mapKeys { it.key.removePrefix("key_") }.orEmpty()
            return ShippedKeybinds(PackDefaultKeys(binds, mod.name.takeUnless { has(mod) }, location.keybindsPath ?: location.optionsPath, mod.name),
                existing, location, loader, stage)
        }
    }
}
