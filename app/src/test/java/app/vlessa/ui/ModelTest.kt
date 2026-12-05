package app.vlessa.ui

import app.vlessa.core.PathState
import app.vlessa.core.Receipt
import app.vlessa.core.Status
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelTest {
    private fun receipt(
        end: String, wire: Long, fb: Long, sig: String = "", path: String = "p", at: Long = 0, explore: Boolean = false,
    ) = Receipt(at, path, end, wire, fb, 0, 0, 0, "a.example", explore, sig)

    private fun path(
        id: String, server: String = "198.51.100.7:443", leader: Boolean = false, tripped: String = "",
        receipts: Int = 3, served: Int = 2, blocked: Int = 1, exit: String = "",
    ) = PathState(id, "reality", server, leader, 0.5, receipts, 500, tripped, if (tripped.isEmpty()) 0 else 42_000, served, blocked,
        exit = exit)

    @Test
    fun endingsFollowTheBreakersVerdict() {
        assertEquals(Ending.DELIVERED, receipt("remote_fin", 40, 300).ending())
        assertEquals(Ending.CLOSED, receipt("local_close", 40, -1).ending())
        assertEquals(Ending.RESET, receipt("wire_reset", 40, 300, sig = "reset").ending())
        assertEquals(Ending.HANDSHAKE, receipt("timeout", -1, -1, sig = "handshake").ending())
        assertEquals(Ending.SILENCE, receipt("timeout", 40, -1, sig = "blackhole").ending())
        assertEquals(Ending.STALL, receipt("stall_abandon", 40, 300, sig = "throttle").ending())
        assertEquals(Ending.TIMEOUT, receipt("timeout", 40, 300, sig = "throttle").ending())
        // A flow that stalled but finished is throttling all the same.
        assertEquals(Ending.STALL, receipt("remote_fin", 40, 300, sig = "throttle").ending())
    }

    @Test
    fun deliveryShareCountsOnlyVerdicts() {
        assertEquals(0.75f, path("a", receipts = 9, served = 6, blocked = 2).servedShare()!!, 1e-6f)
        assertNull(path("b", receipts = 0, served = 0, blocked = 0).servedShare())
        assertNull(path("c", receipts = 4, served = 0, blocked = 0).servedShare())
    }

    @Test
    fun moodFollowsLeaderBreakerAndExploration() {
        val now = 100_000L
        val s = Status("a", 0, listOf(path("a", leader = true), path("b", tripped = "reset"), path("c"), path("d")),
            listOf(receipt("remote_fin", 40, 300, path = "c", at = now - 20_000, explore = true),
                receipt("remote_fin", 40, 300, path = "d", at = now - 90_000, explore = true)))
        assertEquals(Mood.LEADING, s.mood(s.paths[0], now))
        assertEquals(Mood.BENCHED, s.mood(s.paths[1], now))
        assertEquals(Mood.SCOUTING, s.mood(s.paths[2], now))
        assertEquals(Mood.RESERVE, s.mood(s.paths[3], now))
    }

    @Test
    fun addressIsNeverAName() {
        assertNull(path("198.51.100.7:443").label())
        assertNull(path("198.51.100.7:443#2").label())
        assertEquals("Amsterdam 1", path("Amsterdam 1").label())
    }

    @Test
    fun exitCountryNamesThePath() {
        val ru = Locale("ru")
        assertEquals("\uD83C\uDDF8\uD83C\uDDEA Швеция", path("Provider-rux8", exit = "SE").label(ru))
        assertEquals("\uD83C\uDDE9\uD83C\uDDEA Germany", path("198.51.100.7:443", exit = "DE").label(Locale.ENGLISH))
        assertEquals("Provider-CDN-1", path("Provider-CDN-1").label(ru))      // no exit said: the catalogue's label stays
        assertEquals("Provider-ru2", path("Provider-ru2", exit = "s").label(ru)) // not a country code: ignored
    }

    @Test
    fun explainsCatalogueErrorsWithoutTheirText() {
        assertEquals(CatalogueProblem.HTTP, catalogueProblem("catalogue: HTTP 404"))
        assertEquals(
            CatalogueProblem.HOST,
            catalogueProblem("Get \"https://example.invalid/c\": dial tcp: lookup example.invalid: no such host"),
        )
        assertEquals(CatalogueProblem.TIMEOUT, catalogueProblem("Get \"https://x/\": dial tcp 192.0.2.1:443: i/o timeout"))
        assertEquals(CatalogueProblem.TIMEOUT, catalogueProblem("Get \"https://x/\": net/http: TLS handshake timeout"))
        assertEquals(
            CatalogueProblem.TLS,
            catalogueProblem("Get \"https://x/\": tls: failed to verify certificate: x509: certificate signed by unknown authority"),
        )
        assertEquals(CatalogueProblem.NO_PATHS, catalogueProblem("catalogue: no supported paths"))
        assertEquals(CatalogueProblem.PATH, catalogueProblem("path a: bad port"))
        assertEquals(CatalogueProblem.FORMAT, catalogueProblem("catalogue: neither JSON, nor share links, nor base64"))
        assertEquals(CatalogueProblem.FORMAT, catalogueProblem("empty catalogue"))
        assertEquals(
            CatalogueProblem.CONNECT,
            catalogueProblem("Get \"https://x/\": dial tcp 192.0.2.1:443: connect: connection refused"),
        )
        assertNull(catalogueProblem("already running"))
        assertNull(catalogueProblem(""))
    }
}
