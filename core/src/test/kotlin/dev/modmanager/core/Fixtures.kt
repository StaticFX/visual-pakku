package dev.modmanager.core

import java.nio.file.Path

object Fixtures {
    fun pack(name: String): Path =
        Path.of(requireNotNull(Fixtures::class.java.getResource("/packs/$name")) { "fixture $name missing" }.toURI())
}

fun <T> Outcome<T>.orFail(): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Failure -> throw AssertionError("expected Ok, got ${error.message}")
}
