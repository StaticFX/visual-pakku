package dev.visualpakku.desktop

import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/**
 * Notices when the UI thread is blocked: a background thread posts a no-op to it every 100 ms and
 * waits; if that takes longer than [thresholdMs], what the UI thread was doing at that moment goes
 * into the log ("[ui-stall] 840 ms …" plus the stack), so lag can be traced to its cause.
 */
object UiStallWatchdog {
    fun start(thresholdMs: Long = 250) {
        Thread({
            var ui: Thread? = null
            runCatching { SwingUtilities.invokeAndWait { ui = Thread.currentThread() } }
            val main = ui ?: return@Thread
            while (true) {
                val done = AtomicBoolean(false)
                val start = System.nanoTime()
                SwingUtilities.invokeLater { done.set(true) }
                var sample: Array<StackTraceElement>? = null
                while (!done.get()) {
                    Thread.sleep(20)
                    if (sample == null && (System.nanoTime() - start) / 1_000_000 > thresholdMs) sample = main.stackTrace
                }
                val ms = (System.nanoTime() - start) / 1_000_000
                if (ms > thresholdMs && sample != null) {
                    // our own frames first: that's where the time goes
                    val ours = sample.filter { it.className.startsWith("dev.visualpakku") }.take(12)
                    println("[ui-stall] UI thread blocked for $ms ms. It was at:\n" +
                        (ours.ifEmpty { sample.take(12).toList() }).joinToString("\n") { "    at $it" })
                }
                Thread.sleep(100)
            }
        }, "ui-stall-watchdog").apply { isDaemon = true }.start()
    }
}
