package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

public class RearRecordShellBackupTest {
    @Test
    public void backupAcceptsShellStyles() {
        assertEquals("full", PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_STYLE, " full "));
        assertEquals("half", PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_STYLE, "half"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_STYLE, "Half"));
    }

    @Test
    public void backupAcceptsColorCodesAndThisPhone() {
        assertEquals("", PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_COLOR, " "));
        assertEquals("LG", PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_COLOR, "LG"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_COLOR, "lg"));
        assertNull(PrefRegistry.normalizeBackup(Constants.KEY_REAR_RECORD_SHELL_COLOR, "../BK"));
    }
}
