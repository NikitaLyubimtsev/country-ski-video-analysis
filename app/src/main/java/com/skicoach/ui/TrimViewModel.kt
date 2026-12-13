package com.skicoach.ui

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.skicoach.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class TrimState(
    val durationMs: Long = 0L,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val trimming: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val outputPath: String? = null,
)

/**
 * Обрезка видео перед разбором через Media3 Transformer.
 * Если выбран весь ролик (или ролик короче лимита), перекодирование не запускается.
 */
class TrimViewModel(
    private val container: AppContainer,
    private val sourcePath: String,
) : ViewModel() {

    private val _state = MutableStateFlow(TrimState())
    val state: StateFlow<TrimState> = _state.asStateFlow()

    private var transformer: Transformer? = null
    private var progressJob: Job? = null

    init {
        viewModelScope.launch {
            val duration = withContext(Dispatchers.IO) { readDuration(sourcePath) }
            if (duration <= 0L) {
                _state.update {
                    it.copy(error = "Не удалось прочитать длительность видео. Можно продолжить без обрезки.")
                }
                return@launch
            }
            _state.update {
                it.copy(
                    durationMs = duration,
                    startMs = 0L,
                    endMs = minOf(duration, MAX_SPAN_MS),
                )
            }
        }
    }

    fun setRange(startMs: Long, endMs: Long) {
        val duration = _state.value.durationMs
        if (duration <= 0L) return
        var start = startMs.coerceIn(0L, duration)
        var end = endMs.coerceIn(0L, duration)
        if (end - start > MAX_SPAN_MS) {
            val oldStart = _state.value.startMs
            if (start != oldStart) {
                end = start + MAX_SPAN_MS
            } else {
                start = end - MAX_SPAN_MS
            }
        }
        if (end - start < MIN_SPAN_MS) {
            if (start + MIN_SPAN_MS <= duration) {
                end = start + MIN_SPAN_MS
            } else {
                start = (end - MIN_SPAN_MS).coerceAtLeast(0L)
            }
        }
        _state.update { it.copy(startMs = start, endMs = end, error = null) }
    }

    fun trim() {
        val state = _state.value
        if (state.trimming || state.durationMs <= 0L) return
        val start = state.startMs
        val end = state.endMs
        if (end - start < MIN_SPAN_MS) {
            _state.update { it.copy(error = "Слишком короткий фрагмент.") }
            return
        }
        if (start <= 0L && end >= state.durationMs - 150L) {
            _state.update { it.copy(outputPath = sourcePath) }
            return
        }

        val output = container.sessionStore.newVideoFile("trim")

        _state.update { it.copy(trimming = true, progress = 0.05f, error = null) }
        viewModelScope.launch {
            val lossless = withContext(Dispatchers.IO) {
                LosslessTrimmer.trim(File(sourcePath), output, start, end)
            }
            Log.d("TrimVM", "lossless=$lossless start=$start end=$end")
            if (lossless) {
                _state.update {
                    it.copy(trimming = false, progress = 1f, outputPath = output.absolutePath)
                }
            } else {
                withContext(Dispatchers.Main.immediate) {
                    startTransformer(start, end, output)
                }
            }
        }
    }

    private fun startTransformer(start: Long, end: Long, output: File) {
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(File(sourcePath)))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(start)
                    .setEndPositionMs(end)
                    .build()
            )
            .build()
        _state.update { it.copy(progress = 0f, error = null) }
        val tx = Transformer.Builder(container.appContext)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    // Transformer мог потерять/удвоить rotation — возвращаем
                    // ориентацию исходника без повторного кодирования.
                    viewModelScope.launch {
                        withContext(Dispatchers.IO) {
                            LosslessTrimmer.normalizeOrientation(File(sourcePath), output)
                        }
                        _state.update {
                            it.copy(trimming = false, progress = 1f, outputPath = output.absolutePath)
                        }
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    _state.update {
                        it.copy(
                            trimming = false,
                            error = "Не удалось обрезать видео: ${exportException.message ?: "ошибка кодирования"}. " +
                                "Можно продолжить без обрезки.",
                        )
                    }
                }
            })
            .build()
        transformer = tx
        try {
            tx.start(mediaItem, output.absolutePath)
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    trimming = false,
                    error = "Не удалось обрезать видео: ${e.message}. Можно продолжить без обрезки.",
                )
            }
            return
        }

        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            val holder = ProgressHolder()
            while (isActive && _state.value.trimming) {
                val status = tx.getProgress(holder)
                if (status == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _state.update { it.copy(progress = holder.progress / 100f) }
                }
                delay(250)
            }
        }
    }

    override fun onCleared() {
        runCatching { transformer?.cancel() }
        progressJob?.cancel()
        super.onCleared()
    }

    private fun readDuration(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    companion object {
        const val MAX_SPAN_MS = 30_000L
        private const val MIN_SPAN_MS = 1_000L
    }
}
