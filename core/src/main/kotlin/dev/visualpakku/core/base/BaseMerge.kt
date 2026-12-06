package dev.visualpakku.core.base

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry

/** One thing the modpack's new version changes, and whether it collides with the user's own changes. */
data class BaseItem(
    /** "project:<key>", "file:<path>", "loader:<name>" or "minecraft". */
    val key: String,
    val kind: Kind,
    val name: String,
    val from: String? = null,
    val to: String? = null,
    /** null: only the modpack changed this, it's taken by default. Otherwise the user changed it too. */
    val conflict: Conflict? = null,
    /** The pack entry it's about, if it's in the pack. */
    val entryId: String? = null,
) {
    enum class Kind { ADD, UPDATE, REMOVE, FILE_ADD, FILE_CHANGE, FILE_REMOVE, LOADER, MINECRAFT }
    enum class Conflict {
        /** The user put another version of the mod in. */
        YOU_CHANGED_VERSION,
        /** The user had added it themselves already, in another version. */
        YOU_HAVE_IT,
        /** The user removed it (or deleted the file); the modpack still changed it. */
        YOU_REMOVED,
        /** The user edited the file; the modpack changed it too. */
        YOU_EDITED,
        /** The user set another loader/Minecraft version. */
        YOU_CHANGED_SETTING,
    }
    val takenByDefault: Boolean get() = conflict == null
    val isFile: Boolean get() = kind in setOf(Kind.FILE_ADD, Kind.FILE_CHANGE, Kind.FILE_REMOVE)
    val path: String? get() = if (key.startsWith("file:")) key.removePrefix("file:") else null

    /** What the user's choice keeps, in words, when there's a conflict. */
    val conflictText: String? get() = when (conflict) {
        null -> null
        Conflict.YOU_CHANGED_VERSION -> tr("You use another version (${from ?: "?"}).", "Du nutzt eine andere Version (${from ?: "?"}).")
        Conflict.YOU_HAVE_IT -> tr("You added it yourself already (${from ?: "?"}).", "Du hast es schon selbst hinzugefügt (${from ?: "?"}).")
        Conflict.YOU_REMOVED -> tr("You removed it from your pack.", "Du hast es aus deinem Pack entfernt.")
        Conflict.YOU_EDITED -> tr("You edited this file too.", "Du hast diese Datei auch bearbeitet.")
        Conflict.YOU_CHANGED_SETTING -> tr("You set ${from ?: "another"} yourself.", "Du hast selbst ${from ?: "etwas anderes"} eingestellt.")
    }
}

/** The new modpack version as the merge needs it. */
data class BaseSide(
    val versionNumber: String,
    val mcVersions: List<String>,
    val loaders: Map<String, String>,
    val projects: List<BaseProject>,
    val files: Map<String, String>,
)

data class BasePlan(val from: String, val to: String, val items: List<BaseItem>) {
    val defaultKeys: Set<String> get() = items.filter { it.takenByDefault }.map { it.key }.toSet()
}

/**
 * Three-way merge of a modpack update: the old base (what the pack was made from), the new base,
 * and the pack as it is now. Whatever only the modpack changed is taken; whatever the user changed
 * stays, and where both changed something the item is a conflict the user decides (off by default).
 * Pure: no files, no network.
 */
