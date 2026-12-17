package hook.HyperBackscreen.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class RearNativeAppsTest {
    private static final int UNSET = RearCameraPolicy.REAR_POLICY_UNSET;
    private static final int ALLOWED = RearCameraPolicy.REAR_POLICY_ALLOWED;
    private static final int DENIED = RearCameraPolicy.REAR_POLICY_NOT_ALLOWED;

    private static RearNativeApps.Declared app(int policy) {
        return new RearNativeApps.Declared(policy, Collections.emptyMap());
    }

    private static RearNativeApps.Declared activities(int appPolicy, String name, int policy) {
        return new RearNativeApps.Declared(appPolicy, Collections.singletonMap(name, policy));
    }

    @Test
    public void appLevelDeclarationCoversEveryWindow() {
        RearNativeApps index = RearNativeApps.of(Collections.emptySet(),
                Collections.singletonMap("com.android.camera", app(ALLOWED)));
        assertTrue(index.isRearNative("com.android.camera", "com.android.camera.Camera"));
        assertTrue("不属于 Activity 的窗口", index.isRearNative("com.android.camera", null));
        assertFalse(index.isRearNative("com.example.video", "com.example.video.Main"));
        assertFalse(index.isRearNative(null, null));
    }

    @Test
    public void activityDeclarationOverridesApp() {
        RearNativeApps index = RearNativeApps.of(Collections.emptySet(), Collections.singletonMap(
                "com.example.mixed", activities(ALLOWED, "com.example.mixed.Settings", DENIED)));
        assertFalse(index.isRearNative("com.example.mixed", "com.example.mixed.Settings"));
        assertTrue(index.isRearNative("com.example.mixed", "com.example.mixed.Viewfinder"));

        RearNativeApps onlyActivity = RearNativeApps.of(Collections.emptySet(), Collections.singletonMap(
                "com.example.cover", activities(UNSET, "com.example.cover.Rear", ALLOWED)));
        assertTrue(onlyActivity.isRearNative("com.example.cover", "com.example.cover.Rear"));
        assertFalse(onlyActivity.isRearNative("com.example.cover", "com.example.cover.Main"));
        assertFalse(onlyActivity.isRearNative("com.example.cover", null));
    }

    @Test
    public void whitelistNeedsNoDeclaration() {
        RearNativeApps index = RearNativeApps.of(Set.of("com.miui.aod"), Collections.emptyMap());
        assertTrue(index.isRearNative("com.miui.aod", "com.miui.aod.Any"));
        assertEquals(1, index.whitelistCount());
        assertEquals(0, index.declaredCount());
    }

    @Test
    public void packageUpdatesReplaceAndRemoveEntries() {
        Map<String, RearNativeApps.Declared> declared = new HashMap<>();
        declared.put("com.android.camera", app(ALLOWED));
        declared.put("com.example.empty", app(UNSET));
        RearNativeApps index = RearNativeApps.of(Collections.emptySet(), declared);
        assertEquals("没有任何声明的条目不收", 1, index.declaredCount());

        RearNativeApps updated = index.withPackage("com.android.camera", app(DENIED));
        assertFalse(updated.isRearNative("com.android.camera", null));
        assertTrue("旧快照不变", index.isRearNative("com.android.camera", null));

        RearNativeApps installed = updated.withPackage("com.example.cover", app(ALLOWED));
        assertTrue(installed.isRearNative("com.example.cover", null));
        RearNativeApps removed = installed.withPackage("com.example.cover", null);
        assertFalse(removed.isRearNative("com.example.cover", null));
    }
}
