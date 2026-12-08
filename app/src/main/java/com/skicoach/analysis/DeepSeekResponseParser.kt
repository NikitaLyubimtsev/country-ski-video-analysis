package com.skicoach.analysis

import com.skicoach.data.Finding
import com.skicoach.data.Severity
import org.json.JSONArray
import org.json.JSONObject

data class ParsedAiResponse(
    val findings: List<Finding>,
    val summary: String,
    val score: Int,
    val report: String?,
)

/**
 * Разбор JSON-ответа DeepSeek.
 *
 * Модель иногда оборачивает JSON в markdown, добавляет текст до/после или
 * оставляет висячие запятые/сырые переводы строк. Здесь находим сбалансированный
 * объект, чиним типичные дефекты и пробуем несколько вариантов.
 */
object DeepSeekResponseParser {

    fun parse(content: String, durationMs: Long): ParsedAiResponse {
        val json = extractJson(content)
            ?: throw DeepSeekException("Не удалось разобрать JSON от DeepSeek.")

        val findingsJson = json.optJSONArray("findings") ?: JSONArray()
        val findings = ArrayList<Finding>()
        for (index in 0 until findingsJson.length()) {
            val item = findingsJson.optJSONObject(index) ?: continue
            val title = item.optString("title").trim().ifBlank { "Замечание" }
            val detail = item.optString("detail").trim().ifBlank { title }
            val severity = runCatching {
                Severity.valueOf(item.optString("severity").uppercase())
            }.getOrDefault(Severity.MINOR)
            val timestamp = item.optLong("timestampMs", -1L)
                .takeIf { it in 0..durationMs }
            findings += Finding(
                code = "deepseek_$index",
                title = title,
                detail = detail,
                severity = severity,
                tMs = timestamp,
                drill = item.optString("drill").trim().takeIf { it.isNotBlank() },
            )
        }
        if (findings.isEmpty()) throw DeepSeekException("DeepSeek не нашёл замечаний по видео.")

        findings.sortWith(compareBy<Finding> { it.severity.ordinal })
        val score = json.optInt("score", -1).takeIf { it in 0..100 } ?: scoreOf(findings)
        val summary = json.optString("summary").trim()
            .ifBlank { "DeepSeek разобрал видео: ${findings.size} замечаний." }

        val report = buildString {
            val expert = json.optString("expert_report").trim()
            if (expert.isNotBlank()) append(expert)
            appendList("Приоритеты", json.optJSONArray("priorities"))
            appendList("План", json.optJSONArray("plan"))
        }.trim().takeIf { it.isNotBlank() }

        return ParsedAiResponse(findings, summary, score, report)
    }

    private fun extractJson(content: String): JSONObject? {
        val cleaned = content
            .replace("```json", "")
            .replace("```JSON", "")
            .replace("```", "")
            .trim()

        val candidates = ArrayList<String>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        for (index in cleaned.indices) {
            val char = cleaned[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
            } else {
                when (char) {
                    '"' -> inString = true
                    '{' -> {
                        if (depth == 0) start = index
                        depth++
                    }
                    '}' -> {
                        if (depth > 0) {
                            depth--
                            if (depth == 0 && start >= 0) {
                                candidates += cleaned.substring(start, index + 1)
                                start = -1
                            }
                        }
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            val first = cleaned.indexOf('{')
            val last = cleaned.lastIndexOf('}')
            if (first >= 0 && last > first) {
                candidates += cleaned.substring(first, last + 1)
            }
        }

        candidates.forEach { candidate ->
            tryParse(candidate)?.let { return it }
            tryParse(sanitizeControlChars(candidate))?.let { return it }
            tryParse(removeTrailingCommas(candidate))?.let { return it }
            tryParse(removeTrailingCommas(sanitizeControlChars(candidate)))?.let { return it }
        }
        return null
    }

    private fun tryParse(text: String): JSONObject? =
        runCatching { JSONObject(text) }.getOrNull()

    /** Экранирует сырые управляющие символы внутри строк. */
    private fun sanitizeControlChars(text: String): String {
        val out = StringBuilder(text.length + 16)
        var inString = false
        var escaped = false
        for (char in text) {
            if (inString) {
                when {
                    escaped -> {
                        out.append(char)
                        escaped = false
                    }
                    char == '\\' -> {
                        out.append(char)
                        escaped = true
                    }
                    char == '"' -> {
                        out.append(char)
                        inString = false
                    }
                    char == '\n' -> out.append("\\n")
                    char == '\r' -> out.append("\\r")
                    char == '\t' -> out.append("\\t")
                    char.code < 0x20 -> out.append(String.format("\\u%04x", char.code))
                    else -> out.append(char)
                }
            } else {
                if (char == '"') inString = true
                out.append(char)
            }
        }
        return out.toString()
    }

    private fun removeTrailingCommas(text: String): String =
        text.replace(Regex(",(\\s*[}\\]])"), "$1")

    private fun StringBuilder.appendList(title: String, array: JSONArray?) {
        if (array == null || array.length() == 0) return
        if (isNotBlank()) append("\n\n")
        append(title).append(":\n")
        for (index in 0 until array.length()) {
            val line = array.optString(index).trim()
            if (line.isNotBlank()) append("• ").append(line).append('\n')
        }
    }

    private fun scoreOf(findings: List<Finding>): Int {
        var score = 100
        findings.forEach { finding ->
            score -= when (finding.severity) {
                Severity.CRITICAL -> 20
                Severity.MAJOR -> 12
                Severity.MINOR -> 5
                Severity.POSITIVE -> 0
            }
        }
        return score.coerceIn(0, 100)
    }
}
