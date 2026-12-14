package hook.HyperBackscreen.lyric

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/** 歌词下面那一行小字显示什么。 */
@Serializable
internal enum class LyricSubtitleMode {
    /** 有翻译显示翻译，没有时显示音译。 */
    @SerialName("auto") AUTO,
    @SerialName("translation") TRANSLATION,
    @SerialName("phonetic") PHONETIC,
    @SerialName("none") NONE;

    fun pick(translation: String?, phonetic: String?): String? {
        val t = translation?.takeIf { it.isNotBlank() }
        val p = phonetic?.takeIf { it.isNotBlank() }
        return when (this) {
            AUTO -> t ?: p
            TRANSLATION -> t
            PHONETIC -> p
            NONE -> null
        }
    }
}

@Serializable
internal enum class LyricAlign {
    @SerialName("start") START,
    @SerialName("center") CENTER,
}

/** 没有歌词时 Farside 音乐卡片显示什么。 */
@Serializable
internal enum class LyricEmptyMode {
    /** 停在封面模式（大封面）。 */
    @SerialName("cover") COVER,
    /** 进歌词模式，歌词区显示「暂无歌词」。 */
    @SerialName("hint") HINT,
}

/** Farside 音乐卡片的歌词样式，存在偏好 `rear_lyric_style` 里。 */
@Serializable
internal data class LyricStyle(
    val subtitle: LyricSubtitleMode = LyricSubtitleMode.AUTO,
    /** 歌词字号，相对默认字号的百分比。 */
    val sizePercent: Int = DEFAULT_SIZE,
    val align: LyricAlign = LyricAlign.START,
    val empty: LyricEmptyMode = LyricEmptyMode.COVER,
) {
    val sizeScale: Float get() = sizePercent / 100f

    fun normalized(): LyricStyle = copy(sizePercent = normalizeSize(sizePercent))

    companion object {
        const val DEFAULT_SIZE = 100
        const val MIN_SIZE = 70
        const val MAX_SIZE = 130
        const val SIZE_STEP = 5

        fun normalizeSize(value: Int): Int =
            ((value.coerceIn(MIN_SIZE, MAX_SIZE).toFloat() / SIZE_STEP).roundToInt() * SIZE_STEP)

        /** 字段缺失或取值未知时那一项用默认值；整段读不出来时用全部默认值。 */
        @JvmStatic
        fun decode(raw: String?): LyricStyle = decodeOrNull(raw) ?: LyricStyle()

        /** 整段不是这个格式的 JSON 时返回 null（备份校验用）。 */
        @JvmStatic
        fun decodeOrNull(raw: String?): LyricStyle? =
            raw?.let { runCatching { LyricSettingsJson.json.decodeFromString(serializer(), it) }.getOrNull() }
                ?.normalized()

        @JvmStatic
        fun encode(style: LyricStyle): String = LyricSettingsJson.json.encodeToString(serializer(), style.normalized())
    }
}

/** 某个播放器的歌词设置。 */
@Serializable
internal data class LyricAppSetting(
    /** 这个 App 用哪个来源的歌词；只在全局歌词来源为自动时生效（两家都订阅）。 */
    val source: LyricSourceMode = LyricSourceMode.AUTO,
    /** 歌词时间偏移（毫秒），正数让歌词提前。 */
    val offsetMs: Int = 0,
) {
    fun normalized(): LyricAppSetting = copy(offsetMs = normalizeOffset(offsetMs))

    companion object {
        const val MAX_OFFSET_MS = 3000
        const val OFFSET_STEP_MS = 50

        fun normalizeOffset(value: Int): Int =
            ((value.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS).toFloat() / OFFSET_STEP_MS).roundToInt() * OFFSET_STEP_MS)
    }
}

/** 按播放器包名保存的歌词设置，存在偏好 `rear_lyric_apps` 里（包名 → 设置），保留用户添加过的每个 App。 */
internal object LyricAppSettings {
    private val serializer = MapSerializer(String.serializer(), LyricAppSetting.serializer())

    @JvmStatic
    fun decode(raw: String?): Map<String, LyricAppSetting> = decodeOrNull(raw) ?: emptyMap()

    /** 整段不是这个格式的 JSON 时返回 null（备份校验用）。 */
    @JvmStatic
    fun decodeOrNull(raw: String?): Map<String, LyricAppSetting>? =
        raw?.let { runCatching { LyricSettingsJson.json.decodeFromString(serializer, it) }.getOrNull() }
            ?.let(::normalize)

    @JvmStatic
    fun encode(settings: Map<String, LyricAppSetting>): String =
        LyricSettingsJson.json.encodeToString(serializer, normalize(settings))

    fun of(settings: Map<String, LyricAppSetting>, packageName: String?): LyricAppSetting =
        packageName?.let { settings[it] } ?: LyricAppSetting()

    /** 添加或修改一个 App 的设置。 */
    fun with(settings: Map<String, LyricAppSetting>, packageName: String, setting: LyricAppSetting): Map<String, LyricAppSetting> =
        LinkedHashMap(settings).apply { put(packageName.trim(), setting.normalized()) }

    fun without(settings: Map<String, LyricAppSetting>, packageName: String): Map<String, LyricAppSetting> =
        LinkedHashMap(settings).apply { remove(packageName) }

    /** 按应用选择页勾选结果：新勾选的用默认设置加入，取消勾选的移除，留下的保持原设置。 */
    fun withPackages(settings: Map<String, LyricAppSetting>, packages: Collection<String>): Map<String, LyricAppSetting> {
        val wanted = packages.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val next = LinkedHashMap<String, LyricAppSetting>()
        settings.forEach { (key, value) -> if (key in wanted) next[key] = value }
        wanted.forEach { key -> if (key !in next) next[key] = LyricAppSetting() }
        return next
    }

    private fun normalize(settings: Map<String, LyricAppSetting>): Map<String, LyricAppSetting> =
        settings.asSequence()
            .filter { (key, _) -> key.isNotBlank() }
            .map { (key, value) -> key.trim() to value.normalized() }
            .toMap(LinkedHashMap())
}

private object LyricSettingsJson {
    /** 未知字段忽略、未知枚举值退回默认：备份可能来自别的版本。 */
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = false
    }
}
