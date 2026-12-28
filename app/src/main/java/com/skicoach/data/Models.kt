package com.skicoach.data

import kotlinx.serialization.Serializable

/** Виды лыжных ходов, которые умеет разбирать приложение. */
@Serializable
enum class Technique(
    val label: String,
    val short: String,
    val description: String,
    val viewHint: String,
    val cadenceLow: Float,
    val cadenceHigh: Float,
) {
    CLASSIC_DIAGONAL(
        label = "Классический попеременный",
        short = "Классика",
        description = "Попеременный двухшажный ход: руки и ноги работают поочерёдно.",
        viewHint = "Снимайте сбоку так, чтобы лыжник двигался слева направо. В кадре — всё тело.",
        cadenceLow = 35f,
        cadenceHigh = 55f,
    ),
    CLASSIC_DOUBLE_POLE(
        label = "Одновременный бесшажный",
        short = "Дабл-полинг",
        description = "Толчок двумя палками одновременно, без отталкивания ногами.",
        viewHint = "Снимайте сбоку или сбоку-спереди: важны руки, корпус и работа палками.",
        cadenceLow = 40f,
        cadenceHigh = 60f,
    ),
    SKATE_V2(
        label = "Коньковый V2",
        short = "Конёк V2",
        description = "Одновременный толчок палками на каждый цикл, ноги в коньковом шаге.",
        viewHint = "Снимайте сбоку-спереди, чтобы в кадре были и ноги, и палки.",
        cadenceLow = 40f,
        cadenceHigh = 65f,
    ),
    SKATE_V1(
        label = "Коньковый V1",
        short = "Конёк V1",
        description = "Попеременная работа рук и ног в коньковом ходе.",
        viewHint = "Снимайте сбоку, в кадре — всё тело.",
        cadenceLow = 35f,
        cadenceHigh = 60f,
    ),
}

/** Ракурс съёмки: от него зависит, какие метрики надёжны. */
@Serializable
enum class CameraView(
    val label: String,
    val short: String,
    val hint: String,
) {
    SIDE(
        label = "Сбоку",
        short = "Сбоку",
        hint = "Снимайте сбоку, чтобы лыжник двигался слева направо.",
    ),
    FRONT(
        label = "Спереди",
        short = "Спереди",
        hint = "Снимайте навстречу лыжнику: хорошо видна симметрия и работа рук.",
    ),
    BACK(
        label = "Со спины",
        short = "Сзади",
        hint = "Снимайте вслед: видны симметрия, таз и работа палок.",
    ),
}

/** Формат AI-разбора DeepSeek. */
@Serializable
enum class AiMode(
    val label: String,
    val short: String,
    val description: String,
) {
    QUICK(
        label = "Быстрый разбор",
        short = "Быстро",
        description = "4 кадра, без reasoning: ошибки, таймкоды и упражнения за 10–30 секунд.",
    ),
    DEEP(
        label = "Глубокая экспертиза",
        short = "Экспертиза",
        description = "8 кадров и thinking: разбор по фазам, приоритеты и план.",
    ),
}

@Serializable
data class AiUsage(
    val mode: AiMode,
    val promptTokens: Int,
    val completionTokens: Int,
    /** Оценка стоимости запроса в долларах по тарифам DeepSeek. */
    val costUsd: Float,
)

/** Индексы точек MediaPipe Pose (33 точки). */
object PoseIndex {
    const val NOSE = 0
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26
    const val LEFT_ANKLE = 27
    const val RIGHT_ANKLE = 28
    const val LEFT_HEEL = 29
    const val RIGHT_HEEL = 30
    const val LEFT_FOOT = 31
    const val RIGHT_FOOT = 32

    const val COUNT = 33
}

/** Связи скелета для отрисовки поверх видео. */
val POSE_CONNECTIONS: List<Pair<Int, Int>> = listOf(
    0 to 11, 0 to 12,
    11 to 12,
    11 to 13, 13 to 15,
    12 to 14, 14 to 16,
    11 to 23, 12 to 24,
    23 to 24,
    23 to 25, 25 to 27, 27 to 29, 27 to 31,
    24 to 26, 26 to 28, 28 to 30, 28 to 32,
)

@Serializable
data class Landmark(
    val x: Float,
    val y: Float,
    val z: Float = 0f,
    val visibility: Float = 1f,
)

@Serializable
data class PoseFrame(
    val tMs: Long,
    val landmarks: List<Landmark>,
)

