package dev.visualpakku.core.changes

import dev.visualpakku.core.i18n.trn

import dev.visualpakku.core.i18n.tr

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
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import dev.visualpakku.core.local.SafePaths
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.walk
import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.resync.PackResync

/**
 * Dry-runs a changeset on a copy of the pack (the exact same Pakku operations as a real run),
 * computes the diff from that copy, and on apply moves exactly the reviewed files into the pack.
 */
class ChangesetRunner(
    private val repository: PackRepository,
    private val editor: PackEditor,
    private val installer: ProjectInstaller,
    private val resync: PackResync? = null,
    private val base: dev.visualpakku.core.base.BaseUpdater? = null,
) {
    /** [configs]: config files (pack-relative) the changeset edits; they're tracked like the pakku files. */
    private class Staged(val pack: PackId, val dir: Path, val baseline: Map<String, String?>, val configs: Set<String>)

    private val staged = ConcurrentHashMap<String, Staged>()

    /** Files a changeset may modify, relative to the pack root. Everything else stays untouched. */
    private fun trackedFiles(root: Path, configs: Set<String> = emptySet()): List<String> = buildList {
        add("pakku.json"); add("pakku-lock.json")
        addAll(configs)
        val pakkuDir = root.resolve(".pakku")
        // regular files only: a link in .pakku/ would make the review read or write somewhere else
        if (pakkuDir.isDirectory(LinkOption.NOFOLLOW_LINKS)) pakkuDir.walk().filter { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) }.forEach { add(root.relativize(it).invariantSeparatorsPathString) }
    }

    suspend fun stage(pack: PackId, changes: List<Change>, onStep: suspend (List<Step>) -> Unit = {}): Outcome<StagedChangeset> = try {
        val steps = changes.map { Step(describe(it), StepState.PENDING) }.toMutableList()
        steps.add(0, Step(tr("Copy the pack", "Pack kopieren"), StepState.PENDING))
        steps.add(Step(tr("Compare the result", "Ergebnis vergleichen"), StepState.PENDING))
        suspend fun set(i: Int, state: StepState, detail: String? = null) { steps[i] = steps[i].copy(state = state, detail = detail); onStep(steps.toList()) }

        set(0, StepState.RUNNING)
        val root = pack.path
        // config edits and the files a modpack update touches are tracked like the pakku files
        val configs = (changes.filterIsInstance<Change.EditConfig>().map { it.relPath } +
            changes.filterIsInstance<Change.UpdateBase>().flatMap { it.files } +
            changes.filterIsInstance<Change.EditFiles>().flatMap { it.files.keys }).toSet()
        // every file the review reads or writes must be inside the pack for real (no link on the way, not .git)
        val unsafe = configs.firstOrNull { SafePaths.touchesGit(it) || SafePaths.inside(root, it) == null }
        if (unsafe != null) {
            set(0, StepState.FAILED, unsafe)
            return Outcome.Failure(CoreError.Pakku(tr("Not inside the pack: $unsafe", "Nicht im Pack: $unsafe")))
        }
        val baseline = withContext(Dispatchers.IO) { trackedFiles(root, configs).associateWith { hashOf(root.resolve(it)) } }
        val sandbox = withContext(Dispatchers.IO) { Files.createTempDirectory("visual-pakku-stage") }
        withContext(Dispatchers.IO) { copyTracked(root, sandbox, configs) }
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
                            if (plan.value.newProjectCount == 0) { installer.discard(plan.value.token); Outcome.Ok(tr("already in the pack", "schon im Pack")) }
                            else installer.applyAddition(sandboxId, plan.value.token).let {
                                if (it is Outcome.Ok && plan.value.dependencies.isNotEmpty()) Outcome.Ok(trn(plan.value.dependencies.size, "+1 dependency", "+${plan.value.dependencies.size} dependencies", "+1 Abhängigkeit", "+${plan.value.dependencies.size} Abhängigkeiten")) else it
                            }
                        }
                    }
                }
                is Change.Remove -> editor.remove(sandboxId, change.ids)
                is Change.Update -> {
                    if (!updatesChecked) { (editor.checkUpdates(sandboxId) { warnings += it } as? Outcome.Failure)?.let { set(i, StepState.FAILED, it.error.message); return it }; updatesChecked = true }
                    editor.applyUpdates(sandboxId, setOf(change.projectId))
                }
                is Change.SetVersion -> editor.setVersion(sandboxId, change.projectId, change.fileIds).let { r ->
                    if (r is Outcome.Ok) editor.setPinned(sandboxId, change.projectId, true) else r
                }
                is Change.SetSide -> editor.setSide(sandboxId, change.projectId, change.side)
                is Change.Pin -> editor.setPinned(sandboxId, change.projectId, change.pinned)
                is Change.AddLocalFile -> editor.addLocalFile(sandboxId, change.file, change.kind, change.side)
                is Change.EditInfo -> editor.updatePackInfo(sandboxId, change.name, change.version, change.author)
                is Change.SetLoader -> editor.setLoaderVersion(sandboxId, change.loader, change.to)
                is Change.Settings -> editor.setProjectSettings(sandboxId, change.projectId, change.settings)
                is Change.EditConfig -> withContext(Dispatchers.IO) {
                    val target = SafePaths.inside(sandbox, change.relPath)
                    if (target == null) Outcome.Failure(CoreError.Pakku("Not inside the pack: ${change.relPath}"))
                    else { SafePaths.writeAtomically(target, change.text); Outcome.Ok(Unit) }
                }
                is Change.EditFiles -> withContext(Dispatchers.IO) {
                    val outside = change.files.keys.firstOrNull { SafePaths.inside(sandbox, it) == null }
                    if (outside != null) Outcome.Failure(CoreError.Pakku("Not inside the pack: $outside"))
                    else {
                        for ((rel, text) in change.files) {
                            val target = SafePaths.require(sandbox, rel)
                            if (text == null) Files.deleteIfExists(target)
                            else SafePaths.writeAtomically(target, text)
                        }
                        // listed in pakku.json so exports and syncs carry them (pakku.json is tracked: the review shows it)
                        change.dropOverrides.forEach { dev.visualpakku.core.pakku.PakkuOverrides.remove(sandbox, it) }
                        change.overrides.forEach { (entry, scope) -> dev.visualpakku.core.pakku.PakkuOverrides.ensure(sandbox, entry, scope) }
                        Outcome.Ok(change.summary)
                    }
                }
                is Change.UpdateBase -> base?.applyTo(sandboxId, Path.of(change.archive), change.versionId, change.versionNumber, change.accepted)
                    ?: Outcome.Failure(CoreError.Stale(tr("Modpack updates aren't available.", "Modpack-Updates sind nicht verfügbar.")))
                is Change.Resync -> resync?.apply(sandboxId, change.findingKey)
                    ?: Outcome.Failure(CoreError.Stale(tr("Linking sources isn't available.", "Quellen verknüpfen ist nicht verfügbar.")))
            }
            when (result) {
                is Outcome.Ok -> set(i, StepState.DONE, result.value as? String)
                is Outcome.Failure -> { set(i, StepState.FAILED, result.error.message); return Outcome.Failure(result.error) }
            }
        }

        val last = steps.lastIndex
        set(last, StepState.RUNNING)
        val before = (repository.loadDetails(pack) as? Outcome.Ok)?.value ?: return Outcome.Failure(CoreError.Stale(tr("The pack could not be read.", "Das Pack konnte nicht gelesen werden.")))
        val after = (repository.loadDetails(sandboxId) as? Outcome.Ok)?.value ?: return Outcome.Failure(CoreError.Stale(tr("The result could not be read.", "Das Ergebnis konnte nicht gelesen werden.")))
        val (projects, info) = SemanticDiff.compute(before, after.copy(summary = after.summary.copy(id = before.summary.id)), explicitlyAdded)
        val files = withContext(Dispatchers.IO) {
            (trackedFiles(root, configs) + trackedFiles(sandbox, configs)).distinct().sorted().mapNotNull { rel ->
                val a = root.resolve(rel).takeIf { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) }
                val b = sandbox.resolve(rel).takeIf { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) }
                val binary = rel.substringAfterLast('.').lowercase() in BINARY
                if (binary) { if (hashOf(a ?: root.resolve(rel)) != hashOf(b ?: sandbox.resolve(rel))) FileDiff(rel, emptyList(), 0, 0, isNew = a == null, isDeleted = b == null) else null }
                else if (rel.endsWith(".json") || rel in configs || a == null || b == null) TextDiff.diff(rel, a?.readText(), b?.readText())
                else if (hashOf(a) != hashOf(b)) FileDiff(rel, emptyList(), 0, 0) else null
            }
        }
        set(last, StepState.DONE)

        val token = UUID.randomUUID().toString()
        staged[token] = Staged(pack, sandbox, baseline, configs)
        Outcome.Ok(StagedChangeset(token, ChangesetDiff(projects, info, files), warnings.distinct(), steps.toList()))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    /** Moves the reviewed files into the pack, unless the pack changed since staging. */
    suspend fun apply(token: String, onStep: suspend (List<Step>) -> Unit = {}): Outcome<Unit> = withContext(Dispatchers.IO) {
        val s = staged.remove(token) ?: return@withContext Outcome.Failure(CoreError.Stale(tr("This review is outdated. Please review again.", "Diese Prüfung ist veraltet. Bitte erneut prüfen.")))
        val root = s.pack.path
        val steps = mutableListOf(
            Step(tr("Check that the pack wasn't changed meanwhile", "Prüfen, ob das Pack zwischendurch geändert wurde"), StepState.RUNNING),
            Step(tr("Write the mod list and pack info", "Mod-Liste und Pack-Infos schreiben"), StepState.PENDING),
            Step(tr("Write local files and configs", "Lokale Dateien und Configs schreiben"), StepState.PENDING),
            Step(tr("Clean up the copy", "Kopie aufräumen"), StepState.PENDING),
        )
        suspend fun set(i: Int, state: StepState, detail: String? = null) { steps[i] = steps[i].copy(state = state, detail = detail); onStep(steps.toList()) }
        onStep(steps.toList())

        val current = trackedFiles(root, s.configs).associateWith { hashOf(root.resolve(it)) }
        if (current != s.baseline) {
            set(0, StepState.FAILED, tr("files changed on disk", "Dateien auf der Festplatte geändert"))
            s.dir.toFile().deleteRecursively()
            return@withContext Outcome.Failure(CoreError.Stale(tr("The pack was changed outside of this review. Please review again.", "Das Pack wurde außerhalb dieser Prüfung geändert. Bitte erneut prüfen.")))
        }
        set(0, StepState.DONE)

        try {
            set(1, StepState.RUNNING)
            for (name in listOf("pakku.json", "pakku-lock.json")) {
                val src = s.dir.resolve(name)
                if (src.exists()) replace(src, SafePaths.require(root, name))
            }
            set(1, StepState.DONE)

            set(2, StepState.RUNNING)
            val stagedPakku = trackedFiles(s.dir).filter { it.startsWith(".pakku/") }.toSet()
            val livePakku = trackedFiles(root).filter { it.startsWith(".pakku/") }.toSet()
            // every destination is checked again: inside the pack, no link on the way
            for (rel in stagedPakku) if (hashOf(root.resolve(rel)) != hashOf(s.dir.resolve(rel))) replace(s.dir.resolve(rel), SafePaths.require(root, rel))
            for (rel in livePakku - stagedPakku) Files.deleteIfExists(SafePaths.require(root, rel))
            // edited configs
            for (rel in s.configs) {
                val staged = s.dir.resolve(rel)
                val dst = SafePaths.require(root, rel)
                // a file the changeset removed (a modpack update can drop files) goes from the pack too
                if (staged.exists()) replace(staged, dst) else Files.deleteIfExists(dst)
            }
            val written = stagedPakku.size + s.configs.size
            set(2, StepState.DONE, trn(written, "1 file", "$written files", "1 Datei", "$written Dateien"))

            set(3, StepState.RUNNING)
            s.dir.toFile().deleteRecursively()
            set(3, StepState.DONE)
            Outcome.Ok(Unit)
        } catch (e: Throwable) { CoreLog.caught(e)
            Outcome.Failure(CoreError.Io(e.message ?: e.toString()))
        }
    }

    fun discard(token: String) {
        staged.remove(token)?.dir?.toFile()?.deleteRecursively()
    }

    private fun describe(c: Change) = when (c) {
        is Change.Add -> tr("Add ${c.hit.name} and its dependencies", "${c.hit.name} mit Abhängigkeiten hinzufügen")
        is Change.Remove -> tr("Remove ${c.name}", "${c.name} entfernen") + if (c.ids.size > 1) trn(c.ids.size - 1, " and 1 unused dependency", " and ${c.ids.size - 1} unused dependencies", " und 1 ungenutzte Abhängigkeit", " und ${c.ids.size - 1} ungenutzte Abhängigkeiten") else ""
        is Change.Update -> tr("Update ${c.name}", "${c.name} aktualisieren")
        is Change.SetVersion -> tr("Change ${c.name} to ${c.fileName}", "${c.name} auf ${c.fileName} ändern")
        is Change.SetSide -> when (c.side) {
            Side.CLIENT -> tr("Set ${c.name} to client only", "${c.name} nur auf den Client")
            Side.SERVER -> tr("Set ${c.name} to server only", "${c.name} nur auf den Server")
            Side.BOTH -> tr("Set ${c.name} to client and server", "${c.name} auf Client und Server")
        }
        is Change.Pin -> if (c.pinned) tr("Pin ${c.name}", "${c.name} festhalten") else tr("Unpin ${c.name}", "${c.name} freigeben")
        is Change.AddLocalFile -> tr("Add local file ${c.file.fileName}", "Lokale Datei ${c.file.fileName} hinzufügen")
        is Change.EditInfo -> tr("Update pack info", "Pack-Infos aktualisieren")
        is Change.SetLoader -> Loader(c.loader, c.to).displayName.let { l -> tr("$l ${c.from} → ${c.to}", "$l ${c.from} → ${c.to}") }
        is Change.Settings -> tr("Change the settings of ${c.name}", "Einstellungen von ${c.name} ändern")
        is Change.Resync -> c.label
        is Change.EditConfig -> tr("Edit ${c.relPath}", "${c.relPath} bearbeiten")
        is Change.EditFiles -> c.label
        is Change.UpdateBase -> tr("Update ${c.modpack} ${c.fromVersion} → ${c.versionNumber}", "${c.modpack} ${c.fromVersion} → ${c.versionNumber} aktualisieren")
    }

    private fun copyTracked(from: Path, to: Path, configs: Set<String> = emptySet()) {
        for (rel in trackedFiles(from, configs)) {
            val src = SafePaths.inside(from, rel) ?: continue
            if (!src.isRegularFile(LinkOption.NOFOLLOW_LINKS)) continue
            val dst = to.resolve(rel)
            Files.createDirectories(dst.parent)
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** [dst] was checked with [SafePaths.inside]; the copy goes through a fresh temp file, so a link at [dst] is replaced, not followed. */
    private fun replace(src: Path, dst: Path) = SafePaths.copyAtomically(src, dst)

    /** Links count as missing: their target isn't part of the pack. */
    private fun hashOf(p: Path): String? = if (p.isRegularFile(LinkOption.NOFOLLOW_LINKS)) Hashing.sha1(p) else null

    private companion object {
        /** Shown as "changed", never as text. */
        val BINARY = setOf("jar", "zip", "png", "jpg", "jpeg", "gif", "ogg", "nbt", "dat", "mca", "class", "ttf", "otf")
    }
}
