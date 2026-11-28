package dev.visualpakku.desktop.state

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.export.ExportFormat
import dev.visualpakku.core.export.ExportResult
import dev.visualpakku.core.export.PackExporter
import dev.visualpakku.core.model.PackSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.file.Path

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val format: ExportFormat) : ExportState
    data class Done(val format: ExportFormat, val result: ExportResult) : ExportState
    data class Failed(val format: ExportFormat, val message: String) : ExportState
}

class ExportViewModel(
    val pack: PackSummary,
    private val exporter: PackExporter,
    private val settings: SettingsStore,
    private val operations: Operations,
) : ViewModel() {
    val formats: Set<ExportFormat> = exporter.availableFormats(pack.target)

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private val _targetDir = MutableStateFlow(
        settings.read().lastExportDir?.let(Path::of) ?: Path.of(System.getProperty("user.home"), "Downloads")
    )
    val targetDir: StateFlow<Path> = _targetDir.asStateFlow()

    fun setTargetDir(dir: Path) {
        _targetDir.value = dir
        scope.launch { settings.write(settings.read().copy(lastExportDir = dir.toString())) }
    }

    fun export(format: ExportFormat) {
        if (_state.value is ExportState.Running) return
        _state.value = ExportState.Running(format)
        scope.launch {
            val r = operations.track(tr("Exporting ${format.displayName}", "Exportiere ${format.displayName}")) { exporter.export(pack.id, format, _targetDir.value) }
            _state.value = when (r) {
                is Outcome.Ok -> ExportState.Done(format, r.value)
                is Outcome.Failure -> ExportState.Failed(format, r.error.message)
            }
        }
    }
}