@Serializable
enum class Severity { CRITICAL, MAJOR, MINOR, POSITIVE }

@Serializable
data class Finding(
    val code: String,
    val title: String,
    val detail: String,
    val severity: Severity,
    /** Момент на видео, к которому относится замечание. */
    val tMs: Long? = null,
    /** Упражнение или подсказка, как исправить. */
    val drill: String? = null,
    /** Значение метрики, на которой основан вывод. */
    val metric: String? = null,
)

@Serializable
data class Metric(
    val key: String,
    val label: String,
    val value: Float,
    val unit: String,
    val ideal: String? = null,
    /** true — в норме, false — вне коридора, null — справочная метрика. */
    val good: Boolean? = null,
)

@Serializable
data class BiomechComponent(
    val key: String,
    val label: String,
    /** 0..100 */
    val score: Float,
    val comment: String,
)

@Serializable
data class BiomechMetric(
    val key: String,
    val label: String,
    val value: Float,
    val unit: String,
    val normLow: Float? = null,
    val normHigh: Float? = null,
    /** 0..100 */
    val score: Float,
    val comment: String = "",
)

@Serializable
data class BiomechProfile(
    val components: List<BiomechComponent>,
    val metrics: List<BiomechMetric>,
    /** 0..1 — насколько данным можно доверять. */
    val confidence: Float,
    val overall: Float,
    val phaseSummary: String,
    val verdict: String,
    val notes: List<String> = emptyList(),
)

@Serializable
data class TrackingInfo(
    /** Сколько человек максимум попадало в кадр. */
    val peopleMax: Int,
    /** Сколько устойчивых траекторий нашлось. */
    val tracks: Int,
    /** Доля кадров, где выбранный спортсмен был виден. */
    val coverage: Float,
    val message: String,
)

@Serializable
data class Session(
    val id: String,
    val createdAt: Long,
    val technique: Technique,
    val durationMs: Long,
    val videoPath: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val pose: List<PoseFrame> = emptyList(),
    val metrics: List<Metric> = emptyList(),
    val findings: List<Finding> = emptyList(),
    val summary: String = "",
    val score: Int = 0,
    /** local | deepseek | demo */
    val source: String = "local",
    /** Частота, с которой извлекались кадры для позы. */
    val fps: Float = 0f,
    /** Пояснение к разбору: например, что AI-тренер был недоступен. */
    val note: String = "",
    /** Биомеханическая оценка; null у старых сессий. */
    val biomech: BiomechProfile? = null,
    /** Как выбирался спортсмен на видео. */
    val tracking: TrackingInfo? = null,
    /** Моменты толчков ногами — для графиков и маркеров. */
    val pushEvents: List<Long> = emptyList(),
    /** Токены и оценка стоимости AI-разбора. */
    val aiUsage: AiUsage? = null,
    /** Подробный отчёт DeepSeek в режиме экспертизы. */
    val aiReport: String? = null,
    /** Ракурс съёмки (сбоку/спереди/сзади). */
    val view: CameraView = CameraView.SIDE,
    /** Тип занятия, рельеф, склон и спортсмен на момент разбора. */
    val activity: ActivityContext = ActivityContext(),
)

@Serializable
data class SessionMeta(
    val id: String,
    val createdAt: Long,
    val technique: Technique,
    val durationMs: Long,
    val score: Int,
    val findingCount: Int,
    val topFinding: String,
    val hasVideo: Boolean,
    val source: String,
    val athleteName: String = "",
    val sessionType: SessionType = SessionType.TRAINING,
    val athleteId: String = "",
) {
    companion object {
        fun from(session: Session): SessionMeta = SessionMeta(
            id = session.id,
            createdAt = session.createdAt,
            technique = session.technique,
            durationMs = session.durationMs,
            score = session.score,
            findingCount = session.findings.count { it.severity != Severity.POSITIVE },
            topFinding = session.findings
                .filter { it.severity != Severity.POSITIVE }
                .minByOrNull { it.severity.ordinal }
                ?.title
                ?: "Ошибок не найдено — отличная работа!",
            hasVideo = session.videoPath != null,
            source = session.source,
        )
    }
}

/** Профиль спортсмена. Хранится локально. */
@Serializable
data class AthleteProfile(
    val id: String,
    val name: String,
    val heightCm: Int? = null,
    val weightKg: Float? = null,
    val disciplineNote: String = "",
    val createdAt: Long = 0L,
) {
    val bmi: Float?
        get() {
            val h = heightCm?.takeIf { it in 100..250 } ?: return null
            val w = weightKg?.takeIf { it in 25f..250f } ?: return null
            val meters = h / 100f
            return w / (meters * meters)
        }
}

