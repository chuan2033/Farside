package hook.HyperBackscreen.hook.target

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainPanelWidgetIdTest {
    /** 宿主壁纸条目里的数据对象，toString 与宿主格式相同。 */
    private class Bean(val id: Int) {
        override fun toString() = "Widget{mId=$id, mType=0, mChangedFlag=1}"
    }

    private open class BaseEntry(id: Int) {
        @Suppress("unused") private val path: String = "/data/system/theme/rearScreen"
        @Suppress("unused") private val bean: Bean = Bean(id)
    }

    /** MAML 壁纸这类条目：自己的字段里没有数据对象，数据对象在基类里。 */
    private class MamlEntry(id: Int) : BaseEntry(id) {
        @Suppress("unused") private val listener: Any = Any()
    }

    private class OwnBeanEntry(id: Int) {
        @Suppress("unused") private val bean: Bean = Bean(id)
    }

    @Test fun readsIdFromOwnOrInheritedField() {
        assertEquals(-1172057792, MainPanelMembers.widgetId(MamlEntry(-1172057792)))
        assertEquals(7, MainPanelMembers.widgetId(MamlEntry(7)))
        assertEquals(3, MainPanelMembers.widgetId(BaseEntry(3)))
        assertEquals(42, MainPanelMembers.widgetId(OwnBeanEntry(42)))
    }

    @Test fun entriesWithoutBeanHaveNoId() {
        assertNull(MainPanelMembers.widgetId(Any()))
        assertNull(MainPanelMembers.widgetId(null))
    }
}
