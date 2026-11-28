package dev.visualpakku.core

import dev.visualpakku.core.i18n.tr

import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackSummary
import java.nio.file.Path

/** Errors surfaced to the UI. Messages are user-facing (German). */
sealed class CoreError(val message: String) {
    class NotAPack(val dir: Path) : CoreError(tr("Not a Pakku pack: there is no pakku-lock.json in \"$dir\".", "Kein Pakku-Pack: In \"$dir\" gibt es keine pakku-lock.json."))
    class InvalidPack(val dir: Path, detail: String) : CoreError(tr("Could not read the pack: $detail", "Pack konnte nicht gelesen werden: $detail"))
    class Io(detail: String) : CoreError(tr("File error: $detail", "Dateifehler: $detail"))
    class AlreadyExists(val path: Path) : CoreError(tr("Already exists: $path", "Existiert bereits: $path"))
    class ProjectNotFound(val id: String) : CoreError(tr("Project not found: $id", "Projekt nicht gefunden: $id"))
    class Pakku(detail: String) : CoreError(detail)
    class Network(detail: String) : CoreError(tr("Network error: $detail", "Netzwerkfehler: $detail"))
    class Stale(detail: String) : CoreError(detail)
    /** A git operation that can't go on as is; the UI offers a way out (see [GitProblem]). */
    class Git(val problem: dev.visualpakku.core.git.GitProblem, detail: String) : CoreError(detail)
}

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Failure(val error: CoreError) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Failure -> this
}

/** Read access to packs. The UI depends on this interface only, never on Pakku. */
interface PackRepository {
    suspend fun loadSummary(id: PackId): Outcome<PackSummary>
    suspend fun loadDetails(id: PackId): Outcome<PackDetails>

    /** Checks that [dir] contains a Pakku pack and returns its id. */
    suspend fun identify(dir: Path): Outcome<PackId>
}
