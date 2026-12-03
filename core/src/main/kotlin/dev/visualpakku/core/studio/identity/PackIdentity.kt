package dev.visualpakku.core.studio.identity

import dev.visualpakku.core.configs.ConfigDoc
import dev.visualpakku.core.configs.ConfigFormat
import dev.visualpakku.core.studio.ModRequirement

/** The pack's name and version, as players should see them in crash reports, window titles, … */
data class Identity(val name: String, val version: String) {
    val full: String get() = listOf(name, version).filter { it.isNotBlank() }.joinToString(" ")
}

/** A mod that shows the pack's identity, and how to read and write it in its config. */
class IdentityTarget(
    val id: String,
    val modName: String,
    val requirement: ModRequirement,
    /** Where its config lives: the first existing of these, else [defaultPath]. */
    val paths: List<String>,
    val defaultPath: (loader: String?, mc: String?) -> String,
    /** What should be written, given the identity and whether BCC is in the pack too. */
    val fields: (path: String, identity: Identity, withBcc: Boolean) -> List<Field>,
    /** A whole new file, when the pack doesn't have one yet (the mod fills in the rest on first start). */
    val newFile: (path: String, identity: Identity, withBcc: Boolean) -> String,
)

/** One value in a config: [section] path + [key] → the text it should have. */
data class Field(val section: List<String>, val key: String, val value: String, val label: String)

enum class IdentityStatus { IN_SYNC, DIFFERS, FILE_MISSING, MOD_MISSING }

/** One target in this pack: its file, how it stands, and the file's text after syncing (null: nothing to write). */
data class TargetState(
    val target: IdentityTarget,
    val path: String,
    val status: IdentityStatus,
    /** What the file says now, per field label (null when the file or the field is missing). */
    val current: Map<String, String?>,
    val wanted: Map<String, String>,
    val synced: String?,
)

/**
 * Keeps the pack's name and version in the mods that show them: Better Compatibility Checker
 * (crash reports, the pack's version check), Crash Assistant and Custom Window Title. Edits only
 * those values in place, so comments and everything else in the files stay as they were.
 */
object PackIdentity {
    private fun fmt(path: String) = ConfigFormat.of(path.substringAfterLast('/'))

    val BCC = IdentityTarget(
        id = "bcc", modName = "Better Compatibility Checker",
        requirement = ModRequirement("Better Compatibility Checker", setOf("bcc"), modrinth = "better-compatibility-checker", curseforge = "better-compatibility-checker"),
        // Forge/NeoForge up to 1.21.1: a TOML spec; old Fabric: a flat JSON; current builds: {"key":{"value":…}}
        paths = listOf("config/bcc-common.toml", "config/bcc-common.json", "config/bcc.json"),
        defaultPath = { loader, mc -> when {
            loader in setOf("forge", "neoforge") && mc != null && mcAtMost(mc, "1.21.1") -> "config/bcc-common.toml"
            loader in setOf("fabric", "quilt") && mc != null && mcAtMost(mc, "1.20.4") -> "config/bcc.json"
            else -> "config/bcc-common.json"
        } },
        fields = { path, id, _ -> when {
            path.endsWith(".toml") -> listOf(Field(listOf("general"), "modpackName", id.name, "Name"), Field(listOf("general"), "modpackVersion", id.version, "Version"))
            path.endsWith("bcc.json") -> listOf(Field(emptyList(), "modpackName", id.name, "Name"), Field(emptyList(), "modpackVersion", id.version, "Version"))
            else -> listOf(Field(listOf("modpackName"), "value", id.name, "Name"), Field(listOf("modpackVersion"), "value", id.version, "Version"))
        } },
        newFile = { path, id, _ -> when {
            path.endsWith(".toml") -> "[general]\n\tmodpackName = ${q(id.name)}\n\tmodpackVersion = ${q(id.version)}\n\tuseMetadata = false\n"
            path.endsWith("bcc.json") -> "{\n  \"projectID\": 0,\n  \"modpackName\": ${q(id.name)},\n  \"modpackVersion\": ${q(id.version)},\n  \"useMetadata\": false\n}\n"
            else -> "{\n  \"modpackName\": {\n    \"value\": ${q(id.name)}\n  },\n  \"modpackVersion\": {\n    \"value\": ${q(id.version)}\n  },\n  \"useMetadata\": {\n    \"value\": false\n  }\n}\n"
        } },
    )

