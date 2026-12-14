package hook.HyperBackscreen.common

import hook.HyperBackscreen.model.RearScreenOffTimeout
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 时间段，按一天里的分钟数（0–1439）。开始晚于结束时跨零点，例如 23:00–7:00；开始等于结束表示全天。
 */
@Serializable
data class SceneTimeWindow(
    val startMinute: Int = 22 * 60,
    val endMinute: Int = 7 * 60,
) {
    fun normalized(): SceneTimeWindow =
        SceneTimeWindow(startMinute.coerceIn(0, MINUTES_PER_DAY - 1), endMinute.coerceIn(0, MINUTES_PER_DAY - 1))

    fun contains(minuteOfDay: Int): Boolean = when {
        startMinute == endMinute -> true
        startMinute < endMinute -> minuteOfDay in startMinute until endMinute
        else -> minuteOfDay >= startMinute || minuteOfDay < endMinute
    }

    companion object {
        const val MINUTES_PER_DAY = 24 * 60
    }
}

/** 场景的条件：设了的几项要同时满足。 */
@Serializable
data class SceneConditions(
    val time: SceneTimeWindow? = null,
    val charging: Boolean = false,
    /** 连接了有线耳机或蓝牙音频设备。 */
    val audioDevice: Boolean = false,
    val musicPlaying: Boolean = false,
) {
    val isEmpty: Boolean get() = time == null && !charging && !audioDevice && !musicPlaying
}

/** 场景满足时临时替换的设置：只替换设了的几项，其余仍用各页面里的设置。 */
@Serializable
data class SceneActions(
    /** 背屏壁纸 id（背屏中心壁纸列表里的条目 id）。 */
    val wallpaperId: Int? = null,
    /** 背屏息屏时间（毫秒），取值见 [SceneRules.SCREEN_OFF_TIMEOUT_OPTIONS]。 */
    val screenOffTimeoutMs: Long? = null,
    val batteryRing: Boolean? = null,
    val musicCard: Boolean? = null,
) {
    val isEmpty: Boolean get() = wallpaperId == null && screenOffTimeoutMs == null && batteryRing == null && musicCard == null
}

@Serializable
data class SceneRule(
    val id: String,
    val enabled: Boolean = true,
    val conditions: SceneConditions = SceneConditions(),
    val actions: SceneActions = SceneActions(),
)

/** 当前的环境状态。 */
data class SceneState(
    /** 当天第几分钟；没有规则用到时间段时不读取，为 null。 */
    val minuteOfDay: Int? = null,
    val charging: Boolean = false,
    val audioDevice: Boolean = false,
    val musicPlaying: Boolean = false,
)

/** 场景要监听的环境信号：只监听已启用的规则用到的几项。 */
data class SceneSignals(
    val time: Boolean = false,
    val charging: Boolean = false,
    val audioDevice: Boolean = false,
    val musicPlaying: Boolean = false,
) {
    val any: Boolean get() = time || charging || audioDevice || musicPlaying

    companion object {
        @JvmField val NONE = SceneSignals()
    }
}

/** 场景解析结果：每一项来自满足条件、排在最上面、设了这一项的规则；null 表示用原设置。 */
data class SceneOverrides(
    val wallpaperId: Int? = null,
    val screenOffTimeoutMs: Long? = null,
    val batteryRing: Boolean? = null,
    val musicCard: Boolean? = null,
    /** 当前满足条件的规则 id，按列表顺序。 */
    val activeRuleIds: List<String> = emptyList(),
) {
    companion object {
        @JvmField val NONE = SceneOverrides()
    }
}

/** 按场景自动切换的规则，存在偏好 `scene_rules` 里（JSON 数组，列表顺序就是优先级）。 */
object SceneRules {
    const val MAX_RULES = 20

