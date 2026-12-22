package hook.HyperBackscreen.batteryring

import hook.HyperBackscreen.rearmusic.RearMusicAccent
import org.junit.Assert.*
import org.junit.Test

class BatteryRingColorsTest {
    private val idle = BatteryRingState(percent = 80, charging = false)
    private val charging = BatteryRingState(percent = 60, charging = true)
    private val low = BatteryRingState(percent = 10, charging = false)
    private val ringGreen = 0xFF1DCD3A.toInt()

    @Test fun parsesRgbAndArgbAndRejectsGarbage() {
        assertEquals(0xFFFFFFFF.toInt(), parseBatteryColor("#FFFFFF"))
        assertEquals(0x80123456.toInt(), parseBatteryColor(" #80123456 "))
        assertEquals(0xFF00FF00.toInt(), parseBatteryColor("00ff00"))
        assertNull(parseBatteryColor(""))
        assertNull(parseBatteryColor("#12345"))
        assertNull(parseBatteryColor("#GGGGGG"))
    }

    @Test fun formatRoundTripsThroughParse() {
        val argb = 0xCC336699.toInt()
        assertEquals("#CC336699", formatBatteryColor(argb))
        assertEquals(argb, parseBatteryColor(formatBatteryColor(argb)))
    }

    @Test fun unsetPercentColorFollowsRingInEveryState() {
        // 默认（升级上来的老用户）：数字三态都没设，必须和环同色，观感不变。
        val percent = BatteryColorOverrides()
        for (state in listOf(idle, charging, low)) {
            assertNull(percent.overrideFor(state))
            assertEquals(ringGreen, percent.resolve(state, ringGreen))
        }
    }

    @Test fun invalidPercentColorFallsBackToRing() {
        val percent = BatteryColorOverrides(idle = "nope", charging = "#12", low = "#XYZXYZ")
        for (state in listOf(idle, charging, low)) {
            assertEquals(ringGreen, percent.resolve(state, ringGreen))
        }
    }

    @Test fun percentOverrideAppliesOnlyToItsOwnState() {
        val percent = BatteryColorOverrides(charging = "#FFFFFFFF")
        assertEquals(0xFFFFFFFF.toInt(), percent.resolve(charging, ringGreen))
        assertEquals(ringGreen, percent.resolve(idle, ringGreen))
        assertEquals(ringGreen, percent.resolve(low, ringGreen))
    }

    @Test fun chargingWinsOverLowWhenPickingTheSlot() {
        val overrides = BatteryColorOverrides(idle = "#111111", charging = "#222222", low = "#333333")
        val chargingAndLow = BatteryRingState(percent = 5, charging = true)
        assertEquals(0xFF222222.toInt(), overrides.overrideFor(chargingAndLow))
        assertEquals(0xFF333333.toInt(), overrides.overrideFor(low))
        assertEquals(0xFF111111.toInt(), overrides.overrideFor(idle))
        // 阈值是用户可调的：同一个电量在更低阈值下就不算低电量。
        assertEquals(0xFF111111.toInt(), overrides.overrideFor(BatteryRingState(10, false, lowThreshold = 5)))
    }

    private val cover = 0xFF8844CC.toInt()

    private val green = RingColors.solid(ringGreen)
    private val solidCover = RingColors.solid(cover)
    /** 设备上一张深红封面取到的自带卡片配色。 */
    private val palette = RearMusicAccent.Palette(
        base = 0xFF650620.toInt(), main = 0xFFE36A7B.toInt(), second = 0xFFCBA575.toInt(), highlight = 0xFFFFB2B9.toInt(),
    )

    /** 没有用 Farside 音乐卡片时的颜色。 */
    private fun withoutCard(
        accent: RingColors?, musicColor: BatteryMusicColor, whileCharging: Boolean, state: BatteryRingState,
    ) = ringColors(ringGreen, card = null, accent, musicColor, whileCharging, state)

    @Test fun chargingFollowsCoverOnlyWhenAllowed() {
        assertEquals(green, withoutCard(solidCover, BatteryMusicColor.VIVID, whileCharging = false, state = charging))
        assertEquals(solidCover, withoutCard(solidCover, BatteryMusicColor.VIVID, whileCharging = true, state = charging))
        assertEquals(solidCover, withoutCard(solidCover, BatteryMusicColor.MIPALETTE, whileCharging = true, state = charging))
    }

    @Test fun lowBatteryAndOffKeepStateColor() {
        assertEquals(green, withoutCard(solidCover, BatteryMusicColor.VIVID, whileCharging = true, state = low))
        assertEquals(green, withoutCard(solidCover, BatteryMusicColor.OFF, whileCharging = true, state = idle))
        assertEquals(green, withoutCard(null, BatteryMusicColor.VIVID, whileCharging = true, state = charging))
        assertEquals(solidCover, withoutCard(solidCover, BatteryMusicColor.VIVID, whileCharging = false, state = idle))
    }

    @Test fun solidRingDerivesEveryColorFromTheLine() {
        assertEquals(RingColors(cover, cover, trackColorOf(cover), cover, chargeSweepColor(cover)), solidCover)
    }

    @Test fun cardPaletteColorsEveryPartOfTheRing() {
        val colors = RingColors.of(palette)
        assertEquals(palette.main, colors.start)
        assertEquals(palette.second, colors.end)
        assertEquals(palette.base, colors.track)
        assertEquals(palette.highlight, colors.text)
        assertEquals(chargeSweepColor(palette.highlight), colors.sweep)
    }

    @Test fun ringAlwaysMatchesTheFarsideMusicCard() {
        val card = RingColors.of(palette)
        for (mode in BatteryMusicColor.entries) {
            for (whileCharging in listOf(false, true)) {
                for (state in listOf(idle, charging)) {
                    // 播放中有封面颜色，暂停后没有：都和卡片同色。
                    for (accent in listOf(solidCover, null)) {
                        assertEquals(card, ringColors(ringGreen, card, accent, mode, whileCharging, state))
                    }
                }
                assertEquals(green, ringColors(ringGreen, card, solidCover, mode, whileCharging, low))
            }
        }
    }

    @Test fun ringUsesTheChosenColorWithTheStockMusicCard() {
        val previous = RingColors.solid(0xFF010203.toInt())
        val vividOnly = RearMusicAccent.Colors(vivid = cover)
        val both = vividOnly.copy(miPalette = palette)
        assertNull(ringAccent(null, BatteryMusicColor.VIVID, previous, miPaletteAvailable = true))
        assertEquals(solidCover, ringAccent(both, BatteryMusicColor.VIVID, previous, miPaletteAvailable = true))
        assertEquals(RingColors.of(palette), ringAccent(both, BatteryMusicColor.MIPALETTE, previous, miPaletteAvailable = true))
        assertEquals(previous, ringAccent(vividOnly, BatteryMusicColor.MIPALETTE, previous, miPaletteAvailable = true))
        assertEquals(solidCover, ringAccent(vividOnly, BatteryMusicColor.MIPALETTE, previous, miPaletteAvailable = false))
    }

    @Test fun aodDimsTheSameColorsItShowsAwake() {
        val awake = withoutCard(RingColors.of(palette), BatteryMusicColor.MIPALETTE, whileCharging = true, state = charging)
        val aod = awake.map { BatteryRingAod.blend(it, BatteryRingAod.dimmed(it), 1f) }
        awake.zip(aod) { before, after ->
            assertEquals(before and 0x00FFFFFF, after and 0x00FFFFFF)
            assertEquals(((before ushr 24) * BatteryRingAod.ALPHA_SCALE).toInt(), after ushr 24)
            after
        }
    }
}
