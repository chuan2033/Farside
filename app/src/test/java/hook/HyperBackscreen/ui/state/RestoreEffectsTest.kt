package hook.HyperBackscreen.ui.state

import hook.HyperBackscreen.bridge.ModulePreferencesSnapshot
import hook.HyperBackscreen.common.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreEffectsTest {
    private val base = ModulePreferencesSnapshot(
        disableLongPress = false,
        removeWallpaperLimit = false,
        enableAppCard = false,
        removeAppCardLimit = false,
        fixRearScreenApply = false,
        disableRearScreenCover = false,
        themeSettingsShortcut = false,
        disableDoubleTapWake = false,
        doubleTapWakeDisabledPackages = "",
        enable18ProFeatures = false,
    )

    @Test
    fun nothingHappensWhenNothingChanged() {
        assertEquals(
            RestoreEffects(false, emptyMap(), false, false, emptyMap(), emptyMap(), false, emptySet()),
            RestoreEffects.of(base, base.copy())
        )
    }

    @Test
    fun lyricChangesAreSentToTheHostWithoutRestartingIt() {
        val effects = RestoreEffects.of(
            base, base.copy(enableRearLyric = !base.enableRearLyric, rearLyricSource = "lyricon")
        )

        assertEquals(mapOf(Constants.KEY_ENABLE_REAR_LYRIC to !base.enableRearLyric), effects.lyricSwitches)
        assertEquals(mapOf(Constants.KEY_REAR_LYRIC_SOURCE to "lyricon"), effects.lyricValues)
        assertTrue(effects.restartScopes.isEmpty())
    }

    @Test
    fun batteryRingAndLongPressCarryTheRestoredValues() {
        val effects = RestoreEffects.of(
            base.copy(disableLongPress = true), base.copy(enableBatteryRing = true)
        )

        assertEquals(
            mapOf(Constants.KEY_ENABLE_BATTERY_RING to true, Constants.KEY_DISABLE_LONG_PRESS_EDIT to false),
            effects.batteryRingSwitches
        )
    }

    @Test
    fun eachScopeIsRestartedOnce() {
        val effects = RestoreEffects.of(
            base,
            base.copy(enable18ProFeatures = true, fixRearScreenApply = true, settingsEntry = "top")
        )

        assertEquals(
            setOf(
                Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE,
                Constants.PERSONAL_ASSISTANT_PACKAGE, Constants.SETTINGS_PACKAGE
            ),
            effects.restartScopes
        )
    }

    @Test
    fun appCardIsInstalledOnlyWhenRestoredFromOffToOn() {
        val on = base.copy(enableAppCard = true)

        assertTrue(RestoreEffects.of(base, on).installAppCard)
        assertFalse(RestoreEffects.of(on, base).installAppCard)
        assertFalse(RestoreEffects.of(on, on).installAppCard)
        assertEquals(setOf(Constants.TARGET_PACKAGE), RestoreEffects.of(on, base).restartScopes)
    }

    @Test
    fun valuesReadLiveBySystemServerNeedNoRestart() {
        val effects = RestoreEffects.of(
            base,
            base.copy(doubleTapSleepDisabledPackages = "a.b", keepRearScreenOnInGame = !base.keepRearScreenOnInGame)
        )

        assertTrue(effects.restartScopes.isEmpty())
    }
}
