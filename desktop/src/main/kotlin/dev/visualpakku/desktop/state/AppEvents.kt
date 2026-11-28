package dev.visualpakku.desktop.state

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** App-wide toast messages. */
class AppEvents {
    private val channel = Channel<String>(Channel.BUFFERED)
    val messages = channel.receiveAsFlow()
    fun toast(message: String) { channel.trySend(message) }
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
