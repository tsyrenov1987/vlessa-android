package app.vlessa

import app.vlessa.core.Proof
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReachTest {
    private fun proof(ok: Boolean = false, error: String = "", ms: Long = 120, rail: String = "reality") =
        Proof(ok, 0, ms, 0, "p1", rail, error)

    @Test fun aPageThatCameIsAnAnswer() {
        val r = Reach.judge(emptySet(), proof(ok = true))
        assertEquals(Reach.Verdict.ANSWERS, r.verdict)
        assertEquals(120L, r.ms)
        assertEquals("reality", r.rail)
    }

    @Test fun anApiAskingForAKeyIsAnAnswer() {
        assertEquals(Reach.Verdict.ANSWERS, Reach.judge(setOf(401), proof(error = "HTTP 401")).verdict)
        assertEquals(Reach.Verdict.CODE, Reach.judge(emptySet(), proof(error = "HTTP 401")).verdict)
    }

    @Test fun aCountryRefusalIsNotAnAnswer() {
        val r = Reach.judge(setOf(401), proof(error = "HTTP 403"))
        assertEquals(Reach.Verdict.REFUSED, r.verdict)
        assertEquals(403, r.code)
        assertEquals(Reach.Verdict.REFUSED, Reach.judge(emptySet(), proof(error = "HTTP 451")).verdict)
    }

    @Test fun otherCodesAreShownAsCodes() {
        val r = Reach.judge(emptySet(), proof(error = "HTTP 503"))
        assertEquals(Reach.Verdict.CODE, r.verdict)
        assertEquals(503, r.code)
    }

    @Test fun silenceAndACoreThatIsOffAreToldApart() {
        assertEquals(Reach.Verdict.SILENT, Reach.judge(emptySet(), proof(error = "context deadline exceeded")).verdict)
        assertEquals(Reach.Verdict.OFF, Reach.judge(emptySet(), proof(error = "not running")).verdict)
    }

    @Test fun everyServiceIsAskedOverHttps() {
        Reach.services.forEach { assertEquals(it.url, Reach.address(it.url)) }
        assertEquals(Reach.services.size, Reach.services.map { it.id }.toSet().size)
    }

    @Test fun aTypedAddressBecomesHttps() {
        assertEquals("https://example.com", Reach.address("  example.com "))
        assertEquals("https://example.com/a?b=1", Reach.address("http://example.com/a?b=1"))
        assertEquals("https://Example.com", Reach.address("https://Example.com"))
    }

    @Test fun whatIsNotASiteIsRefused() {
        assertNull(Reach.address(""))
        assertNull(Reach.address("привет мир"))
        assertNull(Reach.address("localhost"))
        assertNull(Reach.address("ftp://example.com"))
        assertNull(Reach.address("example."))
    }
}
