package dev.visualpakku.core.issues

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.i18n.trn

import dev.visualpakku.core.model.DependencyEdge
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind

enum class IssueSeverity { ERROR, WARNING, INFO }

enum class IssueKind {
    DUPLICATE, INCOMPATIBLE, MISSING_DEPENDENCY, SIDE_MISMATCH, WRONG_LOADER, WRONG_MC_VERSION, MANUAL_DOWNLOAD, UNKNOWN_SIDE,
}

/** One-click fixes the UI can offer. */
sealed interface IssueFix {
    val label: String
    data class Remove(val entryId: String, override val label: String) : IssueFix
    data class AddDependency(val edge: DependencyEdge, override val label: String) : IssueFix
    /** Show the project (e.g. a missing dependency) in the search, without adding it. */
    data class ViewProject(val edge: DependencyEdge, override val label: String) : IssueFix
    data class AddLocalFile(override val label: String = tr("Add file …", "Datei hinzufügen …")) : IssueFix
    data class Inspect(val entryId: String, override val label: String = tr("Details", "Details")) : IssueFix
    data class SetSide(val entryId: String, val side: dev.visualpakku.core.model.Side, override val label: String) : IssueFix
}

data class PackIssue(
    val kind: IssueKind,
    val severity: IssueSeverity,
    val title: String,
    val detail: String,
    val entryIds: List<String>,
    val fixes: List<IssueFix>,
    /** Extra identity for issues of the same kind on the same projects (e.g. which dependency is missing). */
    val subject: String = "",
) {
    /** Stable identity, independent of language and wording, to compare issues before/after a change. */
    val key: String get() = kind.name + ":" + entryIds.sorted().joinToString(",") + ":" + subject
}

/** Problems a change introduces or fixes. */
data class IssueDelta(val introduced: List<PackIssue>, val resolved: List<PackIssue>) {
    val introducesErrors: Boolean get() = introduced.any { it.severity == IssueSeverity.ERROR }
    val isEmpty: Boolean get() = introduced.isEmpty() && resolved.isEmpty()

    companion object {
        fun between(before: List<PackIssue>, after: List<PackIssue>): IssueDelta {
            val b = before.associateBy { it.key }
            val a = after.associateBy { it.key }
            return IssueDelta(after.filter { it.key !in b }, before.filter { it.key !in a })
        }
    }
}

/**
 * Finds problems in a pack that make it fail to start or behave oddly. Pure function over the
 * pack data and (optionally) the dependency graph, so it is fully unit-testable.
 */
