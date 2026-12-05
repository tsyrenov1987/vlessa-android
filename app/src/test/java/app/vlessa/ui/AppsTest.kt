package app.vlessa.ui

import app.vlessa.vpn.AppRouting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsTest {
    private val apps = listOf(
        "org.telegram.messenger" to "Telegram",
        "ru.sberbankmobile" to "СберБанк",
        "com.google.android.youtube" to "YouTube",
        "ru.alfabank.mobile.android" to "Альфа-Банк",
        "com.android.chrome" to "chrome",
        "com.instagram.android" to "Instagram",
        "ru.ozon.app.android" to "Ozon",
        "org.example.notes" to "notes",
    )
    private fun match(query: String) = matchApps(apps, query, { it.first }, { it.second }).map { it.second }
    private fun sections(chosen: Set<String>, mode: String) =
        appSections(apps, chosen, mode, { it.first }, { it.second }).let { s ->
            listOf(s.chosen, s.suggested, s.rest).map { part -> part.map { it.second } }
        }

    @Test
    fun searchMatchesNameOrPackageIgnoringCaseAndKeepsTheOrder() {
        assertEquals(apps.map { it.second }, match("  "))
        assertEquals(listOf("СберБанк", "Альфа-Банк"), match("банк"))
        assertEquals(listOf("СберБанк"), match("SBERBANK"))
        assertEquals(emptyList<String>(), match("bank.x"))
    }

    @Test
    fun onlyTheseSuggestsBlockedFamiliesMetaFirstAndChosenOnTop() {
        assertEquals(
            listOf(
                listOf("notes"),
                listOf("Instagram", "Telegram", "YouTube", "chrome"),
                listOf("Ozon", "Альфа-Банк", "СберБанк"),
            ),
            sections(setOf("org.example.notes"), AppRouting.INCLUDE),
        )
    }

    @Test
    fun allButTheseSuggestsRussianAppsWithTheAlwaysDirectOnesLast() {
        assertEquals(
            listOf(
                emptyList(),
                listOf("Ozon", "Альфа-Банк", "СберБанк"),
                listOf("chrome", "Instagram", "notes", "Telegram", "YouTube"),
            ),
            sections(emptySet(), AppRouting.EXCLUDE),
        )
        assertTrue(alwaysDirect("ru.sberbankmobile", AppRouting.EXCLUDE))
        assertFalse(alwaysDirect("ru.sberbankmobile", AppRouting.INCLUDE))
        // 14.10.2026: Ozon joined the always-direct list (Russian apps report the IP they see).
        assertTrue(alwaysDirect("ru.ozon.app.android", AppRouting.EXCLUDE))
    }

    @Test
    fun allSuggestsNothingAndTelegramCoversItsBuilds() {
        assertNull(suggestionRank("org.telegram.messenger", AppRouting.ALL))
        assertTrue(isTelegram("org.telegram.messenger.web"))
        assertTrue(isTelegram("org.thunderdog.challegram"))
    }
}
