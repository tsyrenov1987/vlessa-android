package app.vlessa.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueRefreshTest {
    @Test
    fun followsTheProvidersInterval() {
        assertEquals(CatalogueRefresh.DEFAULT_MS, CatalogueRefresh.everyMs(null))
        assertEquals(CatalogueRefresh.DEFAULT_MS, CatalogueRefresh.everyMs(""))
        assertEquals(CatalogueRefresh.DEFAULT_MS, CatalogueRefresh.everyMs("""{"title":"x"}"""))
        assertEquals(60 * 60_000L, CatalogueRefresh.everyMs("""{"update_hours":1}"""))
        assertEquals(6 * 60 * 60_000L, CatalogueRefresh.everyMs("""{"update_hours":6}"""))
        // A day is too long for a server that moved; never more often than half an hour either.
        assertEquals(CatalogueRefresh.MAX_MS, CatalogueRefresh.everyMs("""{"update_hours":24}"""))
        assertEquals(CatalogueRefresh.DEFAULT_MS, CatalogueRefresh.everyMs("""{"update_hours":0}"""))
    }

    @Test
    fun restrictedNetworkIsTriedSoon() {
        assertTrue(CatalogueRefresh.later("restricted network: try later"))
        assertFalse(CatalogueRefresh.later("catalogue: no paths"))
    }
}
