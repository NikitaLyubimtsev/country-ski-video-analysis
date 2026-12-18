package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.analysis.AnalysisPipeline
import com.skicoach.data.CameraView
import com.skicoach.data.MultiViewDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MultiAnalysisState(
    val index: Int = 0,
    val total: Int = 0,
    val view: CameraView = CameraView.SIDE,
    val stage: String = "Готовим видео",
    val progress: Float = 0f,
    val running: Boolean = true,
    val error: String? = null,
    val sessionIds: List<String> = emptyList(),
)

class MultiAnalysisViewModel(
    private val container: AppContainer,
    private val draft: MultiViewDraft,
) : ViewModel() {

    private val _state = MutableStateFlow(
        MultiAnalysisState(total = draft.views.size)
    )
    val state: StateFlow<MultiAnalysisState> = _state.asStateFlow()

    init {
        start()
    }

    fun start() {
        viewModelScope.launch {
            val ids = ArrayList<String>()
            val total = draft.views.size.coerceAtLeast(1)
            try {
                val settings = container.settingsStore.settings.first()
                draft.views.forEachIndexed { index, view ->
                    val capture = draft.captureFor(view) ?: return@forEachIndexed
                    _state.update {
                        it.copy(
                            index = index,
                            total = total,
                            view = view,
                            stage = "Готовим видео",
                            progress = index.toFloat() / total,
                            error = null,
                        )
                    }
                    val session = container.pipeline.analyze(
                        videoPath = capture.videoPath,
                        technique = draft.technique,
                        view = view,
                        settings = settings,
                        seed = capture.seed,
                        activity = container.contextStore.context.value,
                    ) { progress ->
                        _state.update {
                            it.copy(
                                stage = progress.stage.title,
                                progress = (index + progress.fraction) / total,
                                view = view,
                            )
                        }
                    }
                    ids += session.id
                }
                container.multiViewDraft = null
                _state.update {
                    it.copy(
                        running = false,
                        progress = 1f,
                        sessionIds = ids,
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update {
                    it.copy(
                        running = false,
                        error = e.message?.takeIf { message -> message.isNotBlank() }
                            ?: "Не удалось разобрать один из ракурсов.",
                    )
                }
            }
        }
    }
}
