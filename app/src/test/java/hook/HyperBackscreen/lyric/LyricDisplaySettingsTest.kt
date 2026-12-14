package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LyricDisplaySettingsTest {
    @Test fun styleRoundTripsAndDefaultsMissingFields() {
        val style = LyricStyle(LyricSubtitleMode.PHONETIC, 115, LyricAlign.CENTER, LyricEmptyMode.HINT)
        assertEquals(style, LyricStyle.decode(LyricStyle.encode(style)))
        assertEquals(LyricStyle(), LyricStyle.decode("{}"))
        assertEquals("{}", LyricStyle.encode(LyricStyle()))
        assertEquals(LyricStyle(align = LyricAlign.CENTER), LyricStyle.decode("""{"align":"center"}"""))
    }

    @Test fun styleToleratesUnknownValuesAndClampsSize() {
        // 别的版本写的未知字段、未知取值：那一项用默认值，其它照常。
        assertEquals(
            LyricStyle(subtitle = LyricSubtitleMode.AUTO, align = LyricAlign.CENTER),
            LyricStyle.decode("""{"subtitle":"karaoke","align":"center","future":1}"""),
        )
        assertEquals(LyricStyle.MAX_SIZE, LyricStyle.decode("""{"sizePercent":400}""").sizePercent)
        assertEquals(LyricStyle.MIN_SIZE, LyricStyle.decode("""{"sizePercent":-5}""").sizePercent)
        assertEquals(105, LyricStyle.decode("""{"sizePercent":103}""").sizePercent)
    }

    @Test fun malformedStyleIsRejectedForBackupButReadsAsDefault() {
        assertNull(LyricStyle.decodeOrNull("not json"))
        assertNull(LyricStyle.decodeOrNull("[1,2]"))
        assertEquals(LyricStyle(), LyricStyle.decode("not json"))
        assertEquals(LyricStyle(), LyricStyle.decode(null))
    }

    @Test fun subtitlePicksByMode() {
        assertEquals("tr", LyricSubtitleMode.AUTO.pick("tr", "ph"))
        assertEquals("ph", LyricSubtitleMode.AUTO.pick(" ", "ph"))
        assertNull(LyricSubtitleMode.TRANSLATION.pick(null, "ph"))
        assertEquals("ph", LyricSubtitleMode.PHONETIC.pick("tr", "ph"))
        assertNull(LyricSubtitleMode.NONE.pick("tr", "ph"))
    }

    @Test fun appSettingsRoundTripAndNormalizeOffsets() {
        val apps = mapOf(
            "com.salt.music" to LyricAppSetting(LyricSourceMode.LYRICON, 330),
            "com.netease.cloudmusic" to LyricAppSetting(),
        )
        val decoded = LyricAppSettings.decode(LyricAppSettings.encode(apps))
        // 偏移按 50 毫秒取整；默认设置的 App 也保留（用户添加过）。
        assertEquals(LyricAppSetting(LyricSourceMode.LYRICON, 350), decoded["com.salt.music"])
        assertEquals(LyricAppSetting(), decoded["com.netease.cloudmusic"])
        assertEquals(
            LyricAppSetting.MAX_OFFSET_MS,
            LyricAppSettings.decode("""{"a":{"offsetMs":99999}}""")["a"]?.offsetMs,
        )
        assertEquals(emptyMap<String, LyricAppSetting>(), LyricAppSettings.decode("""{" ":{}}"""))
        assertNull(LyricAppSettings.decodeOrNull("""{"a":1}"""))
    }

    @Test fun pickerSelectionKeepsExistingSettings() {
        val current = mapOf(
            "keep" to LyricAppSetting(offsetMs = -200),
            "drop" to LyricAppSetting(LyricSourceMode.SUPER_LYRIC),
        )
        val next = LyricAppSettings.withPackages(current, listOf("keep", "new"))
        assertEquals(setOf("keep", "new"), next.keys)
        assertEquals(-200, next["keep"]?.offsetMs)
        assertEquals(LyricAppSetting(), next["new"])
        assertEquals(LyricAppSetting(), LyricAppSettings.of(next, "unknown"))
        assertEquals(LyricAppSetting(), LyricAppSettings.of(next, null))
    }

    @Test fun pickLineHonoursTheAppsSource() {
        val superLine = LyricLineUpdate(LyricSession("com.salt.music", "a"), "一句", source = LyricSourceKind.SUPER_LYRIC)
        val lyriconLine = LyricLineUpdate(LyricSession("com.salt.music", "b"), "一句", source = LyricSourceKind.LYRICON)
        val both = listOf(lyriconLine, superLine)
        assertSame(superLine, RearLyricPolicy.pickLine(both, "com.salt.music", null, LyricSourceMode.SUPER_LYRIC))
        assertSame(lyriconLine, RearLyricPolicy.pickLine(both, "com.salt.music", null, LyricSourceMode.LYRICON))
        // 指定的来源没有歌词：不拿另一家的顶替。
        assertNull(RearLyricPolicy.pickLine(listOf(superLine), "com.salt.music", null, LyricSourceMode.LYRICON))
    }
}
