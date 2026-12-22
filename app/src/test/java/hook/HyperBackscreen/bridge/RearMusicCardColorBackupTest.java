package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

public class RearMusicCardColorBackupTest {
    @Test
    public void backupAcceptsOnlyKnownColors() {
        for (String color : new String[]{"cover", "mipalette"}) {
            assertEquals(color,
                    PrefRegistry.normalizeBackup(Constants.KEY_REAR_MUSIC_CARD_COLOR, " " + color + " "));
        }
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_REAR_MUSIC_CARD_COLOR, "true"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_REAR_MUSIC_CARD_COLOR, ""));
    }
}
