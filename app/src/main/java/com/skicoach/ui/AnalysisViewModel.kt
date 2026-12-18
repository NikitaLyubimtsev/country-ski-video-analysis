package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.analysis.AthleteSeed
import com.skicoach.analysis.AnalysisPipeline
import com.skicoach.analysis.NoPoseDetectedException
import com.skicoach.data.CameraView
import com.skicoach.data.Technique
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AnalysisUiState(
    val progress: Float = 0f,
    val stage: String = "Готовим видео",
    val running: Boolean = true,
    val error: String? = null,
    val sessionId: String? = null,
)

class AnalysisViewModel(
    private val container: AppContainer,
    private val videoPath: String,
    private val technique: Technique,
    private val view: CameraView = CameraView.SIDE,
    private val seed: AthleteSeed? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(AnalysisUiState())
    val state: StateFlow<AnalysisUiState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        start()
    }

    fun start() {
        if (job?.isActive == true) return
        _state.update {
            it.copy(
                progress = 0f,
                stage = AnalysisPipeline.Stage.PREPARING.title,
                running = true,
                error = null,
                sessionId = null,
            )
        }
        job = viewModelScope.launch {
            try {
                val settings = container.settingsStore.settings.first()
                val session = container.pipeline.analyze(
                    videoPath = videoPath,
                    technique = technique,
                    view = view,
                    settings = settings,
                    seed = seed,
                    activity = container.contextStore.context.value,
                ) { progress ->
                    _state.update {
                        it.copy(progress = progress.fraction, stage = progress.stage.title)
                    }
                }
                _state.update {
                    it.copy(progress = 1f, running = false, sessionId = session.id)
                }
            } catch (e: NoPoseDetectedException) {
                _state.update {
                    it.copy(running = false, error = e.message ?: "Человек не найден на видео.")
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        running = false,
                        error = e.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Не удалось разобрать видео. Попробуйте более короткий фрагмент.",
                    )
                }
            }
        }
    }

    fun retry() {
        job?.cancel()
        job = null
        start()
    }
}