    val CRASH_ASSISTANT = IdentityTarget(
        id = "crash-assistant", modName = "Crash Assistant",
        requirement = ModRequirement("Crash Assistant", setOf("crash_assistant"), modrinth = "crash-assistant", curseforge = "crash-assistant"),
        paths = listOf("config/crash_assistant/config.toml"),
        defaultPath = { _, _ -> "config/crash_assistant/config.toml" },
        // with BCC in the pack it reads the name and version from there: set once, never out of date
        fields = { _, id, bcc -> listOf(Field(listOf("text"), "modpack_name", if (bcc) "\$BCC.modpackName\$ \$BCC.modpackVersion\$" else id.full, "Name")) },
        newFile = { _, id, bcc -> "[text]\n\tmodpack_name = ${q(if (bcc) "\$BCC.modpackName\$ \$BCC.modpackVersion\$" else id.full)}\n" },
    )

    val WINDOW_TITLE = IdentityTarget(
        id = "window-title", modName = "Custom Window Title",
        requirement = ModRequirement("Custom Window Title", setOf("customwindowtitle"), modrinth = "custom-window-title", curseforge = "custom-window-title"),
        paths = listOf("config/customwindowtitle-client.toml"),
        defaultPath = { _, _ -> "config/customwindowtitle-client.toml" },
        fields = { _, id, _ -> listOf(Field(emptyList(), "title", id.full, "Title")) },
        newFile = { _, id, _ -> "title = ${q(id.full)}\n" },
    )

    val TARGETS = listOf(BCC, CRASH_ASSISTANT, WINDOW_TITLE)

    /**
     * How each target stands in the pack. [present] says whether its mod is in the pack; [read] gives a
     * pack file's text (after planned changes).
     */
    fun plan(identity: Identity, loader: String?, mc: String?, present: (IdentityTarget) -> Boolean, read: (String) -> String?): List<TargetState> {
        val withBcc = present(BCC)
        return TARGETS.map { t ->
            val existing = t.paths.firstOrNull { read(it) != null }
            val path = existing ?: t.defaultPath(loader, mc)
            val fields = t.fields(path, identity, withBcc)
            val wanted = fields.associate { it.label to it.value }
            if (!present(t)) return@map TargetState(t, path, IdentityStatus.MOD_MISSING, emptyMap(), wanted, null)
            val text = existing?.let(read)
                ?: return@map TargetState(t, path, IdentityStatus.FILE_MISSING, emptyMap(), wanted, t.newFile(path, identity, withBcc))
            val format = fmt(path)
            var out = text
            val current = mutableMapOf<String, String?>()
            var missingField = false
            for (f in fields) {
                val entry = ConfigDoc.parse(format, out).firstOrNull { it.section == f.section && it.key == f.key }
                current[f.label] = entry?.display
                if (entry != null) out = ConfigDoc.set(format, out, entry, f.value)
                else if (format == ConfigFormat.TOML) out = insertToml(out, f)
                else missingField = true
            }
            when {
                // a field the file doesn't have: written anew in the file's format is safer than guessing where to insert it
                missingField -> TargetState(t, path, IdentityStatus.DIFFERS, current, wanted, out.takeIf { it != text })
                out == text -> TargetState(t, path, IdentityStatus.IN_SYNC, current, wanted, null)
                else -> TargetState(t, path, IdentityStatus.DIFFERS, current, wanted, out)
            }
        }
    }

    /** Adds a missing TOML value: under its section's header, or as a new section at the end. */
    internal fun insertToml(text: String, f: Field): String {
        val line = "${f.key} = ${q(f.value)}"
        if (f.section.isEmpty()) return "$line\n$text"
        val header = Regex("(?m)^[ \\t]*\\[${Regex.escape(f.section.joinToString("."))}\\][ \\t]*$").find(text)
        return if (header != null) text.substring(0, header.range.last + 1) + "\n\t$line" + text.substring(header.range.last + 1)
        else text.trimEnd() + "\n\n[${f.section.joinToString(".")}]\n\t$line\n"
    }

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** "1.20.1" <= "1.21.1"; snapshot-like versions ("26.2") compare by their numbers too. */
    internal fun mcAtMost(mc: String, max: String): Boolean {
        val a = mc.split('.', '-').mapNotNull { it.toIntOrNull() }
        val b = max.split('.').map { it.toInt() }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x < y
        }
        return true
    }
}
