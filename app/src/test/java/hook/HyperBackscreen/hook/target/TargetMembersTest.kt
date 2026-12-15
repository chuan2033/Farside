package hook.HyperBackscreen.hook.target

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Field
import java.lang.reflect.Method

class TargetMembersTest {

    private class Single {
        @JvmField
        var only: String = ""

        fun unique(value: Int): Boolean = value > 0

        fun overloaded(value: String): Boolean = value.isNotEmpty()

        fun other(): String = "x"
    }

    private class Ambiguous {
        fun first(): Boolean = true

        fun second(): Boolean = false

        companion object {
            @JvmField
            var alpha: String = ""

            @JvmField
            var beta: String = ""
        }
    }

    @Test
    fun uniqueMethodMatchesBySignature() {
        val method: Method? = TargetMembers.uniqueMethod(Single::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        assertNotNull(method)
        assertEquals("unique", method!!.name)
    }

    @Test
    fun uniqueMethodIgnoresDifferentReturnType() {
        assertNull(TargetMembers.uniqueMethod(Single::class.java, String::class.java, Int::class.javaPrimitiveType))
    }

    @Test
    fun ambiguousSignatureYieldsNull() {
        assertNull(TargetMembers.uniqueMethod(Ambiguous::class.java, Boolean::class.javaPrimitiveType))
    }

    @Test
    fun uniqueNoArgMethodPicksTheOnlyMatch() {
        val method = TargetMembers.uniqueNoArgMethod(Single::class.java, String::class.java)
        assertNotNull(method)
        assertEquals("other", method!!.name)
    }

    @Test
    fun staticFieldByTypeRequiresUniqueness() {
        assertNull(TargetMembers.uniqueStaticFieldOfType(Ambiguous::class.java, String::class.java))
    }

    @Test
    fun instanceFieldByTypeFindsSingleMatch() {
        val field: Field? = TargetMembers.uniqueFieldOfType(Single::class.java, String::class.java)
        assertNotNull(field)
        assertEquals("only", field!!.name)
    }

    /** 与主题商店 11622 的设置项控制器同形：标题在父类，子类只有静态 key 常量和跳转目标。 */
    private open class BaseController(@JvmField val title: String) {
        @JvmField val icon: Int = 0
    }

    private class Target

    private class GuideController : BaseController("guide") {
        @JvmField val target: Target = Target()

        companion object {
            @JvmField val KEY: String = "user_guide"
        }
    }

    /** 旧版同形：子类自己保存标题。 */
    private class OwnTitleController : BaseController("base") {
        @JvmField val ownTitle: String = "own"
    }

    private class TwoTitlesController : BaseController("base") {
        @JvmField val first: String = "a"
        @JvmField val second: String = "b"
    }

    @Test
    fun hierarchyLookupFindsFieldMovedToSuperclass() {
        assertNull(TargetMembers.uniqueFieldOfType(GuideController::class.java, String::class.java))
        val title = TargetMembers.uniqueFieldOfTypeInHierarchy(GuideController::class.java, String::class.java)
        assertEquals("title", title!!.name)
        assertEquals(BaseController::class.java, title.declaringClass)
        val target = TargetMembers.uniqueFieldOfTypeInHierarchy(GuideController::class.java, Target::class.java)
        assertEquals("target", target!!.name)
    }

    @Test
    fun hierarchyLookupPrefersNearestClass() {
        val field = TargetMembers.uniqueFieldOfTypeInHierarchy(OwnTitleController::class.java, String::class.java)
        assertEquals("ownTitle", field!!.name)
    }

    @Test
    fun hierarchyLookupRejectsAmbiguousNearestClass() {
        assertNull(TargetMembers.uniqueFieldOfTypeInHierarchy(TwoTitlesController::class.java, String::class.java))
        assertNull(TargetMembers.uniqueFieldOfTypeInHierarchy(GuideController::class.java, Long::class.java))
    }
}
