package dev.visualpakku.desktop.state

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** A toast; errors stay longer and offer to open the log. */
data class Toast(val message: String, val isError: Boolean = false)

/** App-wide toast messages. */
class AppEvents {
    private val channel = Channel<Toast>(Channel.BUFFERED)
    val messages = channel.receiveAsFlow()
    fun toast(message: String) { if (!isNoise(message)) channel.trySend(Toast(message)) }

    /** Something went wrong: written to the log file and shown with a "Show log" action. */
    fun error(message: String, cause: Throwable? = null) {
        System.err.println("[${java.time.LocalTime.now().withNano(0)}] ERROR: $message")
        cause?.printStackTrace()
        if (!isNoise(message)) channel.trySend(Toast(message, isError = true))
    }

    /**
     * Messages not worth a toast: Pakku's "CurseForge requires the API key" comes for every
     * CurseForge project while no key is set, and the app already works without one.
     */
    private fun isNoise(message: String) = message.contains("requires the CurseForge API key", ignoreCase = true)

    init { AppErrors.sink = { message, cause -> error(message, cause) } }
}

/**
 * Last line of defence for coroutines in view models: anything they don't handle ends up here
 * (logged and shown) instead of leaving a screen spinning forever.
 */
object AppErrors {
    @Volatile var sink: (String, Throwable?) -> Unit = { m, e -> System.err.println("ERROR: $m"); e?.printStackTrace() }
    fun report(e: Throwable) = sink(
        dev.visualpakku.desktop.i18n.tr("Something went wrong: ${e.message ?: e.javaClass.simpleName}", "Etwas ist schiefgelaufen: ${e.message ?: e.javaClass.simpleName}"), e)
}

/** Long-running work shown as non-blocking progress indicators. */
class Operations {
    data class Op(val id: Long, val label: String)

    private val nextId = AtomicLong()
    private val _running = MutableStateFlow<List<Op>>(emptyList())
    val running: StateFlow<List<Op>> = _running.asStateFlow()

    suspend fun <T> track(label: String, block: suspend () -> T): T {
        val op = Op(nextId.incrementAndGet(), label)
        _running.update { it + op }
        try {
            return block()
        } finally {
            _running.update { list -> list.filterNot { it.id == op.id } }
        }
    }
}
