package com.skicoach.analysis

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import android.util.Base64
import com.skicoach.data.AiMode
import com.skicoach.data.AiUsage
import com.skicoach.data.BiomechProfile
import com.skicoach.data.ActivityContext
import com.skicoach.data.CameraView
import com.skicoach.data.Equipment
import com.skicoach.data.ChatSettings
import com.skicoach.data.Finding
import com.skicoach.data.Metric
import com.skicoach.data.Technique
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class DeepSeekException(message: String) : Exception(message)

data class AiCoachResult(
    val findings: List<Finding>,
    val summary: String,
    val score: Int,
    val report: String?,
    val usage: AiUsage,
)

data class BalanceInfo(
    val available: Boolean,
    val text: String,
)

/**
 * AI-тренер на DeepSeek Flash: два режима.
 * QUICK — 4 кадра, thinking выключен, короткий разбор.
 * DEEP — 8 кадров, thinking включён, разбор по фазам + приоритеты и план.
 */
class DeepSeekCoach(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun analyze(
        settings: ChatSettings,
        technique: Technique,
        view: CameraView,
        computed: MetricsCalculator.Computed,
        metrics: List<Metric>,
        biomech: BiomechProfile?,
        durationMs: Long,
        videoPath: String,
        pushTimes: List<Long>,
        activity: ActivityContext = ActivityContext(),
    ): AiCoachResult = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) throw DeepSeekException("Не задан API-ключ DeepSeek.")
        val mode = settings.aiMode
        val timestamps = pickTimestamps(mode, durationMs, computed, pushTimes)
        val images = extractFrames(videoPath, timestamps)

        val body = buildRequest(settings, mode, technique, view, computed, metrics, biomech, durationMs, timestamps, images, activity)
        val responseText = executeWithRetry(body, settings.apiKey)
        val root = runCatching { JSONObject(responseText) }
            .getOrElse { throw DeepSeekException("DeepSeek вернул не-JSON ответ.") }

        val content = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
        if (content.isBlank()) throw DeepSeekException("DeepSeek вернул пустой ответ. Попробуйте ещё раз.")

        val parsed = try {
            DeepSeekResponseParser.parse(content, durationMs)
        } catch (e: DeepSeekException) {
            Log.w("DeepSeek", "JSON parse failed, raw content: ${content.take(2000)}")
            // Один раз просим модель переформатировать ответ в валидный JSON.
            repairJson(settings.apiKey, settings.model, content, durationMs) ?: throw e
        }
        val usageJson = root.optJSONObject("usage")
        val promptTokens = usageJson?.optInt("prompt_tokens", 0) ?: 0
        val completionTokens = usageJson?.optInt("completion_tokens", 0) ?: 0
        val cacheHitTokens = usageJson?.optInt("prompt_cache_hit_tokens", 0) ?: 0
        val peak = DeepSeekPricing.isPeak(Instant.now())
        val cost = DeepSeekPricing.costUsd(promptTokens, completionTokens, cacheHitTokens, peak)

        AiCoachResult(
            findings = parsed.findings,
            summary = parsed.summary,
            score = parsed.score,
            report = parsed.report,
            usage = AiUsage(
                mode = mode,
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                costUsd = cost,
            ),
        )
    }

    suspend fun checkBalance(apiKey: String): BalanceInfo = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw DeepSeekException("Сначала вставьте API-ключ.")
        val request = Request.Builder()
            .url("$BASE_URL/user/balance")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        val (code, text) = client.newCall(request).execute().use { response ->
            response.code to response.body?.string().orEmpty()
        }
        if (code !in 200..299) throw DeepSeekException(friendlyError(code, text))
        val root = runCatching { JSONObject(text) }
            .getOrElse { throw DeepSeekException("Не удалось разобрать баланс DeepSeek.") }
        val available = root.optBoolean("is_available", false)
        val infos = root.optJSONArray("balance_infos")
        val parts = ArrayList<String>()
        if (infos != null) {
            for (index in 0 until infos.length()) {
                val info = infos.optJSONObject(index) ?: continue
                val currency = info.optString("currency")
                val total = info.optString("total_balance")
                if (total.isNotBlank()) parts += "$total $currency"
            }
        }
        val textBalance = if (parts.isEmpty()) "баланс не получен" else parts.joinToString(", ")
        BalanceInfo(
            available = available,
            text = if (available) "Баланс: $textBalance" else "Баланс: $textBalance — пополните счёт",
        )
    }

    private fun repairJson(
        apiKey: String,
        model: String,
        broken: String,
        durationMs: Long,
    ): ParsedAiResponse? {
        val prompt = buildString {
            appendLine("Преобразуй текст ниже в валидный JSON строго по схеме. Ничего не добавляй от себя.")
            appendLine("Схема: {\"summary\":\"...\",\"score\":85,\"findings\":[{\"title\":\"...\"," +
                "\"detail\":\"...\",\"severity\":\"CRITICAL|MAJOR|MINOR\",\"timestampMs\":0,\"drill\":\"...\"}]}")
            appendLine("Момент времени должен быть в диапазоне 0–$durationMs мс.")
            appendLine("Текст:")
            appendLine(broken.take(8000))
        }
        val body = JSONObject().apply {
            put("model", model.ifBlank { ChatSettings.DEFAULT_MODEL })
            put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "system").put(
                        "content",
                        "Ты исправляешь ответ в валидный JSON. Возвращай только JSON.",
                    )
                ).put(JSONObject().put("role", "user").put("content", prompt))
            )
            put("stream", false)
            put("response_format", JSONObject().put("type", "json_object"))
            put("max_tokens", 2_500)
            put("thinking", JSONObject().put("type", "disabled"))
            put("temperature", 0.1)
        }
        return runCatching {
            val response = executeWithRetry(body, apiKey)
            val content = JSONObject(response).optJSONArray("choices")
                ?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
            DeepSeekResponseParser.parse(content, durationMs)
        }.getOrNull()
    }

    private fun buildRequest(
        settings: ChatSettings,
        mode: AiMode,
        technique: Technique,
        view: CameraView,
        computed: MetricsCalculator.Computed,
        metrics: List<Metric>,
        biomech: BiomechProfile?,
        durationMs: Long,
        timestamps: List<Long>,
        images: List<String>,
        activity: ActivityContext,
    ): JSONObject {
        val deep = mode == AiMode.DEEP
        val userParts = JSONArray().apply {
            put(
                JSONObject().put("type", "text").put(
                    "text",
                    buildPrompt(mode, technique, view, metrics, biomech, durationMs, timestamps, activity),
                )
            )
            images.forEach { base64 ->
                put(
                    JSONObject().put(
                        "type",
                        "image_url",
                    ).put(
                        "image_url",
                        JSONObject()
                            .put("url", "data:image/jpeg;base64,$base64")
                            .put("detail", "low"),
                    )
                )
            }
        }
        val system = JSONObject().put("role", "system").put(
            "content",
            "Ты — опытный тренер по лыжным гонкам и биомеханик. Отвечай только валидным JSON " +
                "без markdown, по-русски. Не выдумывай замечания, которых нет на кадрах или в метриках.",
        )
        val user = JSONObject().put("role", "user").put("content", userParts)
        val messages = JSONArray().put(system).put(user)

        return JSONObject().apply {
            put("model", settings.model.ifBlank { ChatSettings.DEFAULT_MODEL })
            put("messages", messages)
            put("stream", false)
            put("response_format", JSONObject().put("type", "json_object"))
            put("max_tokens", if (deep) 4_000 else 1_200)
            if (deep) {
                put("thinking", JSONObject().put("type", "enabled"))
                put("reasoning_effort", "high")
            } else {
                put("thinking", JSONObject().put("type", "disabled"))
                put("temperature", 0.3)
            }
        }
    }

    private fun buildPrompt(
        mode: AiMode,
        technique: Technique,
        view: CameraView,
        metrics: List<Metric>,
        biomech: BiomechProfile?,
        durationMs: Long,
        timestamps: List<Long>,
        activity: ActivityContext,
    ): String {
        val metricsText = metrics.joinToString("\n") { metric ->
            val value = String.format(Locale.US, "%.1f", metric.value)
            "- ${metric.label}: $value ${metric.unit} (норма: ${metric.ideal ?: "—"})"
        }
        val biomechText = biomech?.let { profile ->
            buildString {
                appendLine("Биомеханическая оценка ${profile.overall.roundToInt()}/100, уверенность ${(profile.confidence * 100).roundToInt()}%.")
                appendLine(profile.phaseSummary)
                profile.components.forEach { component ->
                    appendLine("- ${component.label}: ${component.score.roundToInt()}/100 (${component.comment})")
                }
            }
        }.orEmpty()
        val framesText = timestamps.joinToString(", ") { String.format(Locale.US, "%.1f с", it / 1000f) }
        val deep = mode == AiMode.DEEP

        return buildString {
            appendLine("Техника: ${technique.label}. Ракурс: ${view.label.lowercase()}. Длительность: ${durationMs / 1000f} с.")
            if (activity.athleteName.isNotBlank()) appendLine("Спортсмен: ${activity.athleteName}.")
            appendLine("Тип занятия: ${activity.sessionType.label}. Рельеф: ${activity.terrain.label}, крутизна: ${activity.slope.label.lowercase()}.")
            appendLine("Учитывай контекст: на подъёме высокая частота — норма, на спуске низкая — норма; отработка упражнения — не соревновательная оценка.")
            if (activity.equipment == Equipment.SKI_ERG) {
                appendLine("Это тренажёр лыжника (SkiErg): нет скольжения и отталкивания лыжами; не оценивай углы коленей как ошибку, фокус — жим руками, подсед/наклон корпуса, амплитуда, ритм и симметрия.")
            }
            if (view != CameraView.SIDE) {
                appendLine("Важно: при ракурсе ${view.label.lowercase()} не оценивай наклон корпуса вперёд; " +
                    "основной акцент — симметрия, ось корпуса и работа рук.")
            }
            appendLine("Режим: ${if (deep) "глубокая экспертиза" else "быстрый разбор"}.")
            appendLine("Кадры приложены в порядке времени: $framesText.")
            appendLine()
            appendLine("Метрики (рассчитаны по 33 точкам скелета):")
            appendLine(metricsText)
            if (biomechText.isNotBlank()) {
                appendLine()
                appendLine(biomechText)
            }
            appendLine()
            if (deep) {
                appendLine("Задачи:")
                appendLine("1. Разбери технику по фазам: толчок, перенос, работа рук, положение корпуса.")
                appendLine("2. Найди 5–8 конкретных ошибок, каждая — с моментом времени в мс (0–$durationMs) и упражнением.")
                appendLine("3. Оцени риск перегрузки и назови 3 главных приоритета.")
                appendLine("4. Дай план исправления на 4 недели.")
                appendLine("5. В expert_report напиши связный разбор на 1500–2500 знаков.")
            } else {
                appendLine("Задачи:")
                appendLine("1. Найди 3–5 главных ошибок, каждая — с моментом времени в мс (0–$durationMs) и упражнением.")
                appendLine("2. Пиши кратко, без воды.")
            }
            appendLine()
            appendLine("Верни СТРОГО один JSON-объект:")
            if (deep) {
                appendLine(
                    "{\"summary\":\"кратко\",\"score\":85,\"findings\":[{\"title\":\"...\",\"detail\":\"...\"," +
                        "\"severity\":\"CRITICAL|MAJOR|MINOR\",\"timestampMs\":1234,\"drill\":\"...\"}]," +
                        "\"expert_report\":\"подробный разбор по фазам\",\"priorities\":[\"...\"],\"plan\":[\"...\"]}"
                )
            } else {
                appendLine(
                    "{\"summary\":\"кратко\",\"score\":85,\"findings\":[{\"title\":\"...\",\"detail\":\"...\"," +
                        "\"severity\":\"CRITICAL|MAJOR|MINOR\",\"timestampMs\":1234,\"drill\":\"...\"}]}"
                )
            }
        }.trim()
    }

    private fun executeWithRetry(body: JSONObject, apiKey: String): String {
        var lastError: DeepSeekException? = null
        repeat(2) { attempt ->
            val request = Request.Builder()
                .url("$BASE_URL/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val (code, text) = client.newCall(request).execute().use { response ->
                response.code to response.body?.string().orEmpty()
            }
            if (code !in 200..299) {
                val error = DeepSeekException(friendlyError(code, text))
                lastError = error
                if (code in 400..499 && code != 429) throw error
                return@repeat
            }
            val content = runCatching {
                JSONObject(text).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            }.getOrDefault("")
            if (content.isNotBlank()) return text
            lastError = DeepSeekException("DeepSeek вернул пустой ответ. Попробуйте ещё раз.")
        }
        throw lastError ?: DeepSeekException("DeepSeek не ответил. Попробуйте ещё раз.")
    }

    private fun pickTimestamps(
        mode: AiMode,
        durationMs: Long,
        computed: MetricsCalculator.Computed,
        pushTimes: List<Long>,
    ): List<Long> {
        val result = LinkedHashSet<Long>()
        computed.kneeExtMs?.let { result.add(it) }
        computed.maxLeanMs?.let { result.add(it) }
        if (mode == AiMode.DEEP) {
            pushTimes.sorted().take(4).forEach { result.add(it) }
            listOf(0.2f, 0.5f, 0.8f).forEach { result.add((durationMs * it).toLong()) }
        } else {
            listOf(0.3f, 0.7f).forEach { result.add((durationMs * it).toLong()) }
        }
        val filtered = result.filter { it in 0..durationMs }
        val limit = if (mode == AiMode.DEEP) 8 else 4
        if (filtered.isEmpty()) {
            return listOf((durationMs * 0.3f).toLong(), (durationMs * 0.7f).toLong())
        }
        return filtered.sorted().take(limit)
    }

    private fun extractFrames(videoPath: String, timestamps: List<Long>): List<String> {
        if (timestamps.isEmpty()) return emptyList()
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoPath)
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: FRAME_SIZE
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: FRAME_SIZE
            val scale = (FRAME_SIZE.toFloat() / maxOf(rawWidth, rawHeight)).coerceAtMost(1f)
            val targetWidth = (rawWidth * scale).roundToInt().coerceAtLeast(2)
            val targetHeight = (rawHeight * scale).roundToInt().coerceAtLeast(2)
            timestamps.mapNotNull { tMs ->
                extractJpeg(retriever, tMs, rotation, targetWidth, targetHeight)
            }
        } catch (e: Exception) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractJpeg(
        retriever: MediaMetadataRetriever,
        tMs: Long,
        rotation: Int,
        targetWidth: Int,
        targetHeight: Int,
    ): String? {
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                tMs * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST,
                targetWidth,
                targetHeight,
            )
        } else {
            retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?.let { Bitmap.createScaledBitmap(it, targetWidth, targetHeight, true) }
        } ?: return null
        val bitmap: Bitmap = if (rotation == 0) {
            frame
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true).also {
                if (it !== frame) frame.recycle()
            }
        }
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 75, stream)
        bitmap.recycle()
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    private fun friendlyError(code: Int, body: String): String {
        val apiMessage = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            400 -> "DeepSeek отклонил запрос (400). $apiMessage"
            401, 403 -> "Ключ DeepSeek не принят. Проверьте ключ в настройках. $apiMessage"
            402 -> "Недостаточно средств на балансе DeepSeek. Пополните счёт. $apiMessage"
            404 -> "Модель DeepSeek не найдена. Проверьте название модели. $apiMessage"
            429 -> "Слишком много запросов к DeepSeek. Попробуйте позже. $apiMessage"
            else -> "Ошибка DeepSeek ($code). $apiMessage"
        }
    }

    companion object {
        private const val BASE_URL = "https://api.deepseek.com"
        private const val FRAME_SIZE = 512
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
