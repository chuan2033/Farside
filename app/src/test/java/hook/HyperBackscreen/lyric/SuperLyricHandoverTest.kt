package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SuperLyricHandoverTest {
    private val current = mapOf("activity" to "am", "package" to "pm")

    @Test fun addsMissingServicesAndKeepsExistingOnes() {
        val merged = SuperLyricHandover.mergeServices(
            current,
            mapOf(SuperLyricServices.V4 to "v4", SuperLyricServices.LEGACY to "legacy"),
        )
        assertEquals(current + mapOf(SuperLyricServices.V4 to "v4", SuperLyricServices.LEGACY to "legacy"), merged)
    }

    @Test fun skipsNullBindersAndNeverOverwrites() {
        val withV4 = current + (SuperLyricServices.V4 to "old")
        val merged = SuperLyricHandover.mergeServices(
            withV4,
            mapOf(SuperLyricServices.V4 to "new", SuperLyricServices.LEGACY to null),
        )
        assertNull(merged)
        assertEquals(
            withV4 + (SuperLyricServices.LEGACY to "legacy"),
            SuperLyricHandover.mergeServices(withV4, mapOf(SuperLyricServices.V4 to "new", SuperLyricServices.LEGACY to "legacy")),
        )
    }

    @Test fun nothingToAddReturnsNull() {
        assertNull(SuperLyricHandover.mergeServices(current, emptyMap<String, String?>()))
        assertNull(SuperLyricHandover.mergeServices(current, mapOf(SuperLyricServices.V4 to null)))
    }
}
