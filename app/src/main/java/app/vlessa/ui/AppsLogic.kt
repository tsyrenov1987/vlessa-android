package app.vlessa.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.vlessa.vpn.AppRouting
import java.text.Collator

class InstalledApp(val pkg: String, val label: String, val icon: ImageBitmap?)

/** Apps whose name or package holds [query], ignoring case, in the given order. */
fun <T> matchApps(apps: List<T>, query: String, pkg: (T) -> String, label: (T) -> String): List<T> {
    val q = query.trim()
    if (q.isEmpty()) return apps
    return apps.filter { label(it).contains(q, ignoreCase = true) || pkg(it).contains(q, ignoreCase = true) }
}

fun isTelegram(pkg: String) = pkg.startsWith("org.telegram") || pkg == "org.thunderdog.challegram"

/** Kept off the tunnel whatever the person picks (see [AppRouting.ALWAYS_DIRECT]). */
fun alwaysDirect(pkg: String, mode: String) = mode == AppRouting.EXCLUDE && pkg in AppRouting.ALWAYS_DIRECT

/** Where an app sits among the suggestions for [mode]; null when it is not suggested. */
fun suggestionRank(pkg: String, mode: String): Int? = when (mode) {
    AppRouting.INCLUDE -> when {
        pkg.startsWith("com.facebook.") || pkg.startsWith("com.instagram.") || pkg.startsWith("com.whatsapp") -> 0
        isTelegram(pkg) -> 1
        pkg == "com.google.android.youtube" || pkg.startsWith("com.google.android.apps.youtube") -> 2
        pkg.startsWith("com.google.") || pkg == "com.android.chrome" || pkg == "com.android.vending" -> 3
        pkg in FOREIGN_BLOCKED -> 4
        else -> null
    }
    AppRouting.EXCLUDE -> when {
        pkg in AppRouting.ALWAYS_DIRECT -> 1
        pkg.startsWith("ru.") || pkg.startsWith("com.yandex.") || pkg in RU_NATIVE_EXTRA -> 0
        else -> null
    }
    else -> null
}

private val FOREIGN_BLOCKED = setOf(
    "com.twitter.android", "com.linkedin.android", "com.discord", "org.thoughtcrime.securesms", "com.viber.voip",
)
private val RU_NATIVE_EXTRA = setOf(
    "com.idamob.tinkoff.android", "com.yota.selfcare", "com.vkontakte.android", "com.avito.android", "com.wildberries.ru",
)

class AppSections<T>(val chosen: List<T>, val suggested: List<T>, val rest: List<T>)

/** Chosen apps on top, then the suggestions for [mode], then the rest, by name. */
fun <T> appSections(apps: List<T>, chosen: Set<String>, mode: String, pkg: (T) -> String, label: (T) -> String): AppSections<T> {
    val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    val byName = apps.sortedWith { a, b -> collator.compare(label(a), label(b)) }
    val (picked, others) = byName.partition { pkg(it) in chosen }
    val (suggested, rest) = others.partition { suggestionRank(pkg(it), mode) != null }
    return AppSections(picked, suggested.sortedBy { suggestionRank(pkg(it), mode) }, rest)
}

/** Apps with a launcher icon, phone or TV, except this one. */
fun launcherApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val px = (40 * context.resources.displayMetrics.density).toInt()
    return listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)
        .flatMap { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
        .distinctBy { it.activityInfo.packageName }
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            InstalledApp(
                pkg = it.activityInfo.packageName,
                label = it.loadLabel(pm).toString(),
                icon = runCatching { it.loadIcon(pm).toBitmap(px, px).asImageBitmap() }.getOrNull(),
            )
        }
}

/** Whole days until [expireSec], rounded up; 0 once it passed. */
fun daysLeft(expireSec: Long, nowSec: Long): Long = if (expireSec <= nowSec) 0 else (expireSec - nowSec + 86_399) / 86_400
