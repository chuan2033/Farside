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

    private const val WATCH_VAR = "farside_native_lyric_watch"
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
        return true
    }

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
