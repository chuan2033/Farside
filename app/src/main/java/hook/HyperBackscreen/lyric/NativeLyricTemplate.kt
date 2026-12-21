package hook.HyperBackscreen.lyric

import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * 背屏自带音乐卡片模板（`assets/smart_assistant/music` 的 manifest.xml）里沉浸式歌词页的应用名单补丁。
 *
 * 模板在 `<Function name="onLyricAppChange">` 里用写死的几个包名算出 `lyricAppPkgSupported`，不在名单里的 App
 * 没有歌词按钮、也进不了歌词页。宿主每次加载模板都重新解析一份 DOM（`ResourceManager.getManifestRoot`），
 * 在交给 `ScreenElementRoot` 之前改这份 DOM：
 *
 * - 名单表达式外面包一层：根变量 [FLAG_VAR] 为 1 时直接判为支持，否则照原表达式算；
 * - 加一个 `<Var>` 盯着 [FLAG_VAR]，变化时调用 `onLyricAppChange`，由模板自己进出歌词页。
 *
 * [FLAG_VAR] 由 RearLyricHost 按卡片正在播放的 App 有没有整首歌词写入（见 [NativeLyricFeed.appSupported]）。
 * 没写过时是 0，模板的行为和原来完全一样。纯 DOM 逻辑，单元测试直接覆盖。
 */
internal object NativeLyricTemplate {
    const val FLAG_VAR = "farside_native_lyric"
    /** 模板自己的「沉浸式歌词」开关（宿主设置项，默认开）和名单判定结果。 */
    const val IMMERSIVE_ENABLED_VAR = "immersiveLyricEnabled"
    const val APP_SUPPORTED_VAR = "lyricAppSupported"
    /** 歌词页当前句的 `<Text>`（五个歌词槽位里的第三个，换句时由模板滚动到这个位置）。 */
    const val CURRENT_LINE_TEXT = "lyric_text2"

    /** 根变量：1 时歌词页息屏也播换句动画（见 [patchAodAnimation]）。 */
    const val AOD_ANIM_VAR = "farside_aod_lyric_anim"

    private const val WATCH_VAR = "farside_native_lyric_watch"
    private const val AWAKE_CONDITION = "((#inAod == 0) ** (#isAodState == 0))"
    private val ANIMATED_FUNCTIONS = listOf("lyricShift", "lyricIntroEnd")
    private const val PROGRESS_INTERVAL_VAR = "lyricProgressInterval"
    private const val AOD_PROGRESS_INTERVAL = "ifelse((#inAod == 1),1000,200)"
    private const val FRAME_BOOST_FUNCTION = "lyricFrameBoost"
    private const val FRAME_REST_FUNCTION = "lyricAodFrameRest"
    private const val AOD_ANIM_REST_FUNCTION = "farside_aod_lyric_frame_rest"
    /** 换句动画（Folme 弹簧，响应 0.45 s、最长延迟 60 ms）播完的时间，过后息屏帧率降回 0。 */
    private const val AOD_ANIM_REST_MS = 1000
    private const val APP_FUNCTION = "onLyricAppChange"
    private const val PKG_SUPPORTED_VAR = "lyricAppPkgSupported"

    /** 改了（或之前已经改过）返回 true；模板里没有沉浸式歌词页时什么都不做，返回 false。 */
    fun patch(root: Element): Boolean {
        if (isPatched(root)) return true
        val function = children(root, "Function").firstOrNull { it.getAttribute("name") == APP_FUNCTION } ?: return false
        val command = descendants(function, "VariableCommand")
            .firstOrNull { it.getAttribute("name") == PKG_SUPPORTED_VAR } ?: return false
        val original = command.getAttribute("expression").trim().takeIf { it.isNotEmpty() } ?: return false
        command.setAttribute("expression", "ifelse((#$FLAG_VAR == 1),1,($original))")
        val document = root.ownerDocument
        val call = document.createElement("FunctionCommand").apply { setAttribute("target", APP_FUNCTION) }
        val trigger = document.createElement("Trigger").apply { appendChild(call) }
        val watch = document.createElement("Var").apply {
            setAttribute("name", WATCH_VAR)
            setAttribute("expression", "#$FLAG_VAR")
            setAttribute("threshold", "1")
            appendChild(trigger)
        }
        root.insertBefore(watch, function)
        patchAodAnimation(root)
        return true
    }

