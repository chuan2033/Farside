package hook.HyperBackscreen.rearmusic

import hook.HyperBackscreen.bridge.PrefsBridge
import org.junit.Assert.assertEquals
import org.junit.Test

class RearMusicCardColorTest {
    @Test fun readsBackItsOwnValuesAndFallsBackToTheCoverMainColor() {
        RearMusicCardColor.entries.forEach { assertEquals(it, RearMusicCardColor.fromPref(it.prefValue)) }
        assertEquals(RearMusicCardColor.COVER, RearMusicCardColor.fromPref(null))
        assertEquals(RearMusicCardColor.COVER, RearMusicCardColor.fromPref("vivid"))
        assertEquals(RearMusicCardColor.COVER.prefValue, PrefsBridge.DEFAULT_REAR_MUSIC_CARD_COLOR)
    }

    /** 设置页的下拉选项按这个顺序排。 */
    @Test fun orderMatchesTheSettingsPage() {
        assertEquals(listOf(RearMusicCardColor.COVER, RearMusicCardColor.MIPALETTE), RearMusicCardColor.entries)
    }
}
