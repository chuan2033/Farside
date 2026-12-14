package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricSourceModeTest {
    @Test fun autoAllowsBothSources() {
        assertTrue(LyricSourceMode.AUTO.allows(LyricSourceKind.SUPER_LYRIC))
        assertTrue(LyricSourceMode.AUTO.allows(LyricSourceKind.LYRICON))
    }

    @Test fun singleModeAllowsOnlyItsSource() {
        assertTrue(LyricSourceMode.SUPER_LYRIC.allows(LyricSourceKind.SUPER_LYRIC))
        assertFalse(LyricSourceMode.SUPER_LYRIC.allows(LyricSourceKind.LYRICON))
        assertTrue(LyricSourceMode.LYRICON.allows(LyricSourceKind.LYRICON))
        assertFalse(LyricSourceMode.LYRICON.allows(LyricSourceKind.SUPER_LYRIC))
    }

    @Test fun prefValuesRoundTripAndUnknownFallsBackToAuto() {
        LyricSourceMode.entries.forEach { assertEquals(it, LyricSourceMode.fromPref(it.prefValue)) }
        assertEquals(LyricSourceMode.AUTO, LyricSourceMode.fromPref(null))
        assertEquals(LyricSourceMode.AUTO, LyricSourceMode.fromPref("SuperLyric"))
    }

    /** 设置页下拉框按 ordinal 对应「自动、SuperLyric、词幕」三项。 */
    @Test fun dropdownOrderMatchesEntries() {
        assertEquals(
            listOf(LyricSourceMode.AUTO, LyricSourceMode.SUPER_LYRIC, LyricSourceMode.LYRICON),
            LyricSourceMode.entries,
        )
    }

    @Test fun prefValuesMatchSourceStateNames() {
        assertEquals(LyricSourceKind.SUPER_LYRIC.stateName, LyricSourceMode.SUPER_LYRIC.prefValue)
        assertEquals(LyricSourceKind.LYRICON.stateName, LyricSourceMode.LYRICON.prefValue)
    }
}
