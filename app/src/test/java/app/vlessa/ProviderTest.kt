package app.vlessa

import app.vlessa.ui.daysLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderTest {
    @Test fun readsTheCoreKeys() {
        val p = Provider.parse(
            """{"title":"Provider","upload":5,"download":10,"total":100,"expire":1700000000,
               "support_url":"https://s","renew_url":"https://r","invite_url":"https://example.org/join?ref=x",
               "info_text":"t","info_color":"red"}""",
        )!!
        assertEquals("Provider", p.title)
        assertEquals(15L, p.used)
        assertEquals(100L, p.total)
        assertEquals(1700000000L, p.expire)
        assertEquals("https://s", p.supportUrl)
        assertEquals("https://r", p.renewUrl)
        assertEquals("https://example.org/join?ref=x", p.inviteUrl)
        assertEquals("red", p.infoColor)
        assertNull(p.webUrl)
    }

    @Test fun readsTheAccountNumbers() {
        val p = Provider.parse(
            """{"code":"CODE-EXMPL-TEST0","invite_days":30,"month":{"used":11,"cap":300,"spent":true},
               "white":{"used":3,"cap":0}}""",
        )!!
        assertEquals("CODE-EXMPL-TEST0", p.code)
        assertEquals(30, p.inviteDays)
        assertEquals(11L, p.month!!.used)
        assertEquals(300L, p.month!!.cap)
        assertTrue(p.month!!.spent)
        assertEquals(0L, p.white!!.cap)
        assertFalse(p.white!!.spent)
        assertNull(Provider.parse("""{"title":"x"}""")!!.month)
    }

    @Test fun nothingOrGarbageIsNoProvider() {
        assertNull(Provider.parse(""))
        assertNull(Provider.parse("not json"))
    }

    @Test fun blankLinksAreAbsent() {
        val p = Provider.parse("""{"support_url":"","info_color":""}""")!!
        assertNull(p.supportUrl)
        assertEquals(0L, p.total)
    }

    @Test fun payLinkOnlyForRussia() {
        assertTrue(PayLink.allowed("ru", null))
        assertTrue(PayLink.allowed("us", "RU"))
        assertFalse(PayLink.allowed("us", "us"))
        assertFalse(PayLink.allowed(null, ""))
    }

    @Test fun daysLeftRoundsUpAndStopsAtZero() {
        assertEquals(0L, daysLeft(100, 100))
        assertEquals(0L, daysLeft(50, 100))
        assertEquals(1L, daysLeft(101, 100))
        assertEquals(1L, daysLeft(100 + 86_400, 100))
        assertEquals(2L, daysLeft(100 + 86_401, 100))
    }
}
