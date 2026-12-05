package app.vlessa

import android.content.Context
import android.telephony.TelephonyManager

/**
 * Whether the app may point at a payment outside Google Play. Since 02.08.2022 Play's billing requirement does
 * not apply to users in Russia (Play Console Help, answer 11950272). Elsewhere a link out needs a Play
 * programme Farvater is not enrolled in (in the US, External Content Links), so there the button stays hidden.
 */
object PayLink {
    fun allowed(sim: String?, network: String?) = listOf(sim, network).any { it.equals("ru", ignoreCase = true) }

    fun allowed(context: Context): Boolean {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return false
        return allowed(runCatching { tm.simCountryIso }.getOrNull(), runCatching { tm.networkCountryIso }.getOrNull())
    }
}
