package dev.visualpakku.core

import kotlinx.coroutines.CancellationException

/**
 * Errors core catches and turns into [Outcome.Failure] are also written to stderr, which the desktop
 * app mirrors into its log file, so a short toast still leaves the full stack trace behind.
 */
object CoreLog {
    fun caught(e: Throwable) {
        if (e is CancellationException) return
        val where = Throwable().stackTrace.getOrNull(1)?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "?"
        System.err.println("[${java.time.LocalTime.now().withNano(0)}] ERROR in $where: $e")
        e.printStackTrace()
    }
}
