package dev.visualpakku.core.issues

import dev.visualpakku.core.i18n.S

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
    /** Why pick this one, and what else it changes (shown under the choice); null: nothing worth saying. */
    val why: String? get() = null
    data class Remove(val entryId: String, override val label: String, override val why: String? = null) : IssueFix
    data class AddDependency(val edge: DependencyEdge, override val label: String, override val why: String? = null) : IssueFix
    /** Show the project (e.g. a missing dependency) in the search, without adding it. */
    data class ViewProject(val edge: DependencyEdge, override val label: String) : IssueFix
    data class AddLocalFile(override val label: String = S.addDots) : IssueFix
    /** Opens the file's download on curseforge.com; the Downloads folder is watched for it. */
    data class Download(val entryId: String, val url: String, override val label: String = S.download) : IssueFix
    data class Inspect(val entryId: String, override val label: String = S.details) : IssueFix
    data class SetSide(val entryId: String, val side: Side, override val label: String, override val why: String? = null) : IssueFix
    /** Pick another version of [entryId] (e.g. an older one that works with the pack). */
    data class ChooseVersion(val entryId: String, override val label: String) : IssueFix
    /** Apply the available update of [entryId] (it makes the problem go away). */
    data class Update(val entryId: String, override val label: String, override val why: String? = null) : IssueFix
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
        // the mods that need [id] to start: what removing it takes down too
        fun needers(id: String): List<String> = graph?.dependentsOf(id).orEmpty()
            .filter { it.second == DependencyType.REQUIRED && it.first != id }.mapNotNull { details.projectById(it.first)?.name }.distinct()
        fun removeWhy(id: String, keeps: String?): String {
            val n = needers(id)
            val needs = when {
                n.isEmpty() -> S.nothingElse
                else -> S.needWont(n.size, n.first(), n.take(3).joinToString(", "), if (n.size > 3) S.dependentsCount(n.size - 3) else "")
            }
            return listOfNotNull(keeps, needs).joinToString(" ")
        }
        fun updates(p: ProjectEntry) = if (p.isLocal) S.localFileDoesnt
            else S.fromGets(p.slugs.keys.joinToString(" and ") { it.name.lowercase().replaceFirstChar(Char::uppercase) }, p.slugs.keys.joinToString(" und ") { it.name.lowercase().replaceFirstChar(Char::uppercase) })

        // -- duplicates --
        val reported = mutableSetOf<Set<String>>()
        fun duplicate(a: ProjectEntry, b: ProjectEntry, why: String, severity: IssueSeverity) {
            val key = setOf(a.id, b.id)
            if (!reported.add(key)) return
            // Prefer keeping the platform project over a local copy.
            val (keep, drop) = if (a.isLocal && !b.isLocal) b to a else if (b.isLocal && !a.isLocal) a to b else a to b
            issues += PackIssue(
                IssueKind.DUPLICATE, severity, S.duplicate(drop.name), "$why " + S.bothWould,
                listOf(keep.id, drop.id),
                listOf(
                    IssueFix.Remove(drop.id, S.removeCName(drop.name),
                        removeWhy(drop.id, if (keep.isLocal != drop.isLocal) S.keeps(updates(keep)) else null)),
                    IssueFix.Remove(keep.id, S.removeCName(keep.name),
                        removeWhy(keep.id, if (keep.isLocal != drop.isLocal) S.keepsCopy(updates(drop)) else null)),
                ),
            )
        }
        val mods = projects.filter { it.kind == ProjectKind.MOD }
        for ((i, a) in mods.withIndex()) for (b in mods.drop(i + 1)) {
            when {
                a.fileSha1 != null && a.fileSha1 == b.fileSha1 -> duplicate(a, b, S.identical, IssueSeverity.ERROR)
                a.fileName != null && a.fileName == b.fileName -> duplicate(a, b, S.sameFile(a.fileName), IssueSeverity.ERROR)
                !a.isLocal && !b.isLocal && normalize(a.name) == normalize(b.name) -> duplicate(a, b, S.two, IssueSeverity.WARNING)
                a.isLocal && b.isLocal && a.localFile?.modIds.orEmpty().map(::normalize).any { it in b.localFile?.modIds.orEmpty().map(::normalize) } -> {
                    val id = a.localFile!!.modIds.first { normalize(it) in b.localFile!!.modIds.map(::normalize) }
                    duplicate(a, b, S.bothLocal(id), IssueSeverity.ERROR)
                }
                a.isLocal != b.isLocal -> {
                    // A local jar that declares the same mod id as a platform project's slug is the same mod.
                    val (local, platform) = if (a.isLocal) a to b else b to a
                    val ids = local.localFile?.modIds.orEmpty().map(::normalize).toSet()
                    val slugs = platform.slugs.values.map(::normalize).toSet()
                    if (ids.any { it in slugs }) {
                        duplicate(platform, local, S.localFileContains(local.fileName, ids.first { it in slugs }), IssueSeverity.ERROR)
                    }
                }
            }
        }

        // -- dependency problems --
        graph?.let { g ->
            for ((fromId, edge) in g.missingRequired.distinctBy { it.second.platformId }) {
                val needers = g.missingRequired.filter { it.second.platformId == edge.platformId }.mapNotNull { details.projectById(it.first)?.name }
                issues += PackIssue(
                    IssueKind.MISSING_DEPENDENCY, IssueSeverity.ERROR, S.modId(edge.name),
                    S.requiredBy(needers.distinct().joinToString(", ")),
                    listOf(fromId), listOf(
                        IssueFix.AddDependency(edge, S.addEdgeName(edge.name),
                            S.fromVersion(edge.platform.name.lowercase().replaceFirstChar(Char::uppercase))),
                        IssueFix.ViewProject(edge, S.view),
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
                    IssueKind.INCOMPATIBLE, IssueSeverity.ERROR, S.fromName(from.name, edge.name),
                    S.declares(from.name, edge.name),
                    listOf(fromId, other),
                    // recommended first: the one fewer mods depend on
                    listOf(IssueFix.Remove(other, S.removeCName(edge.name), removeWhy(other, null)),
                        IssueFix.Remove(fromId, S.removeCName(from.name), removeWhy(fromId, null)))
                        .sortedBy { needers(it.entryId).size },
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
                val where = if (key.second) S.server else S.client
                val ds = when (effective(dep)) {
                    Side.SERVER -> S.server
                    Side.CLIENT -> S.client
                    Side.BOTH -> S.clientLower
                }
                val names = dependents.take(3).joinToString(", ") { it.name } +
                    if (dependents.size > 3) S.dependentsCount(dependents.size - 3) else ""
                issues += PackIssue(
                    // Platform metadata doesn't say on which side a dependency is needed, so this is a warning.
                    IssueKind.SIDE_MISMATCH, IssueSeverity.WARNING,
                    S.depName(dep.name, where),
                    S.needBut(dependents.size, names, dep.name, where, ds),
                    listOf(dep.id) + dependents.map { it.id },
                    buildList {
                        add(IssueFix.SetSide(dep.id, both, S.putClient(dep.name),
                            S.worksEvery))
                        dependents.singleOrNull()?.let { from ->
                            add(IssueFix.SetSide(from.id, effective(dep), S.setFromName(from.name, ds),
                                S.onlyRight(from.name, where)))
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
                    IssueKind.WRONG_LOADER, IssueSeverity.ERROR, S.pName(p.name, p.fileLoaders.joinToString("/")),
                    S.packUses(loader, p.fileName),
                    listOf(p.id), listOf(IssueFix.Remove(p.id, S.remove, removeWhy(p.id, null)), IssueFix.Inspect(p.id)),
                )
            }
            if (mc != null && p.fileMcVersions.isNotEmpty() && mc !in p.fileMcVersions) {
                issues += PackIssue(
                    IssueKind.WRONG_MC_VERSION, IssueSeverity.WARNING, S.isntMarked(p.name, mc),
                    S.fileLists(p.fileMcVersions.takeLast(4).joinToString(", ")),
                    listOf(p.id), listOf(IssueFix.Inspect(p.id), IssueFix.Remove(p.id, S.remove)),
                )
            }
        }

        // -- downloads / sides --
        for (p in projects.filter { it.requiresManualDownload }) {
            issues += PackIssue(
                IssueKind.MANUAL_DOWNLOAD, IssueSeverity.WARNING, S.must(p.name),
                S.authorDoesntAllowDownloadsThroughOther,
                listOf(p.id), listOfNotNull(dev.visualpakku.core.curseforge.ManualDownloads.forProject(p)?.let { IssueFix.Download(p.id, it.pageUrl) }, IssueFix.AddLocalFile()),
            )
        }
        val unknownSide = mods.filter { it.side == null && !it.isLocal }
        if (unknownSide.isNotEmpty()) {
            issues += PackIssue(
                IssueKind.UNKNOWN_SIDE, IssueSeverity.INFO, S.modsWithout(unknownSide.size),
                S.theyAlso + "${unknownSide.take(6).joinToString(", ") { it.name }}${if (unknownSide.size > 6) " …" else ""}",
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
        fun remove(id: String): IssueFix.Remove {
            // what removing it takes down too: the mods whose files need it
            val n = problems.filter { it.kind != dev.visualpakku.core.compat.CompatIssue.Kind.INCOMPATIBLE && it.providerProject == id && it.dependentProject != id }.mapNotNull { it.dependentProject }.distinct().map(::nameOf) +
                graph?.dependentsOf(id).orEmpty().filter { it.second == DependencyType.REQUIRED && it.first != id }.map { nameOf(it.first) }
            val needs = n.distinct()
            return IssueFix.Remove(id, S.removeCName(nameOf(id)),
                if (needs.isEmpty()) S.nothingElse
                else S.need(needs.size, needs.first(), needs.take(3).joinToString(", ")))
        }
        // the updates that make this problem go away on their own
        fun updatesFixing(i: dev.visualpakku.core.compat.CompatIssue): List<IssueFix> =
            listOfNotNull(i.providerProject, i.dependentProject).distinct().filter { it in updated }.filter { u ->
                val world = mods.map { if (it.projectId == u) updated.getValue(u) else it }
                dev.visualpakku.core.compat.CompatReport.problems(world).none { it.key == i.key }
            }.map { IssueFix.Update(it, S.updateCName(nameOf(it)),
                S.newVersionFixes) }
        val out = mutableListOf<PackIssue>()
        for ((modId, list) in problems.filter { it.kind == dev.visualpakku.core.compat.CompatIssue.Kind.MISSING }.groupBy { it.modId }) {
            if (normalize(modId) in known) continue
            val needers = list.map { it.dependentProject }.distinct()
            out += PackIssue(
                IssueKind.MISSING_DEPENDENCY, IssueSeverity.ERROR,
                S.modId(modId),
                S.cantStart(needers.joinToString(", ") { nameOf(it) }),
                needers,
                listOf(IssueFix.Search(modId.replace('_', ' ').replace('-', ' '), S.findModId(modId))) + needers.map(::remove),
                subject = "jar:$modId",
            )
        }
        for (i in problems.filter { it.kind != dev.visualpakku.core.compat.CompatIssue.Kind.MISSING }) {
            val provider = i.providerName ?: i.modId
            val wrong = i.kind == dev.visualpakku.core.compat.CompatIssue.Kind.WRONG_VERSION
            // another version of either mod may fit: an older Sodium, a newer addon
            val versions = listOfNotNull(i.dependentProject, i.providerProject).distinct()
                .filter { details.projectById(it)?.let { e -> !e.isLocal } == true }
                .map { IssueFix.ChooseVersion(it, S.changeNameOf(nameOf(it))) }
            val fixes = updatesFixing(i) + versions + if (wrong) listOf(remove(i.dependentProject))
                else listOfNotNull(i.providerProject?.let(::remove), remove(i.dependentProject))
            out += PackIssue(
                if (wrong) IssueKind.MISSING_DEPENDENCY else IssueKind.INCOMPATIBLE, IssueSeverity.ERROR,
                if (wrong) S.iNeeds(i.dependentName, provider)
                else S.iDoesnt(i.dependentName, provider),
                if (wrong) S.needsPackHas(i.modId, VersionText.of(i.range), i.foundVersion ?: "another version", i.foundVersion ?: "eine andere Version")
                else S.modFile(provider),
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
            Regex("""^\[([^,\]]+)]$""").find(r)?.let { return S.versionExactly(it.groupValues[1]) }
            Regex("""^\[([^,]+),\s*\)$""").find(r)?.let { return S.groupValuesNewer(it.groupValues[1]) }
            Regex("""^>=\s*(\S+)$""").find(r)?.let { return S.groupValuesNewer(it.groupValues[1]) }
            Regex("""^\[([^,]+),\s*([^,\]\)]+)\)$""").find(r)?.let { return S.fromUp(it.groupValues[1], it.groupValues[2]) }
            return S.versionLower(r)
        }
    }

    private fun normalize(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
}