object PackIssues {
    fun analyze(details: PackDetails, graph: DependencyGraph?): List<PackIssue> {
        val issues = mutableListOf<PackIssue>()
        val projects = details.projects
        val loader = details.summary.loaders.firstOrNull()?.name?.lowercase()
        val mc = details.summary.mcVersions.firstOrNull()

        // -- duplicates --
        val reported = mutableSetOf<Set<String>>()
        fun duplicate(a: ProjectEntry, b: ProjectEntry, why: String, severity: IssueSeverity) {
            val key = setOf(a.id, b.id)
            if (!reported.add(key)) return
            // Prefer keeping the platform project over a local copy.
            val (keep, drop) = if (a.isLocal && !b.isLocal) b to a else if (b.isLocal && !a.isLocal) a to b else a to b
            issues += PackIssue(
                IssueKind.DUPLICATE, severity, tr("${drop.name} is a duplicate", "${drop.name} ist doppelt"), "$why " + tr("Both would be loaded, which often crashes the game on start.", "Beide würden geladen, das führt oft zum Absturz beim Start."),
                listOf(keep.id, drop.id),
                listOf(IssueFix.Remove(drop.id, tr("Remove ${drop.name}", "${drop.name} entfernen")), IssueFix.Remove(keep.id, tr("Remove ${keep.name}", "${keep.name} entfernen"))),
            )
        }
        val mods = projects.filter { it.kind == ProjectKind.MOD }
        for ((i, a) in mods.withIndex()) for (b in mods.drop(i + 1)) {
            when {
                a.fileSha1 != null && a.fileSha1 == b.fileSha1 -> duplicate(a, b, tr("Same file (identical checksum).", "Gleiche Datei (identische Prüfsumme)."), IssueSeverity.ERROR)
                a.fileName != null && a.fileName == b.fileName -> duplicate(a, b, tr("Same file name \"${a.fileName}\".", "Gleicher Dateiname „${a.fileName}“."), IssueSeverity.ERROR)
                !a.isLocal && !b.isLocal && normalize(a.name) == normalize(b.name) -> duplicate(a, b, tr("Two projects with the same name.", "Zwei Projekte mit demselben Namen."), IssueSeverity.WARNING)
                a.isLocal && b.isLocal && a.localFile?.modIds.orEmpty().map(::normalize).any { it in b.localFile?.modIds.orEmpty().map(::normalize) } -> {
                    val id = a.localFile!!.modIds.first { normalize(it) in b.localFile!!.modIds.map(::normalize) }
                    duplicate(a, b, tr("Both local files contain the mod \"$id\".", "Beide lokalen Dateien enthalten den Mod „$id“."), IssueSeverity.ERROR)
                }
                !a.isLocal && !b.isLocal && a.fileName != null && b.fileName != null &&
                    dev.visualpakku.core.sync.InstanceCheck.stem(a.fileName).let { st -> st.length >= 4 && st == dev.visualpakku.core.sync.InstanceCheck.stem(b.fileName) } ->
                    duplicate(a, b, tr("\"${a.fileName}\" and \"${b.fileName}\" look like two versions of the same mod.",
                        "„${a.fileName}“ und „${b.fileName}“ sehen aus wie zwei Versionen desselben Mods."), IssueSeverity.WARNING)
                a.isLocal != b.isLocal -> {
                    // A local jar that declares the same mod id as a platform project's slug is the same mod.
                    val (local, platform) = if (a.isLocal) a to b else b to a
                    val ids = local.localFile?.modIds.orEmpty().map(::normalize).toSet()
                    val slugs = platform.slugs.values.map(::normalize).toSet()
                    if (ids.any { it in slugs }) {
                        duplicate(platform, local, tr("The local file \"${local.fileName}\" contains the same mod (${ids.first { it in slugs }}).", "Die lokale Datei „${local.fileName}“ enthält denselben Mod (${ids.first { it in slugs }})."), IssueSeverity.ERROR)
                    }
                }
            }
        }

        // -- dependency problems --
        graph?.let { g ->
            for ((fromId, edge) in g.missingRequired.distinctBy { it.second.platformId }) {
                val needers = g.missingRequired.filter { it.second.platformId == edge.platformId }.mapNotNull { details.projectById(it.first)?.name }
                issues += PackIssue(
                    IssueKind.MISSING_DEPENDENCY, IssueSeverity.ERROR, tr("${edge.name} is missing", "${edge.name} fehlt"),
                    tr("Required by ${needers.distinct().joinToString(", ")}. The game won't start without it.", "Benötigt von ${needers.distinct().joinToString(", ")}. Ohne diese Abhängigkeit startet das Spiel nicht."),
                    listOf(fromId), listOf(
                        IssueFix.AddDependency(edge, tr("Add ${edge.name}", "${edge.name} hinzufügen")),
                        IssueFix.ViewProject(edge, tr("View", "Ansehen")),
                    ),
                    subject = edge.platformId,
                )
            }
            for ((fromId, edge) in g.conflicts) {
                val from = details.projectById(fromId) ?: continue
                val other = edge.installedEntryId ?: continue
                val key = setOf(fromId, other)
                if (!reported.add(key)) continue
                issues += PackIssue(
                    IssueKind.INCOMPATIBLE, IssueSeverity.ERROR, tr("${from.name} is incompatible with ${edge.name}", "${from.name} verträgt sich nicht mit ${edge.name}"),
                    tr("${from.name} declares ${edge.name} as incompatible.", "${from.name} erklärt ${edge.name} als inkompatibel."),
                    listOf(fromId, other),
                    listOf(IssueFix.Remove(other, tr("Remove ${edge.name}", "${edge.name} entfernen")), IssueFix.Remove(fromId, tr("Remove ${from.name}", "${from.name} entfernen"))),
                )
            }
        }

        // -- side mismatches: a dependency must exist wherever its dependents run (one issue per dependency and side) --
        graph?.let { g ->
            val both = dev.visualpakku.core.model.Side.BOTH
            fun effective(p: ProjectEntry) = p.side ?: both
            fun onServer(s: dev.visualpakku.core.model.Side) = s != dev.visualpakku.core.model.Side.CLIENT
            fun onClient(s: dev.visualpakku.core.model.Side) = s != dev.visualpakku.core.model.Side.SERVER
            val missing = linkedMapOf<Pair<String, Boolean>, MutableList<ProjectEntry>>() // (depId, onServer?) -> dependents
            for (from in mods) for (edge in g.of(from.id)) {
                if (edge.type != dev.visualpakku.core.model.DependencyType.REQUIRED) continue
                val dep = edge.installedEntryId?.let(details::projectById) ?: continue
                if (dep.kind != ProjectKind.MOD || dep.id == from.id) continue
                val fs = effective(from); val ds = effective(dep)
                val server = when {
                    onServer(fs) && !onServer(ds) -> true
                    onClient(fs) && !onClient(ds) -> false
                    else -> continue
                }
                val list = missing.getOrPut(dep.id to server) { mutableListOf() }
                if (from !in list) list += from
            }
            for ((key, dependents) in missing) {
                val dep = details.projectById(key.first) ?: continue
                val where = if (key.second) tr("server", "Server") else tr("client", "Client")
                val ds = effective(dep).name.lowercase()
                val names = dependents.take(3).joinToString(", ") { it.name } +
                    if (dependents.size > 3) tr(" and ${dependents.size - 3} more", " und ${dependents.size - 3} weitere") else ""
                issues += PackIssue(
                    // Platform metadata doesn't say on which side a dependency is needed, so this is a warning.
                    IssueKind.SIDE_MISMATCH, IssueSeverity.WARNING,
                    tr("${dep.name} is missing on the $where", "${dep.name} fehlt auf dem $where"),
                    trn(dependents.size,
                        "$names needs ${dep.name} on the $where, but it is set to $ds only. The $where might not start.",
                        "$names need ${dep.name} on the $where, but it is set to $ds only. The $where might not start.",
                        "$names braucht ${dep.name} auf dem $where, es ist aber nur auf $ds gestellt. Der $where startet evtl. nicht.",
                        "$names brauchen ${dep.name} auf dem $where, es ist aber nur auf $ds gestellt. Der $where startet evtl. nicht."),
                    listOf(dep.id) + dependents.map { it.id },
                    buildList {
                        add(IssueFix.SetSide(dep.id, both, tr("Set ${dep.name} to both", "${dep.name} auf Beide stellen")))
                        dependents.singleOrNull()?.let { from ->
                            add(IssueFix.SetSide(from.id, effective(dep), tr("Set ${from.name} to $ds", "${from.name} auf $ds stellen")))
                        }
                    },
                    subject = if (key.second) "server" else "client",
                )
            }
        }

        // -- wrong loader / Minecraft version --
        for (p in mods.filter { !it.isLocal }) {
            if (loader != null && p.fileLoaders.isNotEmpty() && loader !in p.fileLoaders) {
                issues += PackIssue(
                    IssueKind.WRONG_LOADER, IssueSeverity.ERROR, tr("${p.name} is for ${p.fileLoaders.joinToString("/")}", "${p.name} ist für ${p.fileLoaders.joinToString("/")}"),
                    tr("The pack uses $loader, the file \"${p.fileName}\" isn't built for it.", "Das Pack nutzt $loader, die Datei „${p.fileName}“ ist nicht dafür gebaut."),
                    listOf(p.id), listOf(IssueFix.Remove(p.id, tr("Remove", "Entfernen")), IssueFix.Inspect(p.id)),
                )
            }
            if (mc != null && p.fileMcVersions.isNotEmpty() && mc !in p.fileMcVersions) {
                issues += PackIssue(
                    IssueKind.WRONG_MC_VERSION, IssueSeverity.WARNING, tr("${p.name} isn't marked for Minecraft $mc", "${p.name} ist nicht für Minecraft $mc markiert"),
                    tr("The file lists ${p.fileMcVersions.takeLast(4).joinToString(", ")}. It might still work, but often doesn't.", "Die Datei nennt ${p.fileMcVersions.takeLast(4).joinToString(", ")}. Läuft vielleicht trotzdem, oft aber nicht."),
                    listOf(p.id), listOf(IssueFix.Inspect(p.id), IssueFix.Remove(p.id, tr("Remove", "Entfernen"))),
                )
            }
        }

        // -- downloads / sides --
        for (p in projects.filter { it.requiresManualDownload }) {
            issues += PackIssue(
                IssueKind.MANUAL_DOWNLOAD, IssueSeverity.WARNING, tr("${p.name} must be downloaded manually", "${p.name} muss manuell geladen werden"),
                tr("CurseForge forbids third-party downloads. Download the file on curseforge.com and add it as a local file.", "CurseForge verbietet Downloads durch Drittanbieter. Lade die Datei auf curseforge.com und füge sie als lokale Datei hinzu."),
                listOf(p.id), listOf(IssueFix.AddLocalFile()),
            )
        }
        val unknownSide = mods.filter { it.side == null && !it.isLocal }
        if (unknownSide.isNotEmpty()) {
            issues += PackIssue(
                IssueKind.UNKNOWN_SIDE, IssueSeverity.INFO, trn(unknownSide.size, "1 mod without a side", "${unknownSide.size} mods without a side", "1 Mod ohne Seitenangabe", "${unknownSide.size} Mods ohne Seitenangabe"),
                tr("They also end up in the server pack. If one is client-only, set it to \"Client\": ", "Sie landen auch im Server-Pack. Falls ein reiner Client-Mod dabei ist, auf „Client“ stellen: ") + "${unknownSide.take(6).joinToString(", ") { it.name }}${if (unknownSide.size > 6) " …" else ""}",
                unknownSide.map { it.id }, unknownSide.take(3).map { IssueFix.Inspect(it.id, it.name) },
            )
        }

        return issues.sortedWith(compareBy({ it.severity.ordinal }, { it.kind.ordinal }, { it.title.lowercase() }))
    }

    private fun normalize(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
}