    /**
     * 息屏时的换句动画。模板换句（`lyricShift`）和第一句开始（`lyricIntroEnd`）只在亮屏时播滚动和高亮动画，
     * 息屏时直接跳到新的一句；`lyricFrameBoost` 在息屏时把帧率提到 30、300 ms 后由 `lyricAodFrameRest` 降回 0。
     * 根变量 [AOD_ANIM_VAR] 为 1 时：两处动画息屏也播，帧率保持到动画播完（[AOD_ANIM_REST_MS]）再降回 0，
     * 进度和亮屏一样 200 ms 读一次（`lyricProgressInterval`，息屏原来是 1000 ms）。
     * 为 0 时和原模板一样。模板结构对不上的部分跳过，返回是否全部改上。
     */
    internal fun patchAodAnimation(root: Element): Boolean {
        val functions = children(root, "Function").associateBy { it.getAttribute("name") }
        var complete = true
        // 息屏时宿主每秒才读一次进度，换句最多晚一秒：开关开着时和亮屏一样 200 ms 读一次。
        val interval = children(root, "Var").firstOrNull {
            it.getAttribute("name") == PROGRESS_INTERVAL_VAR && it.getAttribute("expression").trim() == AOD_PROGRESS_INTERVAL
        }
        if (interval != null) {
            interval.setAttribute("expression", "ifelse(((#inAod == 1) ** (#$AOD_ANIM_VAR == 0)),1000,200)")
        } else {
            complete = false
        }
        for (name in ANIMATED_FUNCTIONS) {
            val command = functions[name]?.let { conditional(it, AWAKE_CONDITION) }
            if (command == null) {
                complete = false
                continue
            }
            command.setAttribute(command.conditionAttribute(), "($AWAKE_CONDITION || (#$AOD_ANIM_VAR == 1))")
        }
        val rest = functions[FRAME_REST_FUNCTION]
        val restCommand = rest?.let { descendants(it, "MultiCommand").firstOrNull() }
        val boostCommand = functions[FRAME_BOOST_FUNCTION]?.let { boost ->
            descendants(boost, "MultiCommand").firstOrNull { descendants(it, "FrameRateCommand").isNotEmpty() }
        }
        if (rest == null || restCommand == null || boostCommand == null) return false
        val original = restCommand.getAttribute("condition").trim().takeIf { it.isNotEmpty() } ?: return false
        // 动画息屏也播时，模板原来的 300 ms 降帧率不执行，改由下面新加的函数在动画播完后执行。
        val longRest = (rest.cloneNode(true) as Element).apply { setAttribute("name", AOD_ANIM_REST_FUNCTION) }
        descendants(longRest, "MultiCommand").first()
            .setAttribute("condition", "($original ** (#$AOD_ANIM_VAR == 1))")
        restCommand.setAttribute("condition", "($original ** (#$AOD_ANIM_VAR == 0))")
        root.insertBefore(longRest, rest.nextSibling)
        boostCommand.appendChild(
            root.ownerDocument.createElement("FunctionCommand").apply {
                setAttribute("target", AOD_ANIM_REST_FUNCTION)
                setAttribute("delay", AOD_ANIM_REST_MS.toString())
                setAttribute("delayCondition", "1")
            },
        )
        return complete
    }

    /** [function] 里条件正好是 [condition] 的 `IfCommand`（`ifCondition`）或 `MultiCommand`（`condition`）。 */
    private fun conditional(function: Element, condition: String): Element? =
        (descendants(function, "IfCommand") + descendants(function, "MultiCommand"))
            .firstOrNull { it.getAttribute(it.conditionAttribute()).trim() == condition }

    private fun Element.conditionAttribute(): String = if (tagName == "IfCommand") "ifCondition" else "condition"

    /** [node] 所在的模板已经打过补丁，也就是有沉浸式歌词页。 */
    fun hasNativePage(node: Node?): Boolean {
        val root = (node as? Element)?.ownerDocument?.documentElement ?: return false
        return isPatched(root)
    }

    private fun isPatched(root: Element): Boolean = children(root, "Var").any { it.getAttribute("name") == WATCH_VAR }

    private fun children(parent: Element, tag: String): List<Element> {
        val result = ArrayList<Element>()
        var child = parent.firstChild
        while (child != null) {
            if (child is Element && child.tagName == tag) result.add(child)
            child = child.nextSibling
        }
        return result
    }

    private fun descendants(parent: Element, tag: String): List<Element> {
        val nodes = parent.getElementsByTagName(tag)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }
}
