package com.skicoach.analysis

import android.content.Context
import com.skicoach.data.ActivityContext
import com.skicoach.data.CameraView
import com.skicoach.data.ChatSettings
import com.skicoach.data.Equipment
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
    private val deepSeekCoach: DeepSeekCoach = DeepSeekCoach(),
) {

    enum class Stage(val title: String) {
        PREPARING("Готовим видео"),
        POSE("Ищем человека и позу"),
        METRICS("Считаем метрики"),
        COACH("Собираем разбор"),
        AI("Спрашиваем DeepSeek"),
        SAVING("Сохраняем результат"),
        DONE("Готово"),
    }

    data class Progress(val stage: Stage, val fraction: Float)

    suspend fun analyze(
        videoPath: String,
        technique: Technique,
        view: CameraView = CameraView.SIDE,
        settings: ChatSettings,
        seed: AthleteSeed? = null,
        activity: ActivityContext = ActivityContext(),
        onProgress: (Progress) -> Unit,
    ): Session {
        onProgress(Progress(Stage.PREPARING, 0.02f))
        val skiErg = activity.equipment == Equipment.SKI_ERG
        val effectiveTechnique = if (skiErg) Technique.CLASSIC_DOUBLE_POLE else technique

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
            technique = effectiveTechnique,
        )
        val computed = MetricsCalculator().compute(
            frames = extraction.frames,
            width = extraction.width,
            height = extraction.height,
            technique = effectiveTechnique,
            phases = phases,
        )

        onProgress(Progress(Stage.COACH, 0.84f))
        val localResult = LocalCoach().analyze(effectiveTechnique, computed, view, activity)
        val biomech = BiomechanicsEngine().fromFrames(
            frames = extraction.frames,
            width = extraction.width,
            height = extraction.height,
            technique = effectiveTechnique,
            phases = phases,
            computed = computed,
            durationMs = extraction.durationMs,
            view = view,
        )

        var findings = if (skiErg) {
            SkiTrainerCoach.filterFindings(localResult.findings) +
                SkiTrainerCoach.findings(computed, activity)
        } else {
            localResult.findings
        }
        var summary = if (skiErg) "Тренажёр лыжника (SkiErg). " + localResult.summary else localResult.summary
        var score = localResult.score
        val metricsForAi = if (skiErg) {
            localResult.metrics.filterNot { it.key.startsWith("knee_") || it.key == "push_ms" }
        } else localResult.metrics
        var source = "local"
        var note = ContextCoach.note(activity, view)
        if (skiErg) note = SkiTrainerCoach.note()
        if (note.isNotBlank()) note += " "
        if (extraction.tracking.coverage < 0.35f) {
            note = "Спортсмен виден примерно на ${(extraction.tracking.coverage * 100).toInt()}% кадров — " +
                "часть метрик может быть неточной. Обрежьте видео до эпизода, где он ближе к камере. "
        }
        var aiReport: String? = null
        var aiUsage: com.skicoach.data.AiUsage? = null

        val useAi = settings.useAiCoach && settings.apiKey.isNotBlank()
        if (useAi) {
            onProgress(Progress(Stage.AI, 0.90f))
            try {
                val aiResult = deepSeekCoach.analyze(
                    settings = settings,
                    technique = technique,
                    view = view,
                    computed = computed,
                    metrics = metricsForAi,
                    biomech = biomech,
                    durationMs = extraction.durationMs,
                    videoPath = videoPath,
                    pushTimes = phases.legEvents.map { it.tMs },
                    activity = activity,
                )
                findings = aiResult.findings
                summary = aiResult.summary
                score = aiResult.score
                source = "deepseek"
                aiReport = aiResult.report
                aiUsage = aiResult.usage
            } catch (e: Exception) {
                note = "AI-тренер недоступен: ${e.message ?: "неизвестная ошибка"}. " +
                    "Показан локальный разбор по метрикам."
            }
        }

        onProgress(Progress(Stage.SAVING, 0.96f))
        val session = Session(
            id = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis(),
            technique = effectiveTechnique,
            view = view,
            durationMs = extraction.durationMs,
            videoPath = videoPath,
            videoWidth = extraction.width,
            videoHeight = extraction.height,
            pose = extraction.frames,
            metrics = metricsForAi,
            findings = findings,
            summary = summary,
            score = score,
            source = source,
            fps = extraction.fps,
            note = note,
            biomech = biomech,
            tracking = extraction.tracking,
            pushEvents = phases.legEvents.map { it.tMs },
            aiUsage = aiUsage,
            aiReport = aiReport,
            activity = activity,
        )
        sessionStore.save(session)
        onProgress(Progress(Stage.DONE, 1f))
        return session
    }
}
