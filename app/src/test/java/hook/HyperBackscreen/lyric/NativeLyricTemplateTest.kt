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
}