@Serializable
enum class Equipment(val label: String) {
    SKIS("Лыжи"),
    SKI_ERG("Тренажёр лыжника"),
}

@Serializable
enum class SessionType(val label: String) {
    RACE("Гонка"),
    TRAINING("Тренировка"),
    DRILL("Отработка упражнения"),
}

@Serializable
enum class TerrainType(val label: String) {
    FLAT("Прямая"),
    UPHILL("Подъём"),
    DOWNHILL("Спуск"),
}

@Serializable
enum class SlopeSteepness(val label: String) {
    SMALL("Небольшая"),
    MEDIUM("Средняя"),
    LARGE("Большая"),
}

/**
 * Контекст, в котором снят фрагмент. Влияет не на пиксели, а на интерпретацию:
 * на подъёме нормальная частота выше, на спуске — ниже, на отработке
 * упражнения оценка условна.
 */
@Serializable
data class ActivityContext(
    val equipment: Equipment = Equipment.SKIS,
    val sessionType: SessionType = SessionType.TRAINING,
    val terrain: TerrainType = TerrainType.FLAT,
    val slope: SlopeSteepness = SlopeSteepness.SMALL,
    val athleteId: String? = null,
    val athleteName: String = "",
    val heightCm: Int? = null,
    val weightKg: Float? = null,
) {
    val bmi: Float?
        get() {
            val h = heightCm?.takeIf { it in 100..250 } ?: return null
            val w = weightKg?.takeIf { it in 25f..250f } ?: return null
            val meters = h / 100f
            return w / (meters * meters)
        }

    val shortLabel: String
        get() = listOfNotNull(
            equipment.label.takeIf { equipment == Equipment.SKI_ERG },
            sessionType.label,
            terrain.label.takeIf { equipment == Equipment.SKIS },
            slope.label.takeIf { equipment == Equipment.SKIS && terrain != TerrainType.FLAT },
            athleteName.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
}

@Serializable
enum class CompetitionLevel(val label: String) {
    CITY("Городские"),
    REGIONAL("Региональные"),
    INTERREGIONAL("Межрегиональные"),
    NATIONAL("Всероссийские"),
    COUNTRY("Чемпионат/первенство страны"),
}

@Serializable
enum class SkiStyle(val label: String) {
    CLASSIC("Классика"),
    SKATE("Коньковый"),
}

@Serializable
enum class StartType(val label: String) {
    INDIVIDUAL("Раздельный старт"),
    MASS("Масс-старт"),
}

@Serializable
enum class CourseTerrain(val label: String) {
    FLAT("Прямая"),
    UPHILL("Подъём"),
    DOWNHILL("Спуск"),
    MIXED("Смешанный"),
}

@Serializable
data class Venue(
    val id: String,
    val name: String,
)

/** Круг привязан к месту и к конкретной гонке (соревнованию). */
@Serializable
data class Course(
    val id: String,
    val venueId: String,
    val competitionId: String,
    val name: String,
    val terrain: CourseTerrain = CourseTerrain.MIXED,
    val notes: String = "",
)

@Serializable
data class SkiPair(
    val id: String,
    val name: String,
    val notes: String = "",
)

@Serializable
data class Competition(
    val id: String,
    val athleteId: String,
    val name: String,
    val level: CompetitionLevel = CompetitionLevel.REGIONAL,
    val venueId: String,
    val dateText: String = "",
    val notes: String = "",
)

@Serializable
data class RaceResult(
    val id: String,
    val competitionId: String,
    val courseId: String = "",
    val style: SkiStyle = SkiStyle.CLASSIC,
    val distanceKm: Float? = null,
    val startType: StartType = StartType.INDIVIDUAL,
    val timeText: String = "",
    val place: Int? = null,
    val skiPairId: String = "",
    val weather: String = "",
    val snowType: String = "",
    val feelings: String = "",
    val hrMax: Int? = null,
    val hrAvg: Int? = null,
    val notes: String = "",
)

@Serializable
data class CompetitionData(
    val competitions: List<Competition> = emptyList(),
    val venues: List<Venue> = emptyList(),
    val courses: List<Course> = emptyList(),
    val skiPairs: List<SkiPair> = emptyList(),
    val races: List<RaceResult> = emptyList(),
)
