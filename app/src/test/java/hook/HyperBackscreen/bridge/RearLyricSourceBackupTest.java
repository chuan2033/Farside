package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

public class RearLyricSourceBackupTest {
    @Test
    public void backupAcceptsEachLyricSource() {
        for (String source : new String[]{"auto", "superlyric", "lyricon"}) {
            assertEquals(source,
                    PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_SOURCE, " " + source + " "));
        }
    }

    @Test
    public void backupRejectsUnknownLyricSource() {
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_SOURCE, "SuperLyric"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_SOURCE, ""));
    }

    @Test
    public void backupNormalizesLyricStyleAndAppSettings() {
        assertEquals("{\"align\":\"center\"}",
                PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_STYLE, "{\"align\":\"center\",\"x\":1}"));
        assertEquals("{\"com.salt.music\":{\"offsetMs\":350}}",
                PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_APPS, "{\"com.salt.music\":{\"offsetMs\":340}}"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_STYLE, "broken"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_LYRIC_APPS, "[]"));
    }
}
