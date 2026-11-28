package dev.visualpakku.core.changes

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackEditor
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.ProjectInstaller
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.sync.Hashing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.walk

/**
 * Dry-runs a changeset on a copy of the pack (the exact same Pakku operations as a real run),
 * computes the diff from that copy, and on apply moves exactly the reviewed files into the pack.
 */
class ChangesetRunner(
    private val repository: PackRepository,
    private val editor: PackEditor,
    private val installer: ProjectInstaller,
) {
    private class Staged(val pack: PackId, val dir: Path, val baseline: Map<String, String?>)

    private val staged = ConcurrentHashMap<String, Staged>()

    /** Files a changeset may modify, relative to the pack root. Everything else stays untouched. */
    private fun trackedFiles(root: Path): List<String> = buildList {
        add("pakku.json"); add("pakku-lock.json")
        val pakkuDir = root.resolve(".pakku")
        if (pakkuDir.isDirectory()) pakkuDir.walk().filter { it.isRegularFile() }.forEach { add(root.relativize(it).invariantSeparatorsPathString) }
    }

    suspend fun stage(pack: PackId, changes: List<Change>, onStep: suspend (List<Step>) -> Unit = {}): Outcome<StagedChangeset> = try {
        val steps = changes.map { Step(describe(it), StepState.PENDING) }.toMutableList()
        steps.add(0, Step("Copy pack to a sandbox", StepState.PENDING))
        steps.add(Step("Compute diff", StepState.PENDING))
        suspend fun set(i: Int, state: StepState, detail: String? = null) { steps[i] = steps[i].copy(state = state, detail = detail); onStep(steps.toList()) }

        set(0, StepState.RUNNING)
        val root = pack.path
        val baseline = withContext(Dispatchers.IO) { trackedFiles(root).associateWith { hashOf(root.resolve(it)) } }
        val sandbox = withContext(Dispatchers.IO) { Files.createTempDirectory("visual-pakku-stage") }
        withContext(Dispatchers.IO) { copyTracked(root, sandbox) }
        set(0, StepState.DONE)
        val sandboxId = PackId.of(sandbox)

        val warnings = mutableListOf<String>()
        val explicitlyAdded = mutableSetOf<String>()
        var updatesChecked = false
        for ((index, change) in changes.withIndex()) {
            val i = index + 1
            set(i, StepState.RUNNING)
            val result: Outcome<*> = when (change) {
                is Change.Add -> {
                    explicitlyAdded += change.hit.name; explicitlyAdded += change.hit.slugs.values
                    when (val plan = installer.planAddition(sandboxId, change.hit, change.kind)) {
                        is Outcome.Failure -> plan
                        is Outcome.Ok -> {
                            warnings += plan.value.warnings
                            if (plan.value.newProjectCount == 0) { installer.discard(plan.value.token); Outcome.Ok("already in the pack") }
                            else installer.applyAddition(sandboxId, plan.value.token).let {
                                if (it is Outcome.Ok && plan.value.dependencies.isNotEmpty()) Outcome.Ok("+${plan.value.dependencies.size} dependencies") else it
                            }
                        }
                    }
                }
                is Change.Remove -> editor.remove(sandboxId, change.ids)
                is Change.Update -> {
                    if (!updatesChecked) { (editor.checkUpdates(sandboxId) { warnings += it } as? Outcome.Failure)?.let { set(i, StepState.FAILED, it.error.message); return it }; updatesChecked = true }
                    editor.applyUpdates(sandboxId, setOf(change.projectId))
                }
                is Change.SetSide -> editor.setSide(sandboxId, change.projectId, change.side)
                is Change.Pin -> editor.setPinned(sandboxId, change.projectId, change.pinned)
                is Change.AddLocalFile -> editor.addLocalFile(sandboxId, change.file, change.kind, change.side)
                is Change.EditInfo -> editor.updatePackInfo(sandboxId, change.name, change.version, change.author)
            }
            when (result) {
                is Outcome.Ok -> set(i, StepState.DONE, result.value as? String)
                is Outcome.Failure -> { set(i, StepState.FAILED, result.error.message); return Outcome.Failure(result.error) }
            }
        }

        val last = steps.lastIndex
        set(last, StepState.RUNNING)
        val before = (repository.loadDetails(pack) as? Outcome.Ok)?.value ?: return Outcome.Failure(CoreError.Stale("Pack could not be read."))
        val after = (repository.loadDetails(sandboxId) as? Outcome.Ok)?.value ?: return Outcome.Failure(CoreError.Stale("Result could not be read."))
        val (projects, info) = SemanticDiff.compute(before, after.copy(summary = after.summary.copy(id = before.summary.id)), explicitlyAdded)
        val files = withContext(Dispatchers.IO) {
            (trackedFiles(root) + trackedFiles(sandbox)).distinct().sorted().mapNotNull { rel ->
                val a = root.resolve(rel).takeIf { it.isRegularFile() }
                val b = sandbox.resolve(rel).takeIf { it.isRegularFile() }
                if (rel.endsWith(".json") || a == null || b == null) TextDiff.diff(rel, a?.readText(), b?.readText())
                else if (hashOf(a) != hashOf(b)) FileDiff(rel, emptyList(), 0, 0) else null
            }
        }
        set(last, StepState.DONE)

        val token = UUID.randomUUID().toString()
        staged[token] = Staged(pack, sandbox, baseline)
        Outcome.Ok(StagedChangeset(token, ChangesetDiff(projects, info, files), warnings.distinct(), steps.toList()))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    /** Moves the reviewed files into the pack, unless the pack changed since staging. */
    suspend fun apply(token: String, onStep: suspend (List<Step>) -> Unit = {}): Outcome<Unit> = withContext(Dispatchers.IO) {
        val s = staged.remove(token) ?: return@withContext Outcome.Failure(CoreError.Stale("This review is outdated. Please review again."))
        val root = s.pack.path
        val steps = mutableListOf(
            Step("Check the pack was not changed meanwhile", StepState.RUNNING),
            Step("Write pakku.json and pakku-lock.json", StepState.PENDING),
            Step("Write local files", StepState.PENDING),
            Step("Clean up sandbox", StepState.PENDING),
        )
        suspend fun set(i: Int, state: StepState, detail: String? = null) { steps[i] = steps[i].copy(state = state, detail = detail); onStep(steps.toList()) }
        onStep(steps.toList())

        val current = trackedFiles(root).associateWith { hashOf(root.resolve(it)) }
        if (current != s.baseline) {
            set(0, StepState.FAILED, "files changed on disk")
            s.dir.toFile().deleteRecursively()
            return@withContext Outcome.Failure(CoreError.Stale("The pack was changed outside of this review. Please review again."))
        }
        set(0, StepState.DONE)

        try {
            set(1, StepState.RUNNING)
            for (name in listOf("pakku.json", "pakku-lock.json")) {
                val src = s.dir.resolve(name)
                if (src.exists()) replace(src, root.resolve(name))
            }
            set(1, StepState.DONE)

            set(2, StepState.RUNNING)
            val stagedPakku = trackedFiles(s.dir).filter { it.startsWith(".pakku/") }.toSet()
            val livePakku = trackedFiles(root).filter { it.startsWith(".pakku/") }.toSet()
            for (rel in stagedPakku) if (hashOf(root.resolve(rel)) != hashOf(s.dir.resolve(rel))) replace(s.dir.resolve(rel), root.resolve(rel))
            for (rel in livePakku - stagedPakku) Files.deleteIfExists(root.resolve(rel))
            set(2, StepState.DONE, "${stagedPakku.size} files")

            set(3, StepState.RUNNING)
            s.dir.toFile().deleteRecursively()
            set(3, StepState.DONE)
            Outcome.Ok(Unit)
        } catch (e: Exception) {
            Outcome.Failure(CoreError.Io(e.message ?: e.toString()))
        }
    }

    fun discard(token: String) {
        staged.remove(token)?.dir?.toFile()?.deleteRecursively()
    }

    private fun describe(c: Change) = when (c) {
        is Change.Add -> "Add ${c.hit.name} (resolve dependencies)"
        is Change.Remove -> "Remove ${c.name}" + if (c.ids.size > 1) " and ${c.ids.size - 1} unused dependencies" else ""
        is Change.Update -> "Update ${c.name}"
        is Change.SetSide -> "Set ${c.name} to ${c.side.name.lowercase()}"
        is Change.Pin -> (if (c.pinned) "Pin " else "Unpin ") + c.name
        is Change.AddLocalFile -> "Add local file ${c.file.fileName}"
        is Change.EditInfo -> "Update pack info"
    }

    private fun copyTracked(from: Path, to: Path) {
        for (rel in trackedFiles(from)) {
            val src = from.resolve(rel)
            if (!src.exists()) continue
            val dst = to.resolve(rel)
            Files.createDirectories(dst.parent)
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun replace(src: Path, dst: Path) {
        Files.createDirectories(dst.parent)
        val tmp = dst.resolveSibling(dst.fileName.toString() + ".visualpakku-tmp")
        Files.copy(src, tmp, StandardCopyOption.REPLACE_EXISTING)
        Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun hashOf(p: Path): String? = if (p.isRegularFile()) Hashing.sha1(p) else null
}
