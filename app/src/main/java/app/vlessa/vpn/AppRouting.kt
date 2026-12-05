package app.vlessa.vpn

/**
 * Which apps use the tunnel. Android fixes the list when the tunnel comes up and refuses to mix
 * allowed apps with disallowed ones, so a plan is one or the other.
 */
object AppRouting {
    /** Every app uses the tunnel, except [ALWAYS_DIRECT]. */
    const val ALL = "all"
    /** The chosen apps go around the tunnel, as do [ALWAYS_DIRECT]. */
    const val EXCLUDE = "exclude"
    /** Only the chosen apps use the tunnel; everything else, banks included, goes direct. */
    const val INCLUDE = "include"

    /**
     * Apps kept off the tunnel in every mode: they notice a VPN (Госуслуги, Яндекс Про) or break
     * under a foreign address (banks, Mir Pay, RuStore updates). Missing ones are skipped.
     */
    val ALWAYS_DIRECT = listOf(
        "ru.rostel",                              // Госуслуги
        "ru.yandex.taximeter",                    // Яндекс Про
        "ru.vk.store",                            // RuStore
        "ru.sberbankmobile",                      // Сбербанк Онлайн
        "ru.vtb24.mobilebank",                    // ВТБ Онлайн
        "com.idamob.tinkoff.android",             // Т-Банк
        "ru.alfabank.mobile.android",             // Альфа-Банк
        "ru.gazprombank.android.mobilebank.app",  // Газпромбанк
        "ru.nspk.mirpay",                         // Mir Pay
        // 14.10.2026: by the Ministry's guide (Apr 2026) Russian apps match the client IP against RU ranges and
        // report VPN addresses to the regulator; MAX asks foreign ifconfig.me/ipify/amazonaws for it. Through
        // the tunnel they would see the node's exit. Names checked against RuStore/Google Play. No browsers here.
        "ru.oneme.app",                           // MAX
        "ru.letobank.Prometheus",                 // Почта Банк
        "ru.rshb.dbo",                            // Россельхозбанк
        "ru.sovcomcard.halva.v1",                 // Халва – Совкомбанк
        "logo.com.mbanking",                      // ПСБ
        "ru.raiffeisennews",                      // Райффайзен
        "ru.ozon.fintech.finance",                // Ozon Банк
        "ru.yoo.money",                           // ЮMoney
        "com.yandex.bank",                        // Яндекс Пэй
        "com.gnivts.selfemployed",                // Мой налог
        "ru.ozon.app.android",                    // Ozon
        "com.wildberries.ru",                     // Wildberries
        "com.avito.android",                      // Авито
        "ru.yandex.taxi",                         // Яндекс Go
        "ru.beru.android",                        // Яндекс Маркет
        "com.vkontakte.android",                  // ВКонтакте
        "ru.mail.mailapp",                        // Почта Mail
        "ru.mts.mymts",                           // Мой МТС
        "ru.megafon.mlk",                         // МегаФон
        "ru.beeline.services",                    // Мой Билайн
        "ru.tele2.mytele2",                       // Мой Т2
        "ru.yota.android",                        // Yota (10.11.2026, RuStore; ООО «Скартел»)
    )

    /** The mode the tunnel actually runs: a mode with no apps chosen is «all» ([plan] treats it so). */
    fun effective(mode: String, picks: Set<String>): String = if (mode == ALL || picks.isEmpty()) ALL else mode

    /** [allowed] non-empty: only those apps use the tunnel. Otherwise all apps but [disallowed] do. */
    data class Plan(val allowed: List<String>, val disallowed: List<String>)

    /**
     * Farvater itself is never in the tunnel: the core's own sockets carry it. An allow-list leaves
     * it out by itself; a deny-list names it first.
     */
    fun plan(mode: String, picks: Set<String>, self: String): Plan {
        val chosen = (picks - self).sorted()
        if (mode == INCLUDE && chosen.isNotEmpty()) return Plan(chosen, emptyList())
        // An empty «only these» would put no app in the tunnel at all; treat it as «all».
        val around = if (mode == EXCLUDE) ALWAYS_DIRECT + chosen else ALWAYS_DIRECT
        return Plan(emptyList(), (listOf(self) + around).distinct())
    }
}
