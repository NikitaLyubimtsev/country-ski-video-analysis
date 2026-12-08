package com.skicoach.analysis

import android.content.Context
import com.skicoach.data.ChatSettings
import com.skicoach.data.Session
import com.skicoach.data.SessionStore
import com.skicoach.data.Technique
import kotlinx.coroutines.ensureActive
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Полный конвейер: видео → поза → метрики → разбор → сохранённая сессия.
 * Локальный разбор строится всегда, AI-тренер лишь заменяет текстовую часть,
 * если он включён и доступен.
 */
class AnalysisPipeline(
    private val context: Context,
    private val sessionStore: SessionStore,
    private val geminiCoach: GeminiCoach = GeminiCoach(context),
) {

    enum class Stage(val title: String) {
        PREPARING("Готовим видео"),
        POSE("Ищем человека и позу"),
        METRICS("Считаем метрики"),
        COACH("Собираем разбор"),
        AI("Спрашиваем AI-тренера"),
        SAVING("Сохраняем результат"),
        DONE("Готово"),
    }

    data class Progress(val stage: Stage, val fraction: Float)

    suspend fun analyze(
        videoPath: String,
        technique: Technique,
        settings: ChatSettings,
        seed: AthleteSeed? = null,
        onProgress: (Progress) -> Unit,
    ): Session {
        onProgress(Progress(Stage.PREPARING, 0.02f))

        val extraction = PoseExtractor(context, settings.useGpu).extract(
            videoPath = videoPath,
            fps = settings.fps,
            seed = seed,
            onProgress = { value -> onProgress(Progress(Stage.POSE, 0.05f + value * 0.70f)) },
        )
        coroutineContext.ensureActive()

        onProgress(Progress(Stage.METRICS, 0.78f))
        val phases = PhaseDetector().detect(
            frames = extraction.frames,
            width = extraction.width,
            height = extraction.height,
            technique = technique,
        )
        val computed = MetricsCalculator().compute(
            frames = extraction.frames,
            width = extraction.width,
            height = extraction.height,
            technique = technique,
            phases = phases,
        )

        onProgress(Progress(Stage.COACH, 0.84f))
        val localResult = LocalCoach().analyze(technique, computed)
        val biomech = BiomechanicsEngine().fromFrames(
            frames = extraction.frames,
            width = extraction.width,
            height = extraction.height,
            technique = technique,
            phases = phases,
            computed = computed,
            durationMs = extraction.durationMs,
        )

        var findings = localResult.findings
        var summary = localResult.summary
        var score = localResult.score
        var source = "local"
        var note = ""

        val useAi = settings.useAiCoach && settings.apiKey.isNotBlank()
        if (useAi) {
            onProgress(Progress(Stage.AI, 0.90f))
            try {
                val aiResult = geminiCoach.analyze(
                    settings = settings,
                    technique = technique,
                    computed = computed,
                    metrics = localResult.metrics,
                    durationMs = extraction.durationMs,
                    videoPath = videoPath,
                    frames = extraction.frames,
                )
                findings = aiResult.findings
                summary = aiResult.summary
                score = aiResult.score
                source = "gemini"
            } catch (e: Exception) {
                note = "AI-тренер недоступен: ${e.message ?: "неизвестная ошибка"}. " +
                    "Показан локальный разбор по метрикам."
            }
        }

        onProgress(Progress(Stage.SAVING, 0.96f))
        val session = Session(
            id = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis(),
            technique = technique,
            durationMs = extraction.durationMs,
            videoPath = videoPath,
            videoWidth = extraction.width,
            videoHeight = extraction.height,
            pose = extraction.frames,
            metrics = localResult.metrics,
            findings = findings,
            summary = summary,
            score = score,
            source = source,
            fps = extraction.fps,
            note = note,
            biomech = biomech,
            tracking = extraction.tracking,
            pushEvents = phases.legEvents.map { it.tMs },
        )
        sessionStore.save(session)
        onProgress(Progress(Stage.DONE, 1f))
        return session
    }
}
