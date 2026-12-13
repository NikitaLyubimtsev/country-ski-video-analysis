package com.skicoach.ui

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Transformer
import com.skicoach.AppContainer
import com.skicoach.analysis.Mp4Rotation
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
    /** Поворот из tkhd/метаданных: для него делаем нормализацию с перекодированием. */
    val sourceRotation: Int = 0,
    /** Ручная поправка ориентации, если автоматика ошиблась. */
    val rotationAdjustment: Int = 0,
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
            val metadataRotation = withContext(Dispatchers.IO) { readMetadataRotation(sourcePath) }
            val tkhdRotation = withContext(Dispatchers.IO) {
                Mp4Rotation.displayRotation(File(sourcePath))
            }
            Log.d("Rotation", "metadata=$metadataRotation tkhd=$tkhdRotation file=$sourcePath")
            // PlayerView уже применяет metadata (например, 90), а правильная
            // ориентация из tkhd может отличаться на 180. Компенсируем это
            // только для превью; выходное видео получает tkhd-ориентацию.
            val autoPreviewAdjustment = if (
                metadataRotation != 0 && tkhdRotation != 0 && metadataRotation != tkhdRotation
            ) {
                (tkhdRotation - metadataRotation + 360) % 360
            } else {
                0
            }
            _state.update {
                it.copy(
                    durationMs = duration,
                    startMs = 0L,
                    endMs = minOf(duration, MAX_SPAN_MS),
                    rotationAdjustment = autoPreviewAdjustment,
                    sourceRotation = if (tkhdRotation != 0) tkhdRotation else metadataRotation,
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

    fun rotateBy90() {
        _state.update {
            it.copy(
                rotationAdjustment = (it.rotationAdjustment + 90) % 360,
                error = null,
            )
        }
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
        startLossless(start, end, output)
    }

    private fun startFrameNormalizer(
        start: Long,
        end: Long,
        output: File,
        rotation: Int,
    ) {
        viewModelScope.launch {
            val ok = FrameNormalizer.normalize(
                source = File(sourcePath),
                output = output,
                startMs = start,
                endMs = end,
                rotationDegrees = rotation,
            ) { progress ->
                _state.update { it.copy(progress = progress.coerceIn(0f, 0.99f)) }
            }
            if (ok) {
                _state.update {
                    it.copy(trimming = false, progress = 1f, outputPath = output.absolutePath)
                }
            } else {
                Log.w("TrimVM", "frame normalizer failed, fallback lossless")
                runCatching { output.delete() }
                startLossless(start, end, output)
            }
        }
    }

    private fun startLossless(start: Long, end: Long, output: File) {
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
                runCatching { output.delete() }
                withContext(Dispatchers.Main.immediate) {
                    startTransformer(start, end, output)
                }
            }
        }
    }

    private fun startNormalizer(
        start: Long,
        end: Long,
        output: File,
        rotation: Int,
    ) {
        Log.d("TrimVM", "normalize start rotation=$rotation")
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(File(sourcePath)))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(start)
                    .setEndPositionMs(end)
                    .build()
            )
            .build()
        val effects = Effects(
            emptyList(),
            listOf(
                ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees(rotation.toFloat())
                    .build(),
            ),
        )
        val edited = EditedMediaItem.Builder(mediaItem)
            .setFrameRate(30)
            .setEffects(effects)
            .build()
        val composition = Composition.Builder(EditedMediaItemSequence(edited)).build()
        val tx = Transformer.Builder(container.appContext)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setPortraitEncodingEnabled(true)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    _state.update {
                        it.copy(trimming = false, progress = 1f, outputPath = output.absolutePath)
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    Log.w("TrimVM", "normalize failed: ${exportException.message}", exportException)
                    runCatching { output.delete() }
                    // Если перекодирование не удалось, хотя бы сохраняем
                    // исходную ориентацию lossless-путём.
                    startLossless(start, end, output)
                }
            })
            .build()
        transformer = tx
        try {
            tx.start(composition, output.absolutePath)
        } catch (e: Exception) {
            Log.w("TrimVM", "normalize start failed: ${e.message}", e)
            runCatching { output.delete() }
            startLossless(start, end, output)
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
                            LosslessTrimmer.normalizeOrientation(
                                File(sourcePath),
                                output,
                                0,
                            )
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

    private fun readMetadataRotation(path: String): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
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