    /** 场景可选的背屏息屏时间：各档位里覆盖系统的那几档（不含「跟随系统」）。 */
    @JvmField
    val SCREEN_OFF_TIMEOUT_OPTIONS: List<Long> = RearScreenOffTimeout.entries
        .filter { it.overridesSystem }
        .map { it.timeoutMillis.toLong() }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = false
    }
    private val serializer = ListSerializer(SceneRule.serializer())

    /** 读出规则；格式错误时返回空列表。 */
    @JvmStatic
    fun decode(raw: String?): List<SceneRule> = decodeOrNull(raw) ?: emptyList()

    /** 读出规则；格式错误时返回 null（备份校验用）。空字符串按没有规则处理。 */
    @JvmStatic
    fun decodeOrNull(raw: String?): List<SceneRule>? {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { normalize(json.decodeFromString(serializer, raw)) }.getOrNull()
    }

    @JvmStatic
    fun encode(rules: List<SceneRule>): String = json.encodeToString(serializer, normalize(rules))

    /** 规范化：去掉空 id 与重复 id，限制数量、时间段范围与息屏时间取值。 */
    @JvmStatic
    fun normalize(rules: List<SceneRule>): List<SceneRule> {
        val ids = HashSet<String>()
        return rules.asSequence()
            .filter { it.id.isNotBlank() && ids.add(it.id) }
            .take(MAX_RULES)
            .map { rule ->
                rule.copy(
                    conditions = rule.conditions.copy(time = rule.conditions.time?.normalized()),
                    actions = rule.actions.copy(
                        screenOffTimeoutMs = rule.actions.screenOffTimeoutMs
                            ?.takeIf { it in SCREEN_OFF_TIMEOUT_OPTIONS },
                    ),
                )
            }
            .toList()
    }

    /** 规则可以生效：已启用，至少有一个条件和一个动作。 */
    @JvmStatic
    fun isUsable(rule: SceneRule): Boolean = rule.enabled && !rule.conditions.isEmpty && !rule.actions.isEmpty

    @JvmStatic
    fun matches(rule: SceneRule, state: SceneState): Boolean {
        if (!isUsable(rule)) return false
        val c = rule.conditions
        val minute = state.minuteOfDay
        if (c.time != null && (minute == null || !c.time.contains(minute))) return false
        if (c.charging && !state.charging) return false
        if (c.audioDevice && !state.audioDevice) return false
        if (c.musicPlaying && !state.musicPlaying) return false
        return true
    }

    /** 每一项取满足条件、排在最上面、设了这一项的规则。 */
    @JvmStatic
    fun resolve(rules: List<SceneRule>, state: SceneState): SceneOverrides {
        val active = rules.filter { matches(it, state) }
        if (active.isEmpty()) return SceneOverrides.NONE
        return SceneOverrides(
            wallpaperId = active.firstNotNullOfOrNull { it.actions.wallpaperId },
            screenOffTimeoutMs = active.firstNotNullOfOrNull { it.actions.screenOffTimeoutMs },
            batteryRing = active.firstNotNullOfOrNull { it.actions.batteryRing },
            musicCard = active.firstNotNullOfOrNull { it.actions.musicCard },
            activeRuleIds = active.map { it.id },
        )
    }

    /** 可以生效的规则用到的环境信号。 */
    @JvmStatic
    fun signals(rules: List<SceneRule>): SceneSignals {
        val usable = rules.filter(::isUsable)
        return SceneSignals(
            time = usable.any { it.conditions.time != null },
            charging = usable.any { it.conditions.charging },
            audioDevice = usable.any { it.conditions.audioDevice },
            musicPlaying = usable.any { it.conditions.musicPlaying },
        )
    }

    /** 运行状态里的一行摘要。 */
    @JvmStatic
    fun describe(state: SceneState, overrides: SceneOverrides): String =
        "time=%s charging=%s audio=%s music=%s active=%s wallpaper=%s timeout=%s ring=%s card=%s".format(
            Locale.ROOT,
            state.minuteOfDay?.let { "%02d:%02d".format(Locale.ROOT, it / 60, it % 60) } ?: "-",
            state.charging, state.audioDevice, state.musicPlaying,
            overrides.activeRuleIds.joinToString(",").ifEmpty { "-" },
            overrides.wallpaperId ?: "-", overrides.screenOffTimeoutMs ?: "-",
            overrides.batteryRing ?: "-", overrides.musicCard ?: "-",
        )
}

/**
 * 场景壁纸的切换与恢复。进入场景时记下原来的壁纸，离开时切回去；场景期间用户自己换了壁纸，
 * 就不再替换，离开时也不恢复。
 */
object SceneWallpaperPolicy {
    /** 一步的结果：要切到的壁纸（null 表示不切），以及更新后的记录。 */
    data class Step(val switchTo: Int?, val saved: Int?, val applied: Int?)

    /**
     * @param desired 场景要的壁纸，null 表示没有场景替换壁纸
     * @param current 当前壁纸
     * @param saved   进入场景前的壁纸
     * @param applied 场景切上去的壁纸；用户换过壁纸后为 null
     * @param available 壁纸列表里有没有某个 id
     */
    @JvmStatic
    fun step(desired: Int?, current: Int?, saved: Int?, applied: Int?, available: (Int) -> Boolean): Step {
        if (current == null) return Step(null, saved, applied)
        if (desired == null) {
            // 离开场景：壁纸还是场景切上去的那张时恢复原来的。
            val restore = saved?.takeIf { applied != null && current == applied && it != current && available(it) }
            return Step(restore, null, null)
        }
        val inScene = saved != null
        if (inScene && applied != null && current != applied) {
            // 场景期间用户自己换了壁纸：之后不再替换，离开时也不恢复。
            return Step(null, saved, null)
        }
        if (inScene && applied == null && current != desired) return Step(null, saved, null)
        val original = saved ?: current
        if (current == desired) return Step(null, original, desired)
        if (!available(desired)) return Step(null, saved, applied)
        return Step(desired, original, desired)
    }
}