object BaseMerge {
    fun plan(old: BaseModpack, new: BaseSide, pack: PackDetails, fileHash: (String) -> String?): BasePlan {
        val items = mutableListOf<BaseItem>()
        val entries = pack.projects.filter { !it.isLocal }
        fun current(p: BaseProject): ProjectEntry? = entries.firstOrNull { p.matches(it) }
        fun version(e: ProjectEntry?) = e?.fileName
        val oldByKey = old.projects.associateBy { it.key }
        val newByKey = new.projects.associateBy { it.key }

        for (key in (oldByKey.keys + newByKey.keys).distinct()) {
            val o = oldByKey[key]
            val n = newByKey[key]
            val c = current(n ?: o!!)
            val name = c?.name ?: n?.name ?: o!!.name
            val k = "project:$key"
            when {
                // new in the modpack
                o == null && n != null -> when {
                    c == null -> items += BaseItem(k, BaseItem.Kind.ADD, name, to = n.fileName)
                    n.sameFileAs(c) -> Unit
                    else -> items += BaseItem(k, BaseItem.Kind.UPDATE, name, version(c), n.fileName, BaseItem.Conflict.YOU_HAVE_IT, c.id)
                }
                // dropped by the modpack
                o != null && n == null -> when {
                    c == null -> Unit
                    o.sameFileAs(c) -> items += BaseItem(k, BaseItem.Kind.REMOVE, name, version(c), entryId = c.id)
                    else -> items += BaseItem(k, BaseItem.Kind.REMOVE, name, version(c), conflict = BaseItem.Conflict.YOU_CHANGED_VERSION, entryId = c.id)
                }
                // in both: did the modpack change the file?
                o != null && n != null -> when {
                    o.sameFileAs(n) -> Unit
                    c == null -> items += BaseItem(k, BaseItem.Kind.ADD, name, to = n.fileName, conflict = BaseItem.Conflict.YOU_REMOVED)
                    n.sameFileAs(c) -> Unit
                    o.sameFileAs(c) -> items += BaseItem(k, BaseItem.Kind.UPDATE, name, version(c), n.fileName, entryId = c.id)
                    else -> items += BaseItem(k, BaseItem.Kind.UPDATE, name, version(c), n.fileName, BaseItem.Conflict.YOU_CHANGED_VERSION, c.id)
                }
            }
        }

        // files the modpack ships: configs, scripts, local jars …
        for (path in (old.files.keys + new.files.keys).distinct().sorted()) {
            val o = old.files[path]
            val n = new.files[path]
            val c = fileHash(path)
            val k = "file:$path"
            val localEntry = pack.projects.firstOrNull { it.localFile?.relativePath == path }?.id
            when {
                o == null && n != null -> when (c) {
                    null -> items += BaseItem(k, BaseItem.Kind.FILE_ADD, path)
                    n -> Unit
                    else -> items += BaseItem(k, BaseItem.Kind.FILE_CHANGE, path, conflict = BaseItem.Conflict.YOU_EDITED, entryId = localEntry)
                }
                o != null && n == null -> when (c) {
                    null -> Unit
                    o -> items += BaseItem(k, BaseItem.Kind.FILE_REMOVE, path, entryId = localEntry)
                    else -> items += BaseItem(k, BaseItem.Kind.FILE_REMOVE, path, conflict = BaseItem.Conflict.YOU_EDITED, entryId = localEntry)
                }
                o != null && n != null && o != n -> when (c) {
                    n -> Unit
                    o -> items += BaseItem(k, BaseItem.Kind.FILE_CHANGE, path, entryId = localEntry)
                    null -> items += BaseItem(k, BaseItem.Kind.FILE_ADD, path, conflict = BaseItem.Conflict.YOU_REMOVED)
                    else -> items += BaseItem(k, BaseItem.Kind.FILE_CHANGE, path, conflict = BaseItem.Conflict.YOU_EDITED, entryId = localEntry)
                }
            }
        }

        // loader version and Minecraft version
        val packLoaders = pack.summary.loaders.associate { it.name.lowercase() to it.version }
        for ((loader, to) in new.loaders) {
            val from = old.loaders[loader]
            val now = packLoaders[loader] ?: continue
            if (from == to || now == to) continue
            val name = Loader(loader, to).displayName
            items += BaseItem("loader:$loader", BaseItem.Kind.LOADER, name, now, to,
                conflict = if (from != null && now != from) BaseItem.Conflict.YOU_CHANGED_SETTING else null)
        }
        val mcNow = pack.summary.mcVersions
        if (new.mcVersions.isNotEmpty() && new.mcVersions != old.mcVersions && new.mcVersions != mcNow) {
            items += BaseItem("minecraft", BaseItem.Kind.MINECRAFT, "Minecraft", mcNow.joinToString(), new.mcVersions.joinToString(),
                conflict = if (old.mcVersions.isNotEmpty() && mcNow != old.mcVersions) BaseItem.Conflict.YOU_CHANGED_SETTING else null)
        }

        return BasePlan(old.versionNumber, new.versionNumber, items.sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() })))
    }
}
