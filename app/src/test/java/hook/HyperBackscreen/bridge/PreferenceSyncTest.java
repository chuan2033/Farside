package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import hook.HyperBackscreen.bridge.PrefRegistry.Spec;
import hook.HyperBackscreen.bridge.PrefRegistry.Sync;
import hook.HyperBackscreen.common.Constants;

public class PreferenceSyncTest {
    private static final String PENDING = PrefsBridge.PENDING_UI_PREFIX;
    private static final String PENDING_PANEL = PrefsBridge.PENDING_PANEL_PREFIX;

    private final MemoryPrefs local = new MemoryPrefs();
    private final MemoryPrefs remote = new MemoryPrefs();
    private final Set<String> failures = new HashSet<>();
    private int widgetNotifications;

    private void sync() {
        PreferenceSync.run(local.prefs, remote.prefs, () -> widgetNotifications++,
                (key, error) -> failures.add(key));
    }

    /** 与默认值不同的取值，类型与登记的一致。 */
    private static Object changed(Spec spec) {
        return spec.isBoolean() ? (Object) !((Boolean) spec.defaultValue) : spec.defaultValue + "changed";
    }

    @Test
    public void everySyncedKeySubmitsItsPendingValue() {
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync == Sync.LOCAL) continue;
            local.values.put(PENDING + spec.key, changed(spec));
            remote.values.put(spec.key, spec.defaultValue);
        }
        sync();
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync == Sync.LOCAL) continue;
            assertEquals(spec.key, changed(spec), remote.values.get(spec.key));
            assertEquals(spec.key, changed(spec), local.values.get(spec.key));
            assertFalse(spec.key, local.values.containsKey(PENDING + spec.key));
        }
        assertEquals(1, widgetNotifications);
    }

    @Test
    public void failedSubmissionKeepsThePendingValue() {
        String key = Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT;
        local.values.put(PENDING + key, "400");
        remote.values.put(key, "700");
        remote.commitSucceeds = false;
        sync();
        assertEquals("400", local.values.get(PENDING + key));
        assertFalse("远程旧值不能覆盖待同步值", local.values.containsKey(key));
        assertEquals("700", remote.values.get(key));
    }

    @Test
    public void failedWidgetSubmissionDoesNotNotifyTheHost() {
        local.values.put(PENDING + Constants.KEY_REAR_APP_WIDGETS, "a/b");
        remote.commitSucceeds = false;
        sync();
        assertEquals(0, widgetNotifications);
    }

    @Test
    public void panelPendingValueIsSubmittedAndTheAppPendingValueWins() {
        String key = Constants.KEY_ENABLE_REAR_LYRIC;
        local.values.put(PENDING_PANEL + key, true);
        sync();
        assertEquals(true, remote.values.get(key));
        assertFalse(local.values.containsKey(PENDING_PANEL + key));

        local.values.put(PENDING_PANEL + key, true);
        local.values.put(PENDING + key, false);
        sync();
        assertEquals(false, remote.values.get(key));
        assertEquals(false, local.values.get(key));
    }

    @Test
    public void remoteValueWinsThenLocalMigratesThenDefaultsAreWritten() {
        String fromRemote = Constants.KEY_BATTERY_RING_SCALE;
        String fromLocal = Constants.KEY_BATTERY_RING_STROKE;
        local.values.put(fromRemote, "90");
        remote.values.put(fromRemote, "110");
        local.values.put(fromLocal, "12");
        sync();
        assertEquals("110", local.values.get(fromRemote));
        assertEquals("12", remote.values.get(fromLocal));
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync != Sync.FILL_DEFAULT || spec.key.equals(fromRemote) || spec.key.equals(fromLocal)) continue;
            assertEquals(spec.key, spec.defaultValue, remote.values.get(spec.key));
            assertEquals(spec.key, spec.defaultValue, local.values.get(spec.key));
        }
    }

    @Test
    public void savedOnlyKeysNeverReceiveADefault() {
        sync();
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync != Sync.SAVED_ONLY) continue;
            assertFalse(spec.key, remote.values.containsKey(spec.key));
            assertFalse(spec.key, local.values.containsKey(spec.key));
        }
        local.values.put(Constants.KEY_REAR_DESKTOP_DENSITY, "240");
        sync();
        assertEquals("240", remote.values.get(Constants.KEY_REAR_DESKTOP_DENSITY));
    }

    @Test
    public void localKeysStayOutOfTheRemotePreferences() {
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync == Sync.LOCAL) local.values.put(spec.key, changed(spec));
        }
        sync();
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync != Sync.LOCAL) continue;
            assertFalse(spec.key, remote.values.containsKey(spec.key));
            assertEquals(spec.key, changed(spec), local.values.get(spec.key));
        }
    }

    @Test
    public void faceEnrollmentInheritsTheLegacySwitchUntilItIsWritten() {
        local.values.put(Constants.KEY_FIX_REAR_SCREEN_APPLY, true);
        sync();
        assertEquals(true, remote.values.get(Constants.KEY_FACE_ENROLLMENT_COMPAT));
        assertEquals(true, local.values.get(Constants.KEY_FACE_ENROLLMENT_COMPAT));

        remote.values.put(Constants.KEY_FACE_ENROLLMENT_COMPAT, false);
        sync();
        assertEquals(false, local.values.get(Constants.KEY_FACE_ENROLLMENT_COMPAT));
    }

    @Test
    public void installRequestIdIsSubmittedOnlyTogetherWithItsRequest() {
        String id = Constants.KEY_APP_CARD_INSTALL_REQUEST_ID;
        String request = Constants.KEY_APP_CARD_INSTALL_REQUEST;
        local.values.put(PENDING + id, "100");
        remote.values.put(id, "200");
        sync();
        assertEquals("早先请求留下的编号不能让宿主再插入一次卡片", "200", remote.values.get(id));
        assertFalse(local.values.containsKey(PENDING + id));

        local.values.put(PENDING + id, "300");
        local.values.put(PENDING + request, true);
        sync();
        assertEquals("300", remote.values.get(id));
        assertEquals(true, remote.values.get(request));
    }

    @Test
    public void aKeyWithAnUnexpectedStoredTypeDoesNotStopTheOthers() {
        remote.values.put(Constants.KEY_ENABLE_18_PRO_FEATURES, "not a boolean");
        local.values.put(PENDING + Constants.KEY_BATTERY_RING_STYLE, "twin");
        sync();
        assertEquals("twin", remote.values.get(Constants.KEY_BATTERY_RING_STYLE));
        assertTrue(local.values.containsKey(Constants.KEY_REAR_AVOID_CAMERA));
        assertEquals(Set.of(Constants.KEY_ENABLE_18_PRO_FEATURES), failures);
    }
}
