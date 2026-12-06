package dev.visualpakku.core.issues

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.i18n.trn

import dev.visualpakku.core.model.DependencyEdge
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.Side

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
    /** Opens the file's download on curseforge.com; the Downloads folder is watched for it. */
    data class Download(val entryId: String, val url: String, override val label: String = tr("Download", "Herunterladen")) : IssueFix
    data class Inspect(val entryId: String, override val label: String = tr("Details", "Details")) : IssueFix
    data class SetSide(val entryId: String, val side: Side, override val label: String) : IssueFix
    /** Pick another version of [entryId] (e.g. an older one that works with the pack). */
    data class ChooseVersion(val entryId: String, override val label: String) : IssueFix
    /** Apply the available update of [entryId] (it makes the problem go away). */
    data class Update(val entryId: String, override val label: String) : IssueFix
    /** Search Modrinth/CurseForge for [query] (a mod known only by its id, e.g. from a jar). */
    data class Search(val query: String, override val label: String) : IssueFix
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
                a.fileSha1 != null && a.fileSha1 == b.fileSha1 -> duplicate(a, b, tr("Identical files.", "Identische Dateien."), IssueSeverity.ERROR)
                a.fileName != null && a.fileName == b.fileName -> duplicate(a, b, tr("Same file name \"${a.fileName}\".", "Gleicher Dateiname „${a.fileName}“."), IssueSeverity.ERROR)
                !a.isLocal && !b.isLocal && normalize(a.name) == normalize(b.name) -> duplicate(a, b, tr("Two projects with the same name.", "Zwei Projekte mit demselben Namen."), IssueSeverity.WARNING)
                a.isLocal && b.isLocal && a.localFile?.modIds.orEmpty().map(::normalize).any { it in b.localFile?.modIds.orEmpty().map(::normalize) } -> {
                    val id = a.localFile!!.modIds.first { normalize(it) in b.localFile!!.modIds.map(::normalize) }
                    duplicate(a, b, tr("Both local files contain the mod \"$id\".", "Beide lokalen Dateien enthalten den Mod „$id“."), IssueSeverity.ERROR)
                }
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
            val both = Side.BOTH
            fun effective(p: ProjectEntry) = p.side ?: both
            fun onServer(s: Side) = s != Side.CLIENT
            fun onClient(s: Side) = s != Side.SERVER
            val missing = linkedMapOf<Pair<String, Boolean>, MutableList<ProjectEntry>>() // (depId, onServer?) -> dependents
            for (from in mods) for (edge in g.of(from.id)) {
                if (edge.type != DependencyType.REQUIRED) continue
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
                val ds = when (effective(dep)) {
                    Side.SERVER -> tr("server", "Server")
                    Side.CLIENT -> tr("client", "Client")
                    Side.BOTH -> tr("client and server", "Client und Server")
                }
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
                        add(IssueFix.SetSide(dep.id, both, tr("Put ${dep.name} on client and server", "${dep.name} auf Client und Server stellen")))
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
                IssueKind.MANUAL_DOWNLOAD, IssueSeverity.WARNING, tr("${p.name} must be downloaded by hand", "${p.name} muss von Hand geladen werden"),
                tr("Its author doesn't allow downloads through other apps. Download it on curseforge.com. Visual Pakku then takes it from your Downloads folder.", "Der Autor erlaubt keine Downloads über andere Apps. Lade sie auf curseforge.com herunter. Visual Pakku holt sie dann aus deinem Download-Ordner."),
                listOf(p.id), listOfNotNull(dev.visualpakku.core.curseforge.ManualDownloads.forProject(p)?.let { IssueFix.Download(p.id, it.pageUrl) }, IssueFix.AddLocalFile()),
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

    /**
     * Problems the mod files themselves declare: a mod requires another mod that isn't in the pack, needs
     * a different version of it, or can't run with one that is. Modrinth and CurseForge often list fewer
     * dependencies than the jar does, so this catches what [analyze] can't. Missing mods that [graph]
     * already reports are left out.
     */
    fun fromJars(
        details: PackDetails, mods: List<dev.visualpakku.core.compat.PackMod>, graph: DependencyGraph?,
        /** The jars of the available updates, by project: an update that fixes a problem is offered. */
        updated: Map<String, dev.visualpakku.core.compat.PackMod> = emptyMap(),
    ): List<PackIssue> {
        val known = graph?.missingRequired.orEmpty().flatMap { (_, e) -> listOfNotNull(e.name, e.slug) }.map(::normalize).toSet()
        val problems = dev.visualpakku.core.compat.CompatReport.problems(mods)
        fun nameOf(id: String) = details.projectById(id)?.name ?: mods.firstOrNull { it.projectId == id }?.name ?: id
        fun remove(id: String) = IssueFix.Remove(id, tr("Remove ${nameOf(id)}", "${nameOf(id)} entfernen"))
        // the updates that make this problem go away on their own
        fun updatesFixing(i: dev.visualpakku.core.compat.CompatIssue): List<IssueFix> =
            listOfNotNull(i.providerProject, i.dependentProject).distinct().filter { it in updated }.filter { u ->
                val world = mods.map { if (it.projectId == u) updated.getValue(u) else it }
                dev.visualpakku.core.compat.CompatReport.problems(world).none { it.key == i.key }
            }.map { IssueFix.Update(it, tr("Update ${nameOf(it)}", "${nameOf(it)} aktualisieren")) }
        val out = mutableListOf<PackIssue>()
        for ((modId, list) in problems.filter { it.kind == dev.visualpakku.core.compat.CompatIssue.Kind.MISSING }.groupBy { it.modId }) {
            if (normalize(modId) in known) continue
            val needers = list.map { it.dependentProject }.distinct()
            out += PackIssue(
                IssueKind.MISSING_DEPENDENCY, IssueSeverity.ERROR,
                tr("$modId is missing", "$modId fehlt"),
                tr("${needers.joinToString(", ") { nameOf(it) }} can't start without it, so the game won't start. The mod file asks for it, even though Modrinth and CurseForge don't list it.",
                    "${needers.joinToString(", ") { nameOf(it) }} startet nicht ohne diese Mod, darum startet das Spiel nicht. Die Mod-Datei verlangt sie, auch wenn Modrinth und CurseForge sie nicht aufführen."),
                needers,
                listOf(IssueFix.Search(modId.replace('_', ' ').replace('-', ' '), tr("Find $modId", "$modId suchen"))) + needers.map(::remove),
                subject = "jar:$modId",
            )
        }
        for (i in problems.filter { it.kind != dev.visualpakku.core.compat.CompatIssue.Kind.MISSING }) {
            val provider = i.providerName ?: i.modId
            val wrong = i.kind == dev.visualpakku.core.compat.CompatIssue.Kind.WRONG_VERSION
            // another version of either mod may fit: an older Sodium, a newer addon
            val versions = listOfNotNull(i.dependentProject, i.providerProject).distinct()
                .filter { details.projectById(it)?.let { e -> !e.isLocal } == true }
                .map { IssueFix.ChooseVersion(it, tr("Change ${nameOf(it)} version", "Version von ${nameOf(it)} ändern")) }
            val fixes = updatesFixing(i) + versions + if (wrong) listOf(remove(i.dependentProject))
                else listOfNotNull(i.providerProject?.let(::remove), remove(i.dependentProject))
            out += PackIssue(
                if (wrong) IssueKind.MISSING_DEPENDENCY else IssueKind.INCOMPATIBLE, IssueSeverity.ERROR,
                if (wrong) tr("${i.dependentName} needs a different version of $provider", "${i.dependentName} braucht eine andere Version von $provider")
                else tr("${i.dependentName} doesn't work with $provider", "${i.dependentName} funktioniert nicht mit $provider"),
                if (wrong) tr("It needs ${i.modId} ${VersionText.of(i.range)}. The pack has ${i.foundVersion ?: "another version"}. The game won't start like this.",
                    "Sie braucht ${i.modId} ${VersionText.of(i.range)}. Im Pack ist ${i.foundVersion ?: "eine andere Version"}. So startet das Spiel nicht.")
                else tr("Its mod file says it can't run together with $provider. Keep only one of them.",
                    "Ihre Mod-Datei sagt, dass sie nicht zusammen mit $provider läuft. Behalte nur eine der beiden."),
                listOfNotNull(i.dependentProject, i.providerProject).distinct(),
                fixes.distinctBy { it.label },
                subject = "jar:${i.kind}:${i.modId}",
            )
        }
        return out
    }

    /** Version requirements in words: "[1.2]" is "exactly 1.2", "[1.2,)" is "1.2 or newer". */
    internal object VersionText {
        fun of(range: String): String {
            val r = range.trim()
            Regex("""^\[([^,\]]+)]$""").find(r)?.let { return tr("version ${it.groupValues[1]} exactly", "genau in Version ${it.groupValues[1]}") }
            Regex("""^\[([^,]+),\s*\)$""").find(r)?.let { return tr("${it.groupValues[1]} or newer", "${it.groupValues[1]} oder neuer") }
            Regex("""^>=\s*(\S+)$""").find(r)?.let { return tr("${it.groupValues[1]} or newer", "${it.groupValues[1]} oder neuer") }
            Regex("""^\[([^,]+),\s*([^,\]\)]+)\)$""").find(r)?.let { return tr("from ${it.groupValues[1]} up to before ${it.groupValues[2]}", "ab ${it.groupValues[1]} bis vor ${it.groupValues[2]}") }
            return tr("in version $r", "in Version $r")
        }
    }

    private fun normalize(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
}
