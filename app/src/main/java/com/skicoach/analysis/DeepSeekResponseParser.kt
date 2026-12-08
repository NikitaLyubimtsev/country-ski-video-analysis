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

/** Разбор JSON-ответа DeepSeek: устойчив к markdown-обёртке и лишнему тексту. */
object DeepSeekResponseParser {

    fun parse(content: String, durationMs: Long): ParsedAiResponse {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) throw DeepSeekException("DeepSeek вернул ответ в неожиданном формате.")
        val json = runCatching { JSONObject(content.substring(start, end + 1)) }
            .getOrElse { throw DeepSeekException("Не удалось разобрать JSON от DeepSeek.") }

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
