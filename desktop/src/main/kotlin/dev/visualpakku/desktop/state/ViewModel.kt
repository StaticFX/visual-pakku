package dev.visualpakku.desktop.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Minimal ViewModel: a main-thread scope that lives as long as the screen. */
abstract class ViewModel {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> AppErrors.report(e) })
    open fun dispose() = scope.cancel()
}
