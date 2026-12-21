package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

class NativeLyricTemplateTest {
    private val supportedExpression =
        "ifelse((eqs(@lyricAppPkgNow,'com.tencent.qqmusic') || eqs(@lyricAppPkgNow,'com.netease.cloudmusic')),1,0)"

    /** 背屏自带音乐卡片模板里和应用名单有关的部分（结构与 426121015 的 manifest.xml 一致）。 */
    private val stockTemplate = """
        <Widget frameRate="60" version="2">
          <Var name="lyricAppPkg" type="string" expression="@music_control.package"/>
          <Var name="lyricAppPkgSupported" type="number" expression="1" const="true"/>
          <Var name="lyricAppWatch" expression="@lyricAppPkg" type="string">
            <Trigger><FunctionCommand target="onLyricAppChange"/></Trigger>
          </Var>
          <Function name="onLyricSettingsChange">
            <VariableCommand name="immersiveLyricEnabled" expression="0" type="number"/>
          </Function>
          <Function name="onLyricAppChange">
            <VariableCommand name="lyricAppPkgNow" expression="@music_control.package" type="string"/>
            <VariableCommand name="lyricAppPkgSupported" expression="$supportedExpression" type="number"/>
            <MultiCommand condition="(#lyricAppPkgSupported != #lyricAppSupported)">
              <PermanenceCommand name="lyricAppSupported" expression="#lyricAppPkgSupported" type="number"/>
            </MultiCommand>
          </Function>
          <Group name="music_part">
            <MusicControl name="music_control" enableLyric="#isLyricPage"/>
          </Group>
        </Widget>
    """.trimIndent()

    private fun parse(xml: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream()).documentElement

    private fun children(parent: Element, tag: String): List<Element> {
        val result = ArrayList<Element>()
        var child = parent.firstChild
        while (child != null) {
            if (child is Element && child.tagName == tag) result.add(child)
            child = child.nextSibling
        }
        return result
    }

    private fun appFunction(root: Element) = children(root, "Function").single { it.getAttribute("name") == "onLyricAppChange" }

    private fun supportedCommand(root: Element): Element {
        val commands = appFunction(root).getElementsByTagName("VariableCommand")
        return (0 until commands.length).map { commands.item(it) as Element }
            .single { it.getAttribute("name") == "lyricAppPkgSupported" }
    }

    @Test fun wrapsTheAppListWithTheFarsideFlag() {
        val root = parse(stockTemplate)
        assertTrue(NativeLyricTemplate.patch(root))
        assertEquals(
            "ifelse((#farside_native_lyric == 1),1,($supportedExpression))",
            supportedCommand(root).getAttribute("expression"),
        )
    }

    @Test fun addsAWatcherThatRerunsTheAppCheckWhenTheFlagChanges() {
        val root = parse(stockTemplate)
        NativeLyricTemplate.patch(root)
        val watch = children(root, "Var").single { it.getAttribute("name") == "farside_native_lyric_watch" }
        assertEquals("#farside_native_lyric", watch.getAttribute("expression"))
        assertEquals("1", watch.getAttribute("threshold"))
        val call = (watch.getElementsByTagName("FunctionCommand").item(0) as Element)
        assertEquals("onLyricAppChange", call.getAttribute("target"))
        assertEquals("Trigger", (call.parentNode as Element).tagName)
    }

    @Test fun patchingTwiceChangesNothingMore() {
        val root = parse(stockTemplate)
        NativeLyricTemplate.patch(root)
        val expression = supportedCommand(root).getAttribute("expression")
        assertTrue(NativeLyricTemplate.patch(root))
        assertEquals(expression, supportedCommand(root).getAttribute("expression"))
        assertEquals(1, children(root, "Var").count { it.getAttribute("name") == "farside_native_lyric_watch" })
    }

    @Test fun otherCommandsAndFunctionsStayUntouched() {
        val root = parse(stockTemplate)
        NativeLyricTemplate.patch(root)
        val settings = children(root, "Function").single { it.getAttribute("name") == "onLyricSettingsChange" }
        assertEquals("0", (settings.getElementsByTagName("VariableCommand").item(0) as Element).getAttribute("expression"))
        // 根节点上的 Var 定义不动，只改函数里的赋值。
        val definition = children(root, "Var").single { it.getAttribute("name") == "lyricAppPkgSupported" }
        assertEquals("1", definition.getAttribute("expression"))
    }

    @Test fun nativePageIsSeenFromAnyElementOfThePatchedTemplate() {
        val root = parse(stockTemplate)
        val musicControl = root.getElementsByTagName("MusicControl").item(0) as Element
        assertFalse(NativeLyricTemplate.hasNativePage(musicControl))
        NativeLyricTemplate.patch(root)
        assertTrue(NativeLyricTemplate.hasNativePage(musicControl))
        assertTrue(NativeLyricTemplate.hasNativePage(root))
        assertFalse(NativeLyricTemplate.hasNativePage(null))
    }

