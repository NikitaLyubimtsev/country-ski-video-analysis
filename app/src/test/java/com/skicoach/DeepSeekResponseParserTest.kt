package com.skicoach

import com.skicoach.analysis.DeepSeekException
import com.skicoach.analysis.DeepSeekResponseParser
import com.skicoach.data.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekResponseParserTest {

    @Test
    fun `parses quick analysis with markdown wrapper`() {
        val content = """
            ```json
            {"summary":"Нужно полнее разгибать ногу","score":82,
             "findings":[{"title":"Недоразгибание","detail":"Колено остаётся согнутым","severity":"MAJOR","timestampMs":4200,"drill":"Прыжки в горку"}]}
            ```
        """.trimIndent()

        val parsed = DeepSeekResponseParser.parse(content, durationMs = 10_000)
        assertEquals(82, parsed.score)
        assertEquals(1, parsed.findings.size)
        assertEquals(Severity.MAJOR, parsed.findings.first().severity)
        assertEquals(4200L, parsed.findings.first().tMs)
        assertEquals("Прыжки в горку", parsed.findings.first().drill)
        assertTrue(parsed.report == null)
    }

    @Test
    fun `parses deep report with priorities and plan`() {
        val content = """
            {"summary":"Разбор","score":74,
             "findings":[{"title":"Асимметрия","detail":"Правая нога слабее","severity":"MINOR","timestampMs":3000}],
             "expert_report":"Фаза толчка: ...",
             "priorities":["Симметрия","Разгибание"],
             "plan":["Неделя 1: одноногие толчки"]}
        """.trimIndent()

        val parsed = DeepSeekResponseParser.parse(content, durationMs = 12_000)
        assertTrue(parsed.report!!.contains("Фаза толчка"))
        assertTrue(parsed.report!!.contains("Симметрия"))
        assertTrue(parsed.report!!.contains("Неделя 1"))
    }

    @Test
    fun `extracts json surrounded by prose and code fence`() {
        val content = """
            Вот разбор:
            ```json
            {"summary":"ok","score":81,"findings":[{"title":"x","detail":"y","severity":"MINOR"}]}
            ```
            Если что — спрашивай.
        """.trimIndent()
        val parsed = DeepSeekResponseParser.parse(content, 10_000)
        assertEquals(81, parsed.score)
        assertEquals(1, parsed.findings.size)
    }

    @Test
    fun `repairs raw newlines and trailing commas`() {
        val content = "{\"summary\":\"первая строка\nвторая\",\"score\":80," +
            "\"findings\":[{\"title\":\"x\",\"detail\":\"y\",\"severity\":\"MINOR\",},],}"
        val parsed = DeepSeekResponseParser.parse(content, 10_000)
        assertEquals(80, parsed.score)
        assertTrue(parsed.summary.contains("первая строка"))
    }

    @Test(expected = DeepSeekException::class)
    fun `throws when no findings`() {
        DeepSeekResponseParser.parse("""{"summary":"ok","score":90,"findings":[]}""", 5_000)
    }

    @Test
    fun `timestamps outside duration are dropped`() {
        val parsed = DeepSeekResponseParser.parse(
            """{"summary":"ok","score":90,"findings":[{"title":"x","detail":"y","severity":"MINOR","timestampMs":999999}]}""",
            durationMs = 10_000,
        )
        assertNull(parsed.findings.first().tMs)
    }
}
