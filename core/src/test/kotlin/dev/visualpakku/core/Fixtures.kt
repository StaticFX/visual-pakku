package dev.visualpakku.core

import java.nio.file.Path

object Fixtures {
    fun pack(name: String): Path =
        Path.of(requireNotNull(Fixtures::class.java.getResource("/packs/$name")) { "fixture $name missing" }.toURI())
}

fun <T> Outcome<T>.orFail(): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Failure -> throw AssertionError("expected Ok, got ${error.message}")
}

/** Copies a fixture pack into a fresh temp dir so tests can modify it. */
fun Fixtures.copyOf(name: String): java.nio.file.Path {
    val target = java.nio.file.Files.createTempDirectory("pack-$name")
    pack(name).toFile().copyRecursively(target.toFile(), overwrite = true)
    return target
}
