package app.vlessa.vpn

import app.vlessa.vpn.AppRouting.ALL
import app.vlessa.vpn.AppRouting.ALWAYS_DIRECT
import app.vlessa.vpn.AppRouting.EXCLUDE
import app.vlessa.vpn.AppRouting.INCLUDE
import app.vlessa.vpn.AppRouting.Plan
import app.vlessa.vpn.AppRouting.plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRoutingTest {
    private val self = "app.vlessa"
    private val picks = setOf("org.telegram.messenger", "com.whatsapp")

    @Test
    fun allKeepsFarvaterAndTheBanksAroundAndIgnoresPicks() {
        assertEquals(Plan(emptyList(), listOf(self) + ALWAYS_DIRECT), plan(ALL, picks, self))
    }

    @Test
    fun allButTheseAddsThePicksToTheBanks() {
        assertEquals(Plan(emptyList(), listOf(self) + ALWAYS_DIRECT + picks.sorted()), plan(EXCLUDE, picks, self))
        // A bank picked by hand is listed once.
        assertEquals(Plan(emptyList(), listOf(self) + ALWAYS_DIRECT), plan(EXCLUDE, setOf("ru.sberbankmobile"), self))
    }

    @Test
    fun onlyTheseAllowsJustThePicksAndNeverFarvater() {
        assertEquals(Plan(picks.sorted(), emptyList()), plan(INCLUDE, picks + self, self))
    }

    @Test
    fun onlyTheseWithNothingChosenFallsBackToAll() {
        assertEquals(plan(ALL, emptySet(), self), plan(INCLUDE, emptySet(), self))
        assertEquals(plan(ALL, emptySet(), self), plan(INCLUDE, setOf(self), self))
    }

    @Test
    fun russianAppsThatReportTheIpStayOutOfTheTunnel() {
        val around = plan(ALL, emptySet(), self).disallowed
        listOf("ru.oneme.app", "ru.rostel", "com.wildberries.ru", "ru.ozon.app.android", "ru.megafon.mlk", "ru.yota.android")
            .forEach { assertTrue(it, it in around) }
        listOf("com.android.chrome", "com.yandex.browser").forEach { assertFalse(it, it in ALWAYS_DIRECT) }
    }
}
