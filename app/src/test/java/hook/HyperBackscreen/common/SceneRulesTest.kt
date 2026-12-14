package hook.HyperBackscreen.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneRulesTest {
    private fun rule(
        id: String,
        conditions: SceneConditions = SceneConditions(charging = true),
        actions: SceneActions = SceneActions(batteryRing = false),
        enabled: Boolean = true,
    ) = SceneRule(id, enabled, conditions, actions)

    @Test fun timeWindowCrossesMidnightAndEqualMeansAllDay() {
        val night = SceneTimeWindow(23 * 60, 7 * 60)
        assertTrue(night.contains(23 * 60))
        assertTrue(night.contains(3 * 60))
        assertFalse("结束时刻不算在内", night.contains(7 * 60))
        assertFalse(night.contains(12 * 60))
        val day = SceneTimeWindow(9 * 60, 18 * 60)
        assertTrue(day.contains(9 * 60))
        assertFalse(day.contains(18 * 60))
        assertTrue(SceneTimeWindow(600, 600).contains(0))
    }

    @Test fun everyConditionMustHold() {
        val r = rule("a", SceneConditions(time = SceneTimeWindow(22 * 60, 6 * 60), charging = true, musicPlaying = true))
        assertTrue(SceneRules.matches(r, SceneState(23 * 60, charging = true, musicPlaying = true)))
        assertFalse(SceneRules.matches(r, SceneState(23 * 60, charging = true, musicPlaying = false)))
        assertFalse(SceneRules.matches(r, SceneState(12 * 60, charging = true, musicPlaying = true)))
        assertFalse("没有读取时间", SceneRules.matches(r, SceneState(null, charging = true, musicPlaying = true)))
    }

    @Test fun incompleteOrDisabledRulesNeverMatch() {
        val state = SceneState(charging = true, audioDevice = true, musicPlaying = true)
        assertFalse("没有条件", SceneRules.matches(rule("a", conditions = SceneConditions()), state))
        assertFalse("没有动作", SceneRules.matches(rule("b", actions = SceneActions()), state))
        assertFalse("已停用", SceneRules.matches(rule("c", enabled = false), state))
        assertEquals(SceneSignals.NONE, SceneRules.signals(listOf(rule("c", enabled = false))))
    }

    @Test fun higherRuleWinsPerActionAndOthersFillTheRest() {
        val rules = listOf(
            rule("top", SceneConditions(charging = true), SceneActions(screenOffTimeoutMs = Int.MAX_VALUE.toLong())),
            rule("music", SceneConditions(musicPlaying = true),
                SceneActions(screenOffTimeoutMs = 60_000L, musicCard = true, wallpaperId = 7)),
            rule("off", SceneConditions(audioDevice = true), SceneActions(musicCard = false)),
        )
        val all = SceneRules.resolve(rules, SceneState(charging = true, audioDevice = true, musicPlaying = true))
        assertEquals(Int.MAX_VALUE.toLong(), all.screenOffTimeoutMs)
        assertEquals(true, all.musicCard)
        assertEquals(7, all.wallpaperId)
        assertNull(all.batteryRing)
        assertEquals(listOf("top", "music", "off"), all.activeRuleIds)

        val headphonesOnly = SceneRules.resolve(rules, SceneState(audioDevice = true))
        assertEquals(false, headphonesOnly.musicCard)
        assertNull(headphonesOnly.screenOffTimeoutMs)
        assertEquals(SceneOverrides.NONE, SceneRules.resolve(rules, SceneState()))
    }

    @Test fun signalsCoverOnlyUsableRules() {
        val rules = listOf(
            rule("a", SceneConditions(time = SceneTimeWindow(), musicPlaying = true)),
            rule("b", SceneConditions(audioDevice = true), enabled = false),
        )
        assertEquals(SceneSignals(time = true, musicPlaying = true), SceneRules.signals(rules))
    }

    @Test fun codecNormalizesAndRejectsBrokenJson() {
        val rules = listOf(
            rule("a", SceneConditions(time = SceneTimeWindow(-5, 5000)), SceneActions(screenOffTimeoutMs = 12_345L)),
            rule("a"),
            rule(""),
        )
        val decoded = SceneRules.decode(SceneRules.encode(rules))
        assertEquals("重复与空 id 去掉", listOf("a"), decoded.map { it.id })
        assertEquals(SceneTimeWindow(0, 1439), decoded.single().conditions.time)
        assertNull("不在档位里的息屏时间去掉", decoded.single().actions.screenOffTimeoutMs)

        assertEquals(emptyList<SceneRule>(), SceneRules.decode("[]"))
        assertEquals(emptyList<SceneRule>(), SceneRules.decodeOrNull(""))
        assertNull(SceneRules.decodeOrNull("{not json"))
        assertEquals(emptyList<SceneRule>(), SceneRules.decode("{not json"))
        val unknown = SceneRules.decode("""[{"id":"x","future":1,"conditions":{"charging":true},"actions":{"musicCard":true}}]""")
        assertEquals(true, unknown.single().actions.musicCard)

        val many = (1..30).map { rule("r$it") }
        assertEquals(SceneRules.MAX_RULES, SceneRules.decode(SceneRules.encode(many)).size)
    }

    @Test fun timeoutOptionsAreTheOverridingLevels() {
        assertFalse("不含跟随系统", 0L in SceneRules.SCREEN_OFF_TIMEOUT_OPTIONS)
        assertTrue(Int.MAX_VALUE.toLong() in SceneRules.SCREEN_OFF_TIMEOUT_OPTIONS)
        assertTrue(60_000L in SceneRules.SCREEN_OFF_TIMEOUT_OPTIONS)
    }
}

