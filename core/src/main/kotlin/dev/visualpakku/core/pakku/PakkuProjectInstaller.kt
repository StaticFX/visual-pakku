package dev.visualpakku.core.pakku

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.i18n.tr

import com.github.michaelbull.result.get
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.onFailure
import com.github.michaelbull.result.onSuccess
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.ProjectInstaller
import dev.visualpakku.core.curseforge.CurseForgeJoin
import dev.visualpakku.core.model.AdditionPlan
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.PlannedProject
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import teksturepako.pakku.api.actions.createAdditionRequest
import teksturepako.pakku.api.actions.errors.ActionError
import teksturepako.pakku.api.actions.errors.AlreadyAdded
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Two-step addition: [planAddition] resolves the project and its required dependencies through
 * Pakku without writing anything; [applyAddition] writes exactly that plan into the lockfile.
 * Mirrors Pakku's CLI `add` (createAdditionRequest + resolveDependencies), minus terminal prompts.
 */
class PakkuProjectInstaller(
    /**
     * Without a key, CurseForge can't be asked. A multiplatform pack then resolves new projects and
     * their dependencies on Modrinth only (Pakku would otherwise query both and fail on CurseForge).
     */
    private val hasCurseForgeKey: () -> Boolean = { true },
) : ProjectInstaller {

    private class Pending(
        val pack: PackId,
        /** Projects to add or update, root first. */
        val projects: List<Project>,
        /** dependency pakkuId -> pakkuIds of projects that require it */
        val links: List<Pair<String, String>>,
        /** A CurseForge source joins a project: a Modrinth-only pack then has to target both platforms. */
        val targetBoth: Boolean = false,
    )

    private val pending = ConcurrentHashMap<String, Pending>()

    override suspend fun planAddition(pack: PackId, hit: SearchHit, kind: ProjectKind): Outcome<AdditionPlan> =
        guarded(pack) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it) }
            val packProvider = lock.getProjectProvider().getOrElse { return@guarded fail(it) }
            val target = PackTarget.entries.firstOrNull { it.serialName == packProvider.serialName }
            val keyless = !hasCurseForgeKey()
            if (keyless && target == PackTarget.CURSEFORGE) return@guarded Outcome.Failure(CoreError.Pakku(
                S.packOnly))
            val modrinthOnly = keyless && target == PackTarget.MULTIPLATFORM
            val provider: teksturepako.pakku.api.platforms.Provider = if (modrinthOnly) teksturepako.pakku.api.platforms.Modrinth else packProvider
            val platforms = if (modrinthOnly) listOf(teksturepako.pakku.api.platforms.Modrinth)
                else lock.getPlatforms().getOrElse { return@guarded fail(it) }

            val gitHub = hit.slugs[Platform.GITHUB]?.takeIf { hit.slugs.size == 1 }
            val input = gitHub ?: (if (modrinthOnly) hit.slugs[Platform.MODRINTH] else inputFor(hit, target))
                ?: return@guarded planCurseForgeJoin(pack, lock, sameAs(lock, hit), hit) ?: Outcome.Failure(CoreError.Pakku(
                    if (modrinthOnly) S.onlyCurseForgeAdding(hit.name)
                    else S.notAvailablePacksPlatform(hit.name)))

            val root = if (gitHub != null) {
                // a release file from GitHub, exactly the one chosen (Pakku would take any asset of the release)
                val (repo, tag, file) = dev.visualpakku.core.search.GitHubReleases.choiceOf(gitHub)
                teksturepako.pakku.api.platforms.GitHub.requestProjectWithFiles(
                    listOf(), listOf(), repo, tag, numberOfFiles = 100, projectType = projectType(kind),
                ).getOrElse { return@guarded fail(it) }.also { p ->
                    if (file != null) {
                        p.files.retainAll { it.fileName == file }
                        if (p.files.isEmpty()) return@guarded Outcome.Failure(CoreError.Pakku(
                            S.releaseHas(tag ?: "", repo, file)))
                    } else p.files.firstOrNull()?.let { first -> p.files.retainAll { it == first } }
                }
            } else provider.requestProjectWithFiles(
                lock.getMcVersions(), lock.getLoaders(), input, projectType = projectType(kind),
            ).getOrElse { return@guarded fail(it) }

            val warnings = mutableListOf<String>()
            val toAdd = mutableListOf<Project>()
            val planned = mutableListOf<PlannedProject>()
            val links = mutableListOf<Pair<String, String>>()
            val alreadyPresent = linkedSetOf<String>()
            var rootAlreadyInstalled = false

            suspend fun visit(project: Project, parent: Project?) {
                var accepted: Project? = null
                var replacing: Project? = null
                var recommended = true
                project.createAdditionRequest(
                    onError = { error ->
                        if (error is AlreadyAdded) return@createAdditionRequest
                        warnings += "${PakkuMapper.preferredName(project)}: ${error.rawMessage}"
                    },
                    onSuccess = { p, isRecommended, repl, _ -> accepted = p; replacing = repl; recommended = isRecommended },
                    lockFile = lock,
                    platforms = platforms,
                )

                val result = accepted
                if (result == null) {
                    // Identical version already present (or unusable): just link it to the parent.
                    val existing = lock.getProject(project)
                    if (existing != null) {
                        if (parent == null) rootAlreadyInstalled = true else alreadyPresent += PakkuMapper.preferredName(existing)
                        if (parent != null) links += existing.pakkuId!! to parent.pakkuId!!
                    }
                    return
                }

                // Keep identity when replacing, so other projects' links stay valid.
                replacing?.let { old ->
                    result.pakkuId = old.pakkuId
                    result.pakkuLinks.addAll(old.pakkuLinks)
                }
                toAdd += result
                planned += PlannedProject(
                    name = PakkuMapper.preferredName(result),
                    fileName = (result.getLatestFile(platforms) ?: result.files.firstOrNull())?.fileName,
                    side = PakkuMapper.sideOf(result.side),
                    platforms = result.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet(),
                    replacesFile = replacing?.getLatestFile(platforms)?.fileName,
                    notRecommended = !recommended,
                )
                if (parent != null) links += result.pakkuId!! to parent.pakkuId!!

                for (depResult in result.requestDependencies(provider, lock)) {
                    depResult
                        .onFailure { warnings += S.dependencyPakkuMapper(PakkuMapper.preferredName(result), it.rawMessage) }
                        .onSuccess { dep ->
                            val inPlan = toAdd.firstOrNull { it isAlmostTheSameAs dep }
                            val existing = lock.getProject(dep)
                            when {
                                inPlan != null -> links += inPlan.pakkuId!! to result.pakkuId!!
                                // Already in the pack (any version): link only. Shared dependencies are
                                // upgraded through "check updates", never as a side effect of adding.
                                existing != null -> {
                                    alreadyPresent += PakkuMapper.preferredName(existing)
                                    links += existing.pakkuId!! to result.pakkuId!!
                                }
                                else -> visit(dep, result)
                            }
                        }
                }
            }

            // the pack has it from another platform only (a CurseForge hit for a Modrinth mod): Pakku would
            // replace that entry with this one; link the CurseForge side to it instead
            lock.getProject(root)?.takeIf { e -> e.slug.keys.none { it in root.slug } }
                ?.let { e -> planCurseForgeJoin(pack, lock, e, hit)?.let { return@guarded it } }

            visit(root, parent = null)

            // already in the pack from another platform: the CurseForge side of the hit can still be linked
            if (rootAlreadyInstalled) planCurseForgeJoin(pack, lock, lock.getProject(root), hit)?.let { return@guarded it }

            val token = UUID.randomUUID().toString()
            pending[token] = Pending(pack, toAdd, links.distinct())
            val rootPlanned = planned.firstOrNull()
                ?: PlannedProject(PakkuMapper.preferredName(root), (root.getLatestFile(platforms) ?: root.files.firstOrNull())?.fileName,
                    PakkuMapper.sideOf(root.side), root.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet())

            Outcome.Ok(
                AdditionPlan(
                    token = token,
                    root = rootPlanned,
                    dependencies = if (rootAlreadyInstalled) planned else planned.drop(1),
                    alreadyPresent = alreadyPresent.toList(),
                    warnings = warnings.distinct(),
                    rootAlreadyInstalled = rootAlreadyInstalled,
                )
            )
        }

    override suspend fun applyAddition(pack: PackId, token: String): Outcome<Int> {
        val plan = pending.remove(token)?.takeIf { it.pack == pack }
            ?: return Outcome.Failure(CoreError.Stale(S.previewOutdatedPlease))
        return guarded(pack) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it) }
            plan.projects.forEach { lock.addOrUpdate(it) }
            if (plan.targetBoth && lock.getProjectProvider().get()?.serialName == "modrinth") lock.setTarget("multiplatform")
            for ((depId, parentId) in plan.links) {
                lock.getProjectByPakkuId(parentId)?.pakkuLinks?.add(depId)
            }
            // Existing projects that already declared these as dependencies get linked too (like the CLI).
            plan.projects.forEach { lock.linkProjectToDependents(it) }
            lock.write()?.let { return@guarded fail(it) }
            Outcome.Ok(plan.projects.size)
        }
    }

    override fun discard(token: String) {
        pending.remove(token)
    }

    /** The project of the pack that [hit] is, found by a shared slug or the same name. */
    private fun sameAs(lock: LockFile, hit: SearchHit): Project? {
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val slugs = hit.slugs.values.map(::norm).toSet()
        return lock.getAllProjects().firstOrNull { p -> p.slug.values.any { norm(it) in slugs } }
            ?: lock.getAllProjects().firstOrNull { p -> p.name.values.any { norm(it) == norm(hit.name) } }
    }

    /**
     * [existing] is already in the pack but not from CurseForge, and [hit] is on CurseForge: plan
     * linking that side to it, proven to be the same file (see [CurseForgeJoin]). Null when there's
     * nothing to link; a plan that changes nothing, with the reason, when the file isn't found there.
     */
    private suspend fun planCurseForgeJoin(pack: PackId, lock: LockFile, existing: Project?, hit: SearchHit): Outcome<AdditionPlan>? {
        if (existing == null || "curseforge" in existing.slug) return null
        val cfSlug = hit.slugs[Platform.CURSEFORGE] ?: return null
        val name = PakkuMapper.preferredName(existing)
        val planned = PlannedProject(name, existing.files.firstOrNull()?.fileName, PakkuMapper.sideOf(existing.side),
            existing.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet())
        fun plan(token: String, warnings: List<String>, linksTo: Platform?) = Outcome.Ok(AdditionPlan(
            token = token, root = planned, dependencies = emptyList(), alreadyPresent = emptyList(),
            warnings = warnings, rootAlreadyInstalled = true, linksTo = linksTo))
        val side = when (val r = CurseForgeJoin.curseForgeSide(existing, cfSlug)) {
            is Outcome.Ok -> r.value
            is Outcome.Failure -> return plan(UUID.randomUUID().toString(), listOf(S.cfJoinFailed(r.error.message)), null)
        }
        val merged = (existing + side).getOrElse { return plan(UUID.randomUUID().toString(), listOf(S.cfJoinFailed(it.rawMessage)), null) }
        val token = UUID.randomUUID().toString()
        pending[token] = Pending(pack, listOf(merged), emptyList(), targetBoth = true)
        return plan(token, emptyList(), Platform.CURSEFORGE)
    }

    private fun inputFor(hit: SearchHit, target: PackTarget?): String? = when (target) {
        PackTarget.MODRINTH -> hit.slugs[Platform.MODRINTH]
        PackTarget.CURSEFORGE -> hit.slugs[Platform.CURSEFORGE]
        PackTarget.MULTIPLATFORM, null -> hit.slugs[Platform.MODRINTH] ?: hit.slugs[Platform.CURSEFORGE]
    }

    private fun projectType(kind: ProjectKind) = when (kind) {
        ProjectKind.MOD -> ProjectType.MOD
        ProjectKind.RESOURCE_PACK -> ProjectType.RESOURCE_PACK
        ProjectKind.DATA_PACK -> ProjectType.DATA_PACK
        ProjectKind.SHADER -> ProjectType.SHADER
        ProjectKind.WORLD -> ProjectType.WORLD
        ProjectKind.MODPACK -> error("Modpacks can't be added to a pack")
    }

    private fun fail(error: ActionError) = Outcome.Failure(CoreError.Pakku(error.rawMessage))

    private suspend fun <T> guarded(pack: PackId, block: suspend () -> Outcome<T>): Outcome<T> = try {
        PakkuSession.withPack(pack.path) { block() }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }
}
