package dev.visualpakku.core.sync

/** Read access to the instance, kept minimal so the diff stays a pure function in tests. */
interface InstanceFiles {
    fun exists(relPath: String): Boolean
    fun sha1(relPath: String): String?
}

/**
 * Computes what a sync would change. Rules:
 * - Files Visual Pakku never wrote are never removed or overwritten silently
 *   (an identical unmanaged file is simply adopted).
 * - A managed file of a project that now has a different file name is an UPDATE, not REMOVE + NEW.
 * - Config files the user edited in the instance since the last sync become CONFLICTs (skipped by default),
 *   but only when the pack has a new version of them. Games rewrite their configs all the time (a
 *   timestamp comment, entries for newly installed mods, saved waypoints): while the pack's copy is
 *   the one last written, the instance's own version is simply kept, nothing to decide.
 */
object SyncDiff {
    fun compute(desired: List<DesiredFile>, manifest: SyncManifest, files: InstanceFiles): List<SyncChange> {
        val changes = mutableListOf<SyncChange>()
        val desiredPaths = desired.map { it.relPath }.toSet()
        val consumedOld = mutableSetOf<String>()

        for (d in desired) {
            val managed = manifest.files[d.relPath]
            fun change(kind: ChangeKind, old: String? = null) =
                SyncChange(kind, d.relPath, d.label, d.category, old, d)

            if (files.exists(d.relPath)) {
                if (d.category == SyncCategory.CONFIG) {
                    val onDisk = files.sha1(d.relPath)
                    changes += when {
                        onDisk == d.sha1 -> change(ChangeKind.UNCHANGED)
                        // the pack has nothing new for it: the instance keeps its own version
                        managed != null && managed.sha1 == d.sha1 -> change(ChangeKind.UNCHANGED)
                        managed != null && onDisk == managed.sha1 -> change(ChangeKind.UPDATED, d.relPath)
                        else -> change(ChangeKind.CONFLICT, d.relPath)
                    }
                } else {
                    val same = (managed != null && d.sha1 != null && managed.sha1 == d.sha1) ||
                        (d.sha1 != null && files.sha1(d.relPath) == d.sha1) ||
                        d.source is FileSource.Manual // can't verify, the user put it there
                    changes += if (same) change(ChangeKind.UNCHANGED) else change(ChangeKind.UPDATED, d.relPath)
                }
                continue
            }

            // switched off (in the launcher or for debugging): stays off, not downloaded again next to it
            if (d.category != SyncCategory.CONFIG && files.exists(d.relPath + ".disabled")) {
                changes += change(ChangeKind.UNCHANGED)
                continue
            }

            if (d.source is FileSource.Manual) {
                changes += change(ChangeKind.MANUAL)
                continue
            }

            val previous = manifest.files.entries.firstOrNull { (path, m) ->
                m.group == d.group && path !in desiredPaths && path !in consumedOld && files.exists(path)
            }?.key
            if (previous != null) {
                consumedOld += previous
                changes += change(ChangeKind.UPDATED, previous)
            } else {
                changes += change(ChangeKind.NEW)
            }
        }

        for ((path, m) in manifest.files) {
            if (path in desiredPaths || path in consumedOld || !files.exists(path)) continue
            changes += SyncChange(ChangeKind.REMOVED, path, path.substringAfterLast('/'), categoryOf(path))
        }
        return changes.sortedWith(compareBy({ it.kind.ordinal }, { it.category.ordinal }, { it.label.lowercase() }))
    }

    fun categoryOf(path: String) = when (path.substringBefore('/')) {
        "mods" -> SyncCategory.MOD
        "resourcepacks", "shaderpacks", "datapacks" -> SyncCategory.RESOURCE
        else -> SyncCategory.CONFIG
    }
}
