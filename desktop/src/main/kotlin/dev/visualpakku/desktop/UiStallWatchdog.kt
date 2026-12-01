package dev.visualpakku.desktop

import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/**
 * Notices when the UI thread is blocked: a background thread keeps posting a no-op to it and
 * waits; if that takes longer than [thresholdMs], what the UI thread was doing at that moment goes
 * into the log ("[ui-stall] 840 ms …" plus the stack), so lag can be traced to its cause.
 */
object UiStallWatchdog {
    fun start(thresholdMs: Long = 100) {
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
                    Thread.sleep(10)
                    // sampled partway in: where it's stuck, not where it's finishing
                    if (sample == null && (System.nanoTime() - start) / 1_000_000 > thresholdMs * 2 / 3) sample = main.stackTrace
                }
                val ms = (System.nanoTime() - start) / 1_000_000
                if (ms > thresholdMs && sample != null) {
                    // our own frames first: that's where the time goes
                    val ours = sample.filter { it.className.startsWith("dev.visualpakku") && "\$\$Lambda" !in it.className }.take(10)
                    println("[ui-stall] UI thread blocked for $ms ms. It was at:\n" +
                        (sample.take(4).toList() + ours).distinct().joinToString("\n") { "    at $it" })
                }
                Thread.sleep(30)
            }
        }, "ui-stall-watchdog").apply { isDaemon = true }.start()
    }
}
