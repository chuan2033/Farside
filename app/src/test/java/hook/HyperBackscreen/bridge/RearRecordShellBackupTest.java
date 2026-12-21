package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

public class RearRecordShellBackupTest {
    @Test
    public void backupAcceptsShellStyles() {
        assertEquals("full", PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_STYLE, " full "));
        assertEquals("half", PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_STYLE, "half"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_STYLE, "Half"));
    }

    @Test
    public void backupAcceptsColorCodesAndThisPhone() {
        assertEquals("", PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_COLOR, " "));
        assertEquals("LG", PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_COLOR, "LG"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_COLOR, "lg"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_REAR_RECORD_SHELL_COLOR, "../BK"));
    }
}
