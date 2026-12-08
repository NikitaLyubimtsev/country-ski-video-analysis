package com.skicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.util.Base64
import com.skicoach.data.ChatSettings
import com.skicoach.data.Finding
import com.skicoach.data.Metric
import com.skicoach.data.PoseFrame
import com.skicoach.data.Severity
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
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class GeminiException(message: String) : Exception(message)

/**
 * Опциональный AI-тренер на Gemini: отправляет метрики и несколько кадров,
 * получает структурированный разбор. Без ключа не используется.
 */
class GeminiCoach(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun analyze(
        settings: ChatSettings,
        technique: Technique,
        computed: MetricsCalculator.Computed,
        metrics: List<Metric>,
        durationMs: Long,
        videoPath: String,
        frames: List<PoseFrame>,
    ): AnalysisResult = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) throw GeminiException("Не задан API-ключ Gemini.")
        val model = settings.model.ifBlank { ChatSettings.DEFAULT_MODEL }

        val timestamps = pickTimestamps(computed, durationMs)
        val images = timestamps.mapNotNull { extractJpeg(videoPath, it) }

        val prompt = buildPrompt(technique, metrics, durationMs, timestamps)
        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            images.forEach { base64 ->
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", base64),
                    )
                )
            }
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.4)
                    .put("responseMimeType", "application/json"),
            )
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${settings.apiKey}"
        val request = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val responseText = try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw GeminiException(friendlyError(response.code, text))
                }
                text
            }
        } catch (e: GeminiException) {
            throw e
        } catch (e: Exception) {
            throw GeminiException("Не удалось связаться с Gemini: ${e.message ?: "нет сети"}")
        }

        parseResponse(responseText, durationMs)
    }

    private fun pickTimestamps(computed: MetricsCalculator.Computed, durationMs: Long): List<Long> {
        val result = LinkedHashSet<Long>()
        computed.kneeExtMs?.let { result.add(it) }
        computed.maxLeanMs?.let { result.add(it) }
        val fractions = listOf(0.2f, 0.4f, 0.6f, 0.8f)
        fractions.forEach { result.add((durationMs * it).toLong()) }
        return result.filter { it in 0..durationMs }.take(4)
    }

    private fun buildPrompt(
        technique: Technique,
        metrics: List<Metric>,
        durationMs: Long,
        timestamps: List<Long>,
    ): String {
        val metricsText = metrics.joinToString("\n") { metric ->
            val value = String.format("%.1f", metric.value)
            "- ${metric.label}: $value${metric.unit} (ориентир: ${metric.ideal ?: "—"})"
        }
        val framesText = timestamps.joinToString(", ") { "${it / 1000f} с" }
        return """
            Ты — опытный тренер по лыжным гонкам и биомеханик. Проанализируй технику по кадрам видео
            и измерениям, полученным по 33 точкам скелета MediaPipe.

            Ход: ${technique.label}.
            Длительность фрагмента: ${durationMs / 1000f} с.
            Кадры приложены к сообщению (слева направо по времени): $framesText.

            Метрики (рассчитаны автоматически, возможны погрешности):
            $metricsText

            Задачи:
            1. Найди 3–6 конкретных ошибок техники, которые видны на кадрах и согласуются с метриками.
            2. Для каждой ошибки укажи момент времени в миллисекундах от начала фрагмента (0–$durationMs).
            3. Для каждой ошибки дай одно конкретное упражнение или подсказку.
            4. Если кадры не позволяют проверить какое-то замечание — не выдумывай его.
            5. Пиши по-русски, кратко и по делу, без воды.

            Верни СТРОГО один JSON-объект без markdown-разметки:
            {"summary": "краткий общий вывод", "score": 85, "findings": [
              {"title": "короткое название", "detail": "что не так и почему", "severity": "CRITICAL|MAJOR|MINOR", "timestampMs": 1234, "drill": "упражнение"}
            ]}
        """.trimIndent()
    }

    private fun parseResponse(text: String, durationMs: Long): AnalysisResult {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw GeminiException("Gemini вернул ответ в неожиданном формате.")
        val json = runCatching { JSONObject(text.substring(start, end + 1)) }
            .getOrElse { throw GeminiException("Не удалось разобрать ответ Gemini.") }

        val findingsJson = json.optJSONArray("findings") ?: JSONArray()
        val findings = ArrayList<Finding>()
        for (i in 0 until findingsJson.length()) {
            val item = findingsJson.optJSONObject(i) ?: continue
            val title = item.optString("title").trim().ifBlank { "Замечание" }
            val detail = item.optString("detail").trim()
            val severity = runCatching { Severity.valueOf(item.optString("severity").uppercase()) }
                .getOrDefault(Severity.MINOR)
            val tMs = item.optLong("timestampMs", -1L)
                .takeIf { it in 0..durationMs }
            findings += Finding(
                code = "gemini_$i",
                title = title,
                detail = detail.ifBlank { title },
                severity = severity,
                tMs = tMs,
                drill = item.optString("drill").trim().takeIf { it.isNotBlank() },
            )
        }
        if (findings.isEmpty()) throw GeminiException("Gemini не нашёл замечаний по видео.")

        findings.sortWith(compareBy<Finding> { it.severity.ordinal })
        val score = json.optInt("score", -1).takeIf { it in 0..100 } ?: scoreOf(findings)
        val summary = json.optString("summary").trim()
            .ifBlank { "AI-тренер разобрал видео: ${findings.size} замечаний." }

        return AnalysisResult(
            metrics = emptyList(),
            findings = findings,
            summary = summary,
            score = score,
        )
    }

    private fun scoreOf(findings: List<Finding>): Int {
        var score = 100
        findings.forEach {
            score -= when (it.severity) {
                Severity.CRITICAL -> 20
                Severity.MAJOR -> 12
                Severity.MINOR -> 5
                Severity.POSITIVE -> 0
            }
        }
        return score.coerceIn(0, 100)
    }

    private fun extractJpeg(videoPath: String, tMs: Long): String? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoPath)
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (rawWidth <= 0 || rawHeight <= 0) return null
            val scale = (512f / maxOf(rawWidth, rawHeight)).coerceAtMost(1f)
            val w = (rawWidth * scale).roundToInt().coerceAtLeast(2)
            val h = (rawHeight * scale).roundToInt().coerceAtLeast(2)
            val frame = retriever.getScaledFrameAtTime(
                tMs * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST,
                w,
                h,
            ) ?: return null
            val bitmap: Bitmap = if (rotation == 0) frame else {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true)
                    .also { if (it !== frame) frame.recycle() }
            }
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 75, stream)
            bitmap.recycle()
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun friendlyError(code: Int, body: String): String {
        val apiMessage = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            400 -> "Gemini отклонил запрос. Проверьте модель и формат ключа. $apiMessage"
            401, 403 -> "Ключ Gemini не принят. Проверьте ключ в настройках. $apiMessage"
            404 -> "Модель «${ChatSettings.DEFAULT_MODEL}» не найдена. Укажите другую модель в настройках. $apiMessage"
            429 -> "Превышен лимит запросов Gemini. Попробуйте позже. $apiMessage"
            else -> "Ошибка Gemini ($code). $apiMessage"
        }
    }
}
