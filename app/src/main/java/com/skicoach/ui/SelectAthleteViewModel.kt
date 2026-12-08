package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.analysis.AthletePicker
import com.skicoach.analysis.PickerFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

data class SelectAthleteState(
    val loading: Boolean = true,
    val frame: PickerFrame? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String? = null,
    val selectedIndex: Int? = null,
)

class SelectAthleteViewModel(
    container: AppContainer,
    private val videoPath: String,
) : ViewModel() {

    private val picker = AthletePicker(container.appContext)
    private val _state = MutableStateFlow(SelectAthleteState())
    val state: StateFlow<SelectAthleteState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) { picker.open(videoPath) }
            if (!opened) {
                _state.update {
                    it.copy(loading = false, error = "Не удалось открыть видео для выбора спортсмена.")
                }
                return@launch
            }
            val duration = min(picker.durationMs, MAX_ANALYSIS_MS)
            _state.update { it.copy(durationMs = duration) }
            load((duration * 0.35f).toLong())
        }
    }

    fun seekTo(fraction: Float) {
        val duration = _state.value.durationMs
        if (duration <= 0L) return
        load((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun select(index: Int) {
        val frame = _state.value.frame ?: return
        if (index !in frame.candidates.indices) return
        _state.update { it.copy(selectedIndex = index) }
    }

    private fun load(positionMs: Long) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, selectedIndex = null) }
            val frame = withContext(Dispatchers.IO) { picker.grab(positionMs) }
            if (frame == null) {
                _state.update {
                    it.copy(loading = false, error = "Не удалось получить кадр. Попробуйте другое положение ползунка.")
                }
            } else {
                _state.update {
                    it.copy(
                        loading = false,
                        frame = frame,
                        positionMs = positionMs,
                        error = null,
                        selectedIndex = null,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        picker.close()
        super.onCleared()
    }

    companion object {
        private const val MAX_ANALYSIS_MS = 30_000L
    }
}
