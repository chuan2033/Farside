package hook.HyperBackscreen.bridge

import hook.HyperBackscreen.common.Constants
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefRegistryTest {
    private val specs = PrefRegistry.SPECS

    @Test fun everyPreferenceKeyIsRegistered() {
        val declared = Constants::class.java.declaredFields
            .filter { it.name.startsWith("KEY_") && Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
        assertTrue(declared.isNotEmpty())
        assertEquals("Constants 里的偏好键不能重名", declared.size, declared.toSet().size)
        val registered = specs.map { it.key }.toSet()
        assertEquals(declared.toSet(), registered + PrefRegistry.APP_STATE_KEYS)
        assertTrue(registered.intersect(PrefRegistry.APP_STATE_KEYS).isEmpty())
    }

    @Test fun everyBackedUpStringRestoresItsDefault() {
        for (spec in specs.filter { !it.isBoolean }) {
            if (spec.backedUp) {
                assertNotNull("${spec.key} 进备份就要有取值校验", spec.normalizer)
                assertEquals(spec.key, spec.defaultValue, PrefRegistry.normalizeBackup(spec.key, spec.defaultValue as String))
            } else {
                assertNull(spec.key, PrefRegistry.normalizeBackup(spec.key, spec.defaultValue as String))
            }
        }
    }

    @Test fun onlyRequestsAndTheLegacyOffsetStayOutOfTheBackup() {
        assertEquals(
            setOf(
                Constants.KEY_APP_CARD_INSTALL_REQUEST,
                Constants.KEY_APP_CARD_INSTALL_REQUEST_ID,
                Constants.KEY_BATTERY_PERCENT_OFFSET_X,
            ),
            specs.filter { !it.backedUp }.map { it.key }.toSet(),
        )
    }

    @Test fun everyObservedKeyChangesTheSnapshot() {
        val before = ModulePreferencesSnapshot.read(MemoryPrefs().prefs)
        for (spec in specs) {
            val cache = MemoryPrefs()
            // 系统设置入口在读取时会规范化，要给一个合法的非默认值。
            cache.values[spec.key] = when {
                spec.key == Constants.KEY_SETTINGS_ENTRY -> "top"
                spec.isBoolean -> !(spec.defaultValue as Boolean)
                else -> "${spec.defaultValue}changed"
            }
            val after = ModulePreferencesSnapshot.read(cache.prefs)
            if (spec.observed) assertNotEquals(spec.key, before, after) else assertEquals(spec.key, before, after)
        }
    }

    @Test fun localKeysAreNeitherObservedNorPanelWritable() {
        for (spec in specs.filter { it.sync == PrefRegistry.Sync.LOCAL }) {
            assertFalse(spec.key, spec.observed)
            assertFalse(spec.key, spec.panelWritable)
        }
        assertTrue(specs.filter { it.panelWritable }.all { it.isBoolean })
    }

    @Test fun diagnosticReportCoversEverySyncedKeyWithoutLeakingAppUsage() {
        val recent = "com.example.secret/.Main"
        val report = PreferenceSyncReport.build(
            mapOf(Constants.KEY_REAR_DESKTOP_RECENTS to recent),
            mapOf(Constants.KEY_REAR_DESKTOP_RECENTS to recent),
        )
        for (spec in specs) {
            assertEquals(spec.key, spec.sync != PrefRegistry.Sync.LOCAL, report.contains("\n[${spec.key}]\n"))
        }
        assertFalse(report.contains("com.example.secret"))
        assertTrue(report.contains("local=<${recent.length} chars>"))
    }

    @Test fun backupBooleansAcceptOnlyKnownSpellings() {
        assertEquals(true, PreferenceBackup.parseBoolean(" TRUE "))
        assertEquals(true, PreferenceBackup.parseBoolean("1"))
        assertEquals(false, PreferenceBackup.parseBoolean("false"))
        assertEquals(false, PreferenceBackup.parseBoolean("0"))
        assertNull(PreferenceBackup.parseBoolean("yes"))
        assertNull(PreferenceBackup.parseBoolean(null))
    }
}
