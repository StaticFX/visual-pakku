package dev.visualpakku.core.compat

/** A project of the pack with what its jar declares. [projectId] is the Pakku id (as in updates). */
data class PackMod(val projectId: String, val name: String, val mods: List<ModInfo>) {
    /** Every id this jar makes present, with the version it brings (bundled and `provides` included). */
    val provided: Map<String, String?> by lazy {
        buildMap {
            fun add(m: ModInfo) {
                putIfAbsent(m.id, m.version)
                m.provides.forEach { putIfAbsent(it, m.version) }
                m.bundled.forEach(::add)
            }
            mods.forEach { put(it.id, it.version); it.provides.forEach { p -> putIfAbsent(p, it.version) } }
            mods.forEach { m -> m.bundled.forEach(::add) }
        }
    }
    val version: String? get() = mods.firstOrNull()?.version
}

/** "[dependent] needs [modId] in [range], but it's [foundVersion] (or missing / incompatible)". */
data class CompatIssue(
    val kind: Kind,
    val dependentProject: String,
    val dependentName: String,
    val dependentVersion: String?,
    val modId: String,
    /** The requirement as the jar writes it, e.g. "[6.0,6.1)" or ">=0.5". */
    val range: String,
    val providerProject: String?,
    val providerName: String?,
    val foundVersion: String?,
    /** The updates (project ids) that bring this problem about. */
    val causedBy: Set<String>,
    /** Updating this project as well makes the problem go away. */
    val fixedByAlsoUpdating: String? = null,
    /** [modId] isn't [providerName] itself but bundled inside its jar (or provided by it): a library shipped inside a mod. */
    val insideProvider: Boolean = false,
) {
    enum class Kind { WRONG_VERSION, MISSING, INCOMPATIBLE }
    internal val key get() = Triple(kind, dependentProject, modId)
}

/** A version tried in the pack: the problems it solves and the ones it has (none: it fits). */
data class VersionFit(val solves: List<CompatIssue>, val problems: List<CompatIssue>) {
    val fits: Boolean get() = problems.isEmpty()
}

/**
 * The pack as jars, and the new jars of the available updates. [check] says which problems a set of
 * updates would bring that the pack doesn't have now.
 */
class CompatReport(
    val current: List<PackMod>,
    val updated: Map<String, PackMod>,
    /** The pack's loader and its version ("neoforge" to "21.1.262"). */
    val loader: Pair<String, String>? = null,
) {
    /** What the pack's mods (with the updates in [apply]) require of the loader's version. */
    fun loaderNeeds(apply: Set<String> = emptySet()): List<LoaderNeed> {
        val l = loader ?: return emptyList()
        return LoaderNeeds.of(current.map { m -> if (m.projectId in apply) updated[m.projectId] ?: m else m }, l.first)
    }

    /** Requirements of the updates in [apply] the pack's loader version doesn't meet (one per update). */
    fun loaderTooOld(apply: Set<String>): List<LoaderNeed> =
        LoaderNeeds.unmet(loaderNeeds(apply), loader?.second).filter { it.projectId in apply }

    private val baseline by lazy { problems(current).map { it.key }.toSet() }

    /**
     * New problems after applying [apply] (project ids of updates), each with the other update
     * that makes it go away, when there is one.
     */
    fun check(apply: Set<String>): List<CompatIssue> = raw(apply).map { i ->
        val other = listOfNotNull(i.dependentProject, i.providerProject).firstOrNull { it in updated && it !in apply }
        if (other != null && raw(apply + other).none { it.key == i.key }) i.copy(fixedByAlsoUpdating = other) else i
    }

    private fun raw(apply: Set<String>): List<CompatIssue> {
        val world = current.map { m -> if (m.projectId in apply) updated[m.projectId] ?: m else m }
        val before = providers(current)
        return problems(world).filter { it.key !in baseline }.map { i ->
            i.copy(causedBy = setOfNotNull(
                i.dependentProject.takeIf { it in apply },
                i.providerProject?.takeIf { it in apply },
                before[i.modId]?.first?.projectId?.takeIf { it in apply },
            ))
        }.filter { it.causedBy.isNotEmpty() }
    }

    /** Per update: what it breaks on its own, with a hint when updating the other mod too fixes it. */
    val perUpdate: Map<String, List<CompatIssue>> by lazy {
        updated.keys.associateWith { u -> check(setOf(u)) }.filterValues { it.isNotEmpty() }
    }

    /**
     * Per update that breaks something on its own: the other updates it needs to fit (an addon
     * needs the new version of the mod it extends), or null when no set of available updates makes it fit: a real conflict.
     */
    val companions: Map<String, Set<String>?> by lazy {
        perUpdate.keys.associateWith { u ->
            var group = setOf(u)
            var result: Set<String>? = null
            for (round in 0 until 6) {
                val issues = check(group)
                if (issues.isEmpty()) { result = group - u; break }
                val fixes = issues.map { it.fixedByAlsoUpdating }
                if (fixes.any { it == null }) break
                group = group + fixes.filterNotNull()
            }
            result
        }
    }

    /** The largest part of [wanted] that brings no new problems (drops the updates involved, until stable). */
    fun safeSubset(wanted: Set<String>): Set<String> {
        var set = wanted
        repeat(5) {
            val issues = raw(set)
            if (issues.isEmpty()) return set
            set = set - issues.flatMap { it.causedBy }.toSet()
        }
        return set
    }

    companion object {
        /** How [candidate] (another file of [projectId]) fares in [pack]: the problems around it that go away, and those it has. */
        fun tryVersion(pack: List<PackMod>, projectId: String, candidate: PackMod): VersionFit {
            fun around(world: List<PackMod>) = problems(world).filter { it.dependentProject == projectId || it.providerProject == projectId }
            val before = around(pack)
            val after = around(pack.map { if (it.projectId == projectId) candidate.copy(projectId = projectId) else it })
            val keys = after.map { it.key }.toSet()
            return VersionFit(before.filter { it.key !in keys }, after)
        }

        private fun providers(world: List<PackMod>): Map<String, Pair<PackMod, String?>> = buildMap {
            for (m in world) for ((id, v) in m.provided) putIfAbsent(id, m to v)
            // a jar's own top-level mods win over bundled copies elsewhere
            for (m in world) for (info in m.mods) put(info.id, m to info.version)
        }

        internal fun problems(world: List<PackMod>): List<CompatIssue> {
            val present = providers(world)
            return world.flatMap { d ->
                d.mods.flatMap { info ->
                    info.dependencies.mapNotNull { dep ->
                        if (dep.modId in ModMetadata.PLATFORM_IDS || dep.modId in d.provided) return@mapNotNull null
                        val found = present[dep.modId]
                        val range = dep.ranges.joinToString(" || ").ifBlank { "*" }
                        fun issue(kind: CompatIssue.Kind) = CompatIssue(kind, d.projectId, d.name, info.version, dep.modId, range,
                            found?.first?.projectId, found?.first?.name, found?.second, emptySet(),
                            insideProvider = found != null && found.first.mods.none { it.id == dep.modId })
                        when {
                            dep.incompatible -> if (found != null && VersionRanges.matches(found.second, dep) == true) issue(CompatIssue.Kind.INCOMPATIBLE) else null
                            found == null -> if (dep.mandatory) issue(CompatIssue.Kind.MISSING) else null
                            VersionRanges.matches(found.second, dep) == false -> issue(CompatIssue.Kind.WRONG_VERSION)
                            else -> null
                        }
                    }
                }
            }
        }
    }
}
