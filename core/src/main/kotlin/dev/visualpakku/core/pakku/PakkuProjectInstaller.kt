package dev.visualpakku.core.pakku

import dev.visualpakku.core.i18n.tr

import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.onFailure
import com.github.michaelbull.result.onSuccess
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.ProjectInstaller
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
    )

    private val pending = ConcurrentHashMap<String, Pending>()

    override suspend fun planAddition(pack: PackId, hit: SearchHit, kind: ProjectKind): Outcome<AdditionPlan> =
        guarded(pack) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it) }
            val packProvider = lock.getProjectProvider().getOrElse { return@guarded fail(it) }
            val target = PackTarget.entries.firstOrNull { it.serialName == packProvider.serialName }
            val keyless = !hasCurseForgeKey()
            if (keyless && target == PackTarget.CURSEFORGE) return@guarded Outcome.Failure(CoreError.Pakku(
                tr("This pack only uses CurseForge, which needs a CurseForge API key (Settings).",
                    "Dieses Pack nutzt nur CurseForge, dafür braucht es einen CurseForge-API-Key (Einstellungen).")))
            val modrinthOnly = keyless && target == PackTarget.MULTIPLATFORM
            val provider: teksturepako.pakku.api.platforms.Provider = if (modrinthOnly) teksturepako.pakku.api.platforms.Modrinth else packProvider
            val platforms = if (modrinthOnly) listOf(teksturepako.pakku.api.platforms.Modrinth)
                else lock.getPlatforms().getOrElse { return@guarded fail(it) }

            val gitHub = hit.slugs[Platform.GITHUB]?.takeIf { hit.slugs.size == 1 }
            val input = gitHub ?: (if (modrinthOnly) hit.slugs[Platform.MODRINTH] else inputFor(hit, target))
                ?: return@guarded Outcome.Failure(CoreError.Pakku(
                    if (modrinthOnly) tr("\"${hit.name}\" is only on CurseForge. Adding it needs a CurseForge API key (Settings).",
                        "„${hit.name}“ gibt es nur auf CurseForge. Zum Hinzufügen braucht es einen CurseForge-API-Key (Einstellungen).")
                    else tr("\"${hit.name}\" is not available on this pack's platform.", "„${hit.name}“ gibt es nicht auf der Plattform dieses Packs.")))

            val root = if (gitHub != null) {
                // a release file from GitHub, exactly the one chosen (Pakku would take any asset of the release)
                val (repo, tag, file) = dev.visualpakku.core.search.GitHubReleases.choiceOf(gitHub)
                teksturepako.pakku.api.platforms.GitHub.requestProjectWithFiles(
                    listOf(), listOf(), repo, tag, numberOfFiles = 100, projectType = projectType(kind),
                ).getOrElse { return@guarded fail(it) }.also { p ->
                    if (file != null) {
                        p.files.retainAll { it.fileName == file }
                        if (p.files.isEmpty()) return@guarded Outcome.Failure(CoreError.Pakku(
                            tr("The release ${tag ?: ""} of $repo has no file \"$file\" anymore.", "Das Release ${tag ?: ""} von $repo hat keine Datei „$file“ mehr.")))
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
                        .onFailure { warnings += tr("Dependency of ${PakkuMapper.preferredName(result)}: ${it.rawMessage}", "Abhängigkeit von ${PakkuMapper.preferredName(result)}: ${it.rawMessage}") }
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

            visit(root, parent = null)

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
            ?: return Outcome.Failure(CoreError.Stale(tr("This preview is outdated. Please add it again.", "Vorschau ist veraltet. Bitte erneut hinzufügen.")))
        return guarded(pack) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it) }
            plan.projects.forEach { lock.addOrUpdate(it) }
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
