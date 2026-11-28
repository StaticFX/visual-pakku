package dev.visualpakku.core.changes

import dev.visualpakku.core.model.PackDetails

/** What changed between two versions of a pack, in words a user understands. */
object SemanticDiff {
    fun compute(before: PackDetails, after: PackDetails, explicitlyAdded: Set<String>): Pair<List<ProjectChange>, List<Triple<String, String, String>>> {
        val old = before.projects.associateBy { it.id }
        val new = after.projects.associateBy { it.id }
        val out = mutableListOf<ProjectChange>()
        fun label(name: String) = name
        for ((id, p) in new) {
            val o = old[id]
            if (o == null) {
                val requested = explicitlyAdded.any { it.equals(p.name, ignoreCase = true) } || p.slugs.values.any { s -> explicitlyAdded.any { it.equals(s, true) } }
                out += ProjectChange(ProjectChangeKind.ADDED, label(p.name), after = p.fileName, asDependency = !requested && !p.isLocal)
                continue
            }
            if (o.fileName != p.fileName) out += ProjectChange(ProjectChangeKind.UPDATED, p.name, o.fileName, p.fileName)
            if (o.side != p.side) out += ProjectChange(ProjectChangeKind.SIDE_CHANGED, p.name, o.side?.name, p.side?.name)
            if (o.pinned != p.pinned) out += ProjectChange(if (p.pinned) ProjectChangeKind.PINNED else ProjectChangeKind.UNPINNED, p.name)
        }
        for ((id, o) in old) if (id !in new) out += ProjectChange(ProjectChangeKind.REMOVED, o.name, before = o.fileName)

        val info = buildList {
            val a = before.summary; val b = after.summary
            if (a.name != b.name) add(Triple("Name", a.name, b.name))
            if (a.version != b.version) add(Triple("Version", a.version, b.version))
            if (a.author != b.author) add(Triple("Author", a.author, b.author))
        }
        return out.sortedWith(compareBy({ it.kind.ordinal }, { it.asDependency }, { it.name.lowercase() })) to info
    }
}
