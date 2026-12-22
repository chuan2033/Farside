package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

public class BatteryDisplayBackupTest {
    private static final String[] COLOR_KEYS = {
            Constants.KEY_BATTERY_COLOR_IDLE,
            Constants.KEY_BATTERY_COLOR_CHARGING,
            Constants.KEY_BATTERY_COLOR_LOW,
            Constants.KEY_BATTERY_PERCENT_COLOR_IDLE,
            Constants.KEY_BATTERY_PERCENT_COLOR_CHARGING,
            Constants.KEY_BATTERY_PERCENT_COLOR_LOW,
    };

    @Test
    public void ringAndPercentColorsAcceptHexAndEmpty() {
        for (String key : COLOR_KEYS) {
            assertEquals(key, "", PrefRegistry.normalizeBackup(key, "  "));
            assertEquals(key, "#FFFFFFFF", PrefRegistry.normalizeBackup(key, " #FFFFFFFF "));
            assertEquals(key, "#1dcd3a", PrefRegistry.normalizeBackup(key, "#1dcd3a"));
        }
    }

    @Test
    public void ringAndPercentColorsRejectGarbage() {
        for (String key : COLOR_KEYS) {
            assertNull(key, PrefRegistry.normalizeBackup(key, "white"));
            assertNull(key, PrefRegistry.normalizeBackup(key, "#12345"));
        }
    }

    @Test
    public void percentShadowBackupAcceptsOnlyZeroOrOne() {
        assertEquals("1", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_PERCENT_SHADOW, " 1 "));
        assertEquals("0", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_PERCENT_SHADOW, "0"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_PERCENT_SHADOW, "true"));
    }

    @Test
    public void musicColorBackupAcceptsTheThreeChoices() {
        assertEquals("1", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR, "1"));
        assertEquals("0", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR, " 0 "));
        assertEquals("2", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR, "2"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR, "3"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR, "on"));
    }

    @Test
    public void musicColorChargingBackupAcceptsOnlyZeroOrOne() {
        assertEquals("1", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR_CHARGING, "1"));
        assertEquals("0", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR_CHARGING, "0"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_MUSIC_COLOR_CHARGING, "2"));
    }

    @Test
    public void ringAodBackupAcceptsOnlyZeroOrOne() {
        assertEquals("1", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_RING_AOD, "1"));
        assertEquals("0", PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_RING_AOD, " 0 "));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_BATTERY_RING_AOD, "off"));
    }
}
