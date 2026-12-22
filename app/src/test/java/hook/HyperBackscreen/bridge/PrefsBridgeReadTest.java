package hook.HyperBackscreen.bridge;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

import static org.junit.Assert.*;

public class PrefsBridgeReadTest {
    private static final String KEY = "disable_long_press_edit";
    private static final String PACKAGES = "double_tap_wake_disabled_packages";
    private static final String PENDING = "__pending_ui__";

    @Test public void panelWritesOnlyQuickPanelToggles() {
        assertTrue(PrefsBridge.isPanelWritableKey(Constants.KEY_DISABLE_LONG_PRESS_EDIT));
        assertTrue(PrefsBridge.isPanelWritableKey(Constants.KEY_REMOVE_WALLPAPER_LIMIT));
        assertTrue(PrefsBridge.isPanelWritableKey(Constants.KEY_ENABLE_BATTERY_RING));
        assertTrue(PrefsBridge.isPanelWritableKey(Constants.KEY_REMOVE_APP_CARD_LIMIT));
        assertTrue(PrefsBridge.isPanelWritableKey(Constants.KEY_ENABLE_REAR_LYRIC));
        assertTrue(PrefsBridge.isPanelWritableKey(Constants.KEY_REAR_LYRIC_IN_AOD));
        assertFalse(PrefsBridge.isPanelWritableKey(Constants.KEY_ENABLE_18_PRO_FEATURES));
        assertFalse(PrefsBridge.isPanelWritableKey(Constants.KEY_KEEP_REAR_SCREEN_ON_IN_GAME));
        assertFalse(PrefsBridge.isPanelWritableKey(null));
    }

    @Test public void eighteenProDefaultsOnAndOfflineDisableSurvivesStaleRemote() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        String key = Constants.KEY_ENABLE_18_PRO_FEATURES;
        assertTrue(PrefsBridge.readForUi(local.prefs, null, key, PrefsBridge.DEFAULT_ENABLE_18_PRO_FEATURES));
        assertTrue(PrefsBridge.writeEnable18ProFeatures(local.prefs, null, false));
        remote.values.put(key, true);
        assertFalse(PrefsBridge.readForUi(local.prefs, remote.prefs, key, true));
        assertEquals(false, local.values.get(PENDING + key));
        assertEquals(true, remote.values.get(key));
    }

    @Test public void eighteenProRemoteCommitFailureKeepsPreviousConfiguration() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        String key = Constants.KEY_ENABLE_18_PRO_FEATURES;
        local.values.put(key, true);
        remote.values.put(key, true);
        remote.commitSucceeds = false;
        assertFalse(PrefsBridge.writeEnable18ProFeatures(local.prefs, remote.prefs, false));
        assertEquals(true, local.values.get(key));
        assertEquals(true, remote.values.get(key));
        assertFalse(local.values.containsKey(PENDING + key));
    }

    @Test public void eighteenProCommittedWriteClearsPendingAndPreservesIndependentSettings() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        String key = Constants.KEY_ENABLE_18_PRO_FEATURES;
        local.values.put(PENDING + key, true);
        local.values.put(Constants.KEY_ENABLE_APP_CARD, true);
        remote.values.put(Constants.KEY_ENABLE_APP_CARD, true);
        for (boolean enabled : new boolean[]{false, true}) {
            assertTrue(PrefsBridge.writeEnable18ProFeatures(local.prefs, remote.prefs, enabled));
            assertEquals(enabled, remote.values.get(key));
            assertEquals(enabled, local.values.get(key));
            assertFalse(local.values.containsKey(PENDING + key));
            assertEquals(true, local.values.get(Constants.KEY_ENABLE_APP_CARD));
            assertEquals(true, remote.values.get(Constants.KEY_ENABLE_APP_CARD));
        }
    }

    @Test public void eighteenProOfflineDiskFailureIsReported() {
        MemoryPrefs local = new MemoryPrefs();
        local.commitSucceeds = false;
        assertFalse(PrefsBridge.writeEnable18ProFeatures(local.prefs, null, false));
    }

    @Test public void pendingFalseSurvivesStaleRemoteAndRepeatedReads() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        local.values.put(KEY, false);
        local.values.put(PENDING + KEY, false);
        remote.values.put(KEY, true);
        for (int i = 0; i < 2; i++) {
            assertFalse(PrefsBridge.readForUi(local.prefs, remote.prefs, KEY, true));
            assertEquals(false, local.values.get(KEY));
            assertEquals(false, local.values.get(PENDING + KEY));
            assertEquals(true, remote.values.get(KEY));
        }
    }

    @Test public void pendingEmptyPackageListDoesNotRestoreOldSelection() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        local.values.put(PACKAGES, "");
        local.values.put(PENDING + PACKAGES, "");
        remote.values.put(PACKAGES, "old.package");
        assertEquals("", PrefsBridge.readStringForUi(local.prefs, remote.prefs, PACKAGES, ""));
        assertEquals("", local.values.get(PACKAGES));
        assertTrue(local.values.containsKey(PENDING + PACKAGES));
    }

    @Test public void pendingPickupSelectionUsesTheSameReadPolicy() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        String key = "pickup_island_selection";
        local.values.put(PENDING + key, "new-selection");
        remote.values.put(key, "old-selection");
        assertEquals("new-selection", PrefsBridge.readStringForUi(local.prefs, remote.prefs, key, ""));
    }

    @Test public void remoteValueBecomesAuthoritativeAfterPendingIsCleared() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        local.values.put(PENDING + KEY, true);
        remote.values.put(KEY, false);
        assertTrue(PrefsBridge.readForUi(local.prefs, remote.prefs, KEY, false));
        local.values.remove(PENDING + KEY);
        assertFalse(PrefsBridge.readForUi(local.prefs, remote.prefs, KEY, true));
        assertEquals(false, local.values.get(KEY));
    }

    @Test public void remoteReadsRefreshBothCacheTypes() {
        MemoryPrefs local = new MemoryPrefs();
        MemoryPrefs remote = new MemoryPrefs();
        remote.values.put(KEY, false);
        remote.values.put(PACKAGES, "remote.package");
        assertFalse(PrefsBridge.readForUi(local.prefs, remote.prefs, KEY, true));
        assertEquals("remote.package", PrefsBridge.readStringForUi(local.prefs, remote.prefs, PACKAGES, ""));
        assertEquals(remote.values, local.values);
    }

    @Test public void offlineReadsUseCacheAndDefaults() {
        MemoryPrefs local = new MemoryPrefs();
        assertTrue(PrefsBridge.readForUi(local.prefs, null, KEY, true));
        assertEquals("", PrefsBridge.readStringForUi(local.prefs, null, PACKAGES, ""));
        local.values.put(KEY, false);
        local.values.put(PACKAGES, "cached.package");
        assertFalse(PrefsBridge.readForUi(local.prefs, null, KEY, true));
        assertEquals("cached.package", PrefsBridge.readStringForUi(local.prefs, null, PACKAGES, ""));
    }

}
