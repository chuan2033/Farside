package hook.HyperBackscreen.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 宿主进程里各功能运行状态的日志格式，以及反馈日志包里把这些日志汇总成状态表的逻辑。
 *
 * 一条状态日志写作 `Runtime state t=<毫秒时间戳> <键>=<值>`，由 [RuntimeStateReporter] 在值变化时写入，
 * 随 Farside 日志 tag 进入 logcat 和 LSPosed 模块日志。导出反馈时 [buildReport] 按键取最后一次的值，
 * 新功能只要调用 [RuntimeStateReporter.report]，日志包里就有它的状态，导出逻辑不用改。
 */
object RuntimeStateLog {
    const val MARKER = "Runtime state"

    /** 值最长保留的字符数；超出的部分截掉，防止一条状态把日志撑满。 */
    const val MAX_VALUE_LENGTH = 400

    /** 最近变化列表最多列出的条数。 */
    const val MAX_HISTORY = 300

    private val KEY_PATTERN = Regex("[A-Za-z0-9_.]+")
    private val LINE_PATTERN = Regex("""Runtime state t=(\d+) ([A-Za-z0-9_.]+)=(.*)$""")

    /** 一条状态。 */
    data class Entry(val time: Long, val key: String, val value: String)

    /** 键只允许字母、数字、下划线和点；值合成一行并截断。 */
    @JvmStatic
    fun format(time: Long, key: String, value: String): String {
        require(KEY_PATTERN.matches(key)) { "Invalid runtime state key: $key" }
        return "$MARKER t=$time $key=${sanitize(value)}"
    }

    @JvmStatic
    fun sanitize(value: String): String {
        val single = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').trim()
        return if (single.length <= MAX_VALUE_LENGTH) single else single.take(MAX_VALUE_LENGTH) + "…"
    }

    /**
     * 从若干份日志文本里取出全部状态日志。同一条状态可能同时出现在 logcat 和 LSPosed 日志里，
     * 按「时间 + 键 + 值」去重，结果按时间排序。
     */
    fun parse(vararg logs: String): List<Entry> {
        val seen = LinkedHashSet<Entry>()
        logs.forEach { log ->
            log.lineSequence().forEach { line ->
                val match = LINE_PATTERN.find(line) ?: return@forEach
                val time = match.groupValues[1].toLongOrNull() ?: return@forEach
                seen += Entry(time, match.groupValues[2], match.groupValues[3].trimEnd())
            }
        }
        return seen.sortedWith(compareBy<Entry> { it.time }.thenBy { it.key })
    }

    /** 状态表：每个键最后一次的值，按键排序；后面附最近的变化记录。 */
    fun buildReport(vararg logs: String): String {
        val entries = parse(*logs)
        if (entries.isEmpty()) {
            return "No runtime state lines found. The related feature may not have run since the last reboot, " +
                "or the log buffers were rotated.\n"
        }
        val latest = entries.groupBy { it.key }.mapValues { (_, values) -> values.last() }.toSortedMap()
        return buildString {
            appendLine("=== latest ===")
            latest.values.forEach { appendLine("${it.key}=${it.value}  (${formatTime(it.time)})") }
            appendLine()
            appendLine("=== recent changes ===")
            entries.takeLast(MAX_HISTORY).forEach { appendLine("${formatTime(it.time)} ${it.key}=${it.value}") }
        }
    }

    private fun formatTime(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(time))
}