class SceneWallpaperPolicyTest {
    private val all: (Int) -> Boolean = { true }
    private fun step(desired: Int?, current: Int?, saved: Int?, applied: Int?, available: (Int) -> Boolean = all) =
        SceneWallpaperPolicy.step(desired, current, saved, applied, available)

    @Test fun enteringRemembersOriginalAndSwitches() {
        assertEquals(SceneWallpaperPolicy.Step(5, 1, 5), step(desired = 5, current = 1, saved = null, applied = null))
    }

    @Test fun waitingForSwitchKeepsTheRecord() {
        // 已切到场景壁纸：不再动作。
        assertEquals(SceneWallpaperPolicy.Step(null, 1, 5), step(desired = 5, current = 5, saved = 1, applied = 5))
    }

    @Test fun leavingRestoresOriginal() {
        assertEquals(SceneWallpaperPolicy.Step(1, null, null), step(desired = null, current = 5, saved = 1, applied = 5))
    }

    @Test fun userChangeDuringSceneStopsReplacingAndRestoring() {
        val changed = step(desired = 5, current = 3, saved = 1, applied = 5)
        assertEquals(SceneWallpaperPolicy.Step(null, 1, null), changed)
        assertEquals("之后仍不替换", SceneWallpaperPolicy.Step(null, 1, null),
            step(desired = 5, current = 3, saved = changed.saved, applied = changed.applied))
        assertEquals("离开时不恢复", SceneWallpaperPolicy.Step(null, null, null),
            step(desired = null, current = 3, saved = 1, applied = null))
    }

    @Test fun switchingBetweenScenesKeepsTheOriginal() {
        assertEquals(SceneWallpaperPolicy.Step(8, 1, 8), step(desired = 8, current = 5, saved = 1, applied = 5))
    }

    @Test fun alreadyOnTheSceneWallpaperNeedsNoRestore() {
        val entered = step(desired = 5, current = 5, saved = null, applied = null)
        assertEquals(SceneWallpaperPolicy.Step(null, 5, 5), entered)
        assertEquals(SceneWallpaperPolicy.Step(null, null, null),
            step(desired = null, current = 5, saved = entered.saved, applied = entered.applied))
    }

    @Test fun missingWallpapersAreSkipped() {
        val none: (Int) -> Boolean = { false }
        assertEquals(SceneWallpaperPolicy.Step(null, null, null),
            step(desired = 5, current = 1, saved = null, applied = null, available = none))
        assertEquals("原壁纸已删除时不恢复", SceneWallpaperPolicy.Step(null, null, null),
            step(desired = null, current = 5, saved = 1, applied = 5, available = none))
        assertEquals("读不到当前壁纸时不动", SceneWallpaperPolicy.Step(null, 1, 5),
            step(desired = null, current = null, saved = 1, applied = 5))
    }
}