    @Test fun templateWithoutLyricPageIsLeftAlone() {
        val xml = """
            <Widget version="2">
              <Var name="isPlay" expression="1"/>
              <Group><MusicControl name="music_control"/></Group>
            </Widget>
        """.trimIndent()
        val root = parse(xml)
        assertFalse(NativeLyricTemplate.patch(root))
        assertEquals(1, children(root, "Var").size)
        assertFalse(NativeLyricTemplate.hasNativePage(root))
    }

    @Test fun functionWithoutTheAppListIsLeftAlone() {
        val xml = """
            <Widget version="2">
              <Function name="onLyricAppChange">
                <VariableCommand name="lyricAppPkgNow" expression="@music_control.package" type="string"/>
              </Function>
            </Widget>
        """.trimIndent()
        val root = parse(xml)
        assertFalse(NativeLyricTemplate.patch(root))
        assertTrue(children(root, "Var").isEmpty())
    }

    /** 模板里换句动画和息屏帧率有关的部分（结构与 426121015 的 manifest.xml 一致）。 */
    private val animationTemplate = """
        <Widget frameRate="60" version="2">
          <Var name="lyricProgressInterval" type="number" expression="ifelse((#inAod == 1),1000,200)"/>
          <Function name="lyricFrameBoost">
            <FunctionCommand target="readNowUptime"/>
            <MultiCommand condition="((#inAod == 1) ** ((#nowUptime - #aodEnterAt) } 2000))">
              <FrameRateCommand rate="30"/>
              <FunctionCommand target="lyricAodFrameRest" delay="300" delayCondition="1"/>
            </MultiCommand>
          </Function>
          <Function name="lyricAodFrameRest">
            <FunctionCommand target="readNowUptime"/>
            <MultiCommand condition="((#inAod == 1) ** ((#nowUptime - #aodEnterAt) } 2000))">
              <FrameRateCommand rate="0"/>
            </MultiCommand>
          </Function>
          <Function name="lyricShift">
            <FunctionCommand target="lyricFrameBoost"/>
            <IfCommand ifCondition="((#inAod == 0) ** (#isAodState == 0))">
              <Consequent><VariableCommand name="lyricShiftAt" expression="#time" type="number"/></Consequent>
              <Alternate><FunctionCommand target="lyricAnimSnap"/></Alternate>
            </IfCommand>
          </Function>
          <Function name="lyricIntroEnd">
            <MultiCommand condition="((#inAod == 0) ** (#isAodState == 0))">
              <VariableCommand name="lyricHlAt" expression="#time" type="number"/>
            </MultiCommand>
          </Function>
        </Widget>
    """.trimIndent()

    private fun function(root: Element, name: String) = children(root, "Function").single { it.getAttribute("name") == name }

    private fun first(parent: Element, tag: String) = parent.getElementsByTagName(tag).item(0) as Element

    @Test fun aodAnimationPlaysTheLineAnimationsWhenTheFlagIsOn() {
        val root = parse(animationTemplate)
        assertTrue(NativeLyricTemplate.patchAodAnimation(root))
        val gate = "(((#inAod == 0) ** (#isAodState == 0)) || (#farside_aod_lyric_anim == 1))"
        assertEquals(gate, first(function(root, "lyricShift"), "IfCommand").getAttribute("ifCondition"))
        assertEquals(gate, first(function(root, "lyricIntroEnd"), "MultiCommand").getAttribute("condition"))
        // 息屏时进度和亮屏一样 200 ms 读一次。
        assertEquals(
            "ifelse(((#inAod == 1) ** (#farside_aod_lyric_anim == 0)),1000,200)",
            children(root, "Var").single { it.getAttribute("name") == "lyricProgressInterval" }.getAttribute("expression"),
        )
    }

    @Test fun aodAnimationKeepsTheFrameRateUntilTheAnimationEnds() {
        val root = parse(animationTemplate)
        NativeLyricTemplate.patchAodAnimation(root)
        val awake = "((#inAod == 1) ** ((#nowUptime - #aodEnterAt) } 2000))"
        // 原来的 300 ms 降帧率只在开关关着时执行。
        assertEquals(
            "($awake ** (#farside_aod_lyric_anim == 0))",
            first(function(root, "lyricAodFrameRest"), "MultiCommand").getAttribute("condition"),
        )
        val longRest = function(root, "farside_aod_lyric_frame_rest")
        assertEquals("($awake ** (#farside_aod_lyric_anim == 1))", first(longRest, "MultiCommand").getAttribute("condition"))
        assertEquals("0", first(longRest, "FrameRateCommand").getAttribute("rate"))
        val calls = function(root, "lyricFrameBoost").getElementsByTagName("FunctionCommand")
        val rest = (0 until calls.length).map { calls.item(it) as Element }
            .single { it.getAttribute("target") == "farside_aod_lyric_frame_rest" }
        assertEquals("1000", rest.getAttribute("delay"))
    }

    @Test fun aodAnimationSkipsTemplatesWithoutTheFrameBoost() {
        val root = parse("<Widget><Function name=\"lyricShift\"/></Widget>")
        assertFalse(NativeLyricTemplate.patchAodAnimation(root))
        assertEquals(1, children(root, "Function").size)
    }
}
