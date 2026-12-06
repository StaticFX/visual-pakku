package dev.visualpakku.core.changes

import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.Side
import java.nio.file.Path
import java.util.UUID

/**
 * One staged modification of a pack ("an item in the cart"). Nothing touches the pack until the
 * whole changeset is reviewed and applied.
 */
@kotlinx.serialization.Serializable
sealed interface Change {
    val key: String
    /** Project this change is about, if any (to mark it as pending in lists). */
    val projectId: String? get() = null

    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("add")
    data class Add(val hit: SearchHit, val kind: ProjectKind, override val key: String = UUID.randomUUID().toString()) : Change
    /** [ids] = the project plus orphaned dependencies the user chose to remove too. */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("remove")
    data class Remove(override val projectId: String, val name: String, val ids: Set<String>, override val key: String = "remove:$projectId") : Change
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("update")
    data class Update(override val projectId: String, val name: String, val toFile: String?, override val key: String = "update:$projectId") : Change
    /** Use another file of the project (e.g. an older one that works with the pack), and pin it. */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("version")
    data class SetVersion(override val projectId: String, val name: String, val fileIds: Map<String, String>, val fileName: String,
                          override val key: String = "version:$projectId") : Change
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("side")
    data class SetSide(override val projectId: String, val name: String, val side: Side, override val key: String = "side:$projectId") : Change
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("pin")
    data class Pin(override val projectId: String, val name: String, val pinned: Boolean, override val key: String = "pin:$projectId") : Change
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("local-file")
    data class AddLocalFile(@kotlinx.serialization.Serializable(with = PathAsString::class) val file: Path, val kind: ProjectKind, val side: Side,
                            override val key: String = "local:$file") : Change
    /** Link a local file or project to a platform source found by a resync ([findingKey]). */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("resync")
    data class Resync(val findingKey: String, val label: String, override val projectId: String? = null, override val key: String = findingKey) : Change
    /** The project's pakku.json settings from the form in the detail panel. */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("settings")
    data class Settings(override val projectId: String, val name: String, val settings: dev.visualpakku.core.model.ProjectSettings,
                        override val key: String = "settings:$projectId") : Change
    /** The pack's mod loader version ([loader] e.g. "neoforge") from [from] to [to]. */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("loader")
    data class SetLoader(val loader: String, val from: String, val to: String, override val key: String = "loader") : Change
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("info")
    data class EditInfo(val name: String, val version: String, val author: String, override val key: String = "info") : Change
    /**
     * A config file of the pack ([relPath], e.g. "config/example-client.toml") with its new [text].
     * [options] is how many options differ, for the list; [projectId] the mod it belongs to.
     */
    /**
     * Take the new version [versionNumber] of the modpack the pack is based on ([modpack]), from the
     * downloaded [archive]: only the [accepted] merge items; [files] are the pack files it touches.
     */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("base")
    data class UpdateBase(
        val modpack: String, val fromVersion: String, val versionNumber: String, val versionId: String, val archive: String,
        val accepted: Set<String>, val files: Set<String>, override val key: String = "base",
    ) : Change
    /**
     * Files a Studio tool writes ([tool], e.g. "identity"): pack-relative path → new text, null deletes
     * it. [overrides] are folders (or files) to list in pakku.json, with their side. [label] and
     * [summary] say in words what it does, for the list and the review.
     */
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("files")
    data class EditFiles(
        val tool: String, val label: String, val files: Map<String, String?>,
        val overrides: Map<String, dev.visualpakku.core.pakku.OverrideScope> = emptyMap(),
        val summary: String? = null, override val key: String = "files:$tool",
        /** Override entries to take off pakku.json (files this change removes from the pack). */
        val dropOverrides: List<String> = emptyList(),
    ) : Change
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("config")
    data class EditConfig(val relPath: String, val text: String, val options: Int, override val projectId: String? = null,
                          override val key: String = "config:$relPath") : Change
}

/** Paths in stored changes are written as plain strings. */
object PathAsString : kotlinx.serialization.KSerializer<Path> {
    override val descriptor = kotlinx.serialization.descriptors.PrimitiveSerialDescriptor("Path", kotlinx.serialization.descriptors.PrimitiveKind.STRING)
    override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: Path) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): Path = Path.of(decoder.decodeString())
}

enum class StepState { PENDING, RUNNING, DONE, FAILED, SKIPPED }

/** One line in the live progress log. */
data class Step(val label: String, val state: StepState, val detail: String? = null)

// -- diff --

enum class ProjectChangeKind { ADDED, REMOVED, UPDATED, SIDE_CHANGED, PINNED, UNPINNED }

data class ProjectChange(
    val kind: ProjectChangeKind,
    val name: String,
    val before: String? = null,
    val after: String? = null,
    /** Pulled in as a dependency rather than chosen by the user. */
    val asDependency: Boolean = false,
    /** The project's id in the pack (Pakku id), to open it; null if unknown. */
    val entryId: String? = null,
    /** A slug to look the project up when it isn't in the pack (anymore). */
    val slug: String? = null,
)

enum class LineKind { CONTEXT, ADDED, REMOVED }
data class DiffLine(val kind: LineKind, val text: String, val oldLine: Int?, val newLine: Int?)
data class Hunk(val header: String, val lines: List<DiffLine>)
data class FileDiff(val path: String, val hunks: List<Hunk>, val added: Int, val removed: Int, val isNew: Boolean = false, val isDeleted: Boolean = false)

data class ChangesetDiff(
    val projects: List<ProjectChange>,
    /** e.g. "Version" to ("0.1.0" to "0.2.0") */
    val info: List<Triple<String, String, String>>,
    val files: List<FileDiff>,
) {
    val isEmpty: Boolean get() = projects.isEmpty() && info.isEmpty() && files.isEmpty()
}

/** Result of a dry run: the exact outcome, ready to apply. */
data class StagedChangeset(val token: String, val diff: ChangesetDiff, val warnings: List<String>, val steps: List<Step>)
