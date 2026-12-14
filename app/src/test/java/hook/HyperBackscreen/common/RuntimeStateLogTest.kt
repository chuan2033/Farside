package hook.HyperBackscreen.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeStateLogTest {
    private fun logcatLine(message: String) =
        "12-14 10:00:00.000  4125  4125 I LSPosedFramework: (com.xiaomi.subscreencenter)" +
            "[hook.HyperBackscreen,Farside,101d-1a2-2-1,0,1] $message"

    @Test fun formattedLineParsesBack() {
        val line = RuntimeStateLog.format(1_000L, "lyric.stock_card", "other_source lyric_publisher=a card_package=b")
        val entries = RuntimeStateLog.parse(logcatLine(line))
        assertEquals(listOf(RuntimeStateLog.Entry(1_000L, "lyric.stock_card", "other_source lyric_publisher=a card_package=b")), entries)
    }

    @Test fun valueIsFlattenedAndTruncated() {
        assertEquals("a b c", RuntimeStateLog.sanitize("a\nb\r\nc\n"))
        val long = "x".repeat(RuntimeStateLog.MAX_VALUE_LENGTH + 50)
        assertEquals(RuntimeStateLog.MAX_VALUE_LENGTH + 1, RuntimeStateLog.sanitize(long).length)
    }

    @Test(expected = IllegalArgumentException::class)
    fun keyWithSpaceIsRejected() {
        RuntimeStateLog.format(1L, "bad key", "v")
    }

    @Test fun sameLineInTwoLogsCountsOnce() {
        val line = logcatLine(RuntimeStateLog.format(5L, "music_card.attach", "attached"))
        val lsposed = "[ 2026-12-14T10:00:00.000 ] hook.HyperBackscreen,Farside " +
            RuntimeStateLog.format(5L, "music_card.attach", "attached")
        assertEquals(1, RuntimeStateLog.parse(line, lsposed).size)
    }

    @Test fun reportKeepsLatestValuePerKey() {
        val log = listOf(
            RuntimeStateLog.format(10L, "lyric.subscription", "registered via V4"),
            RuntimeStateLog.format(30L, "lyric.subscription", "service_died"),
            RuntimeStateLog.format(20L, "lyric.enabled", "true"),
        ).joinToString("\n") { logcatLine(it) }
        val report = RuntimeStateLog.buildReport(log)
        val latest = report.substringAfter("=== latest ===").substringBefore("=== recent changes ===")
        assertTrue(latest.contains("lyric.subscription=service_died"))
        assertFalse(latest.contains("registered via V4"))
        assertTrue(latest.indexOf("lyric.enabled") < latest.indexOf("lyric.subscription"))
        val history = report.substringAfter("=== recent changes ===")
        assertTrue(history.indexOf("registered via V4") < history.indexOf("lyric.enabled=true"))
        assertTrue(history.indexOf("lyric.enabled=true") < history.indexOf("service_died"))
    }

    @Test fun unrelatedLinesAreIgnored() {
        val report = RuntimeStateLog.buildReport(logcatLine("Hook installed: something"), "")
        assertTrue(report.startsWith("No runtime state lines found"))
    }
}
