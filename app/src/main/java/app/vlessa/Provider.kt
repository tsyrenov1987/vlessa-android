package app.vlessa

import org.json.JSONObject

/**
 * What a subscription's provider says about the account, in the response headers Happ, Hiddify,
 * v2RayTun and Karing read too (the core parses them, see catalogue.Provider): any provider that fills
 * them shows its account here, a provider's included.
 */
class Provider(
    val title: String,
    val used: Long,
    /** The traffic cap in bytes; 0: none. */
    val total: Long,
    /** Unix seconds; 0: no end. */
    val expire: Long,
    val supportUrl: String?,
    val webUrl: String?,
    val announce: String?,
    val renewUrl: String?,
    val infoText: String?,
    /** red, blue or green. */
    val infoColor: String,
    val infoButtonText: String?,
    val infoButtonUrl: String?,
    val inviteUrl: String?,
    /** Days the next friend who connects brings; 0: the provider does not say. */
    val inviteDays: Int,
    /** The account's code, for paying and for support. */
    val code: String?,
    /** This month's traffic against the cap before the speed drops; null: the provider does not say. */
    val month: Allowance?,
    /** The same for the entries that work under whitelists. */
    val white: Allowance?,
) {
    /** Bytes used this month out of [cap] (0: no cap); [spent]: the cap is reached. */
    class Allowance(val used: Long, val cap: Long, val spent: Boolean)

    companion object {
        private fun allowance(o: JSONObject?) = o?.let { Allowance(it.optLong("used"), it.optLong("cap"), it.optBoolean("spent")) }

        fun parse(json: String): Provider? {
            if (json.isBlank()) return null
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
            fun str(k: String) = o.optString(k).ifBlank { null }
            return Provider(
                title = o.optString("title"),
                used = o.optLong("upload") + o.optLong("download"),
                total = o.optLong("total"),
                expire = o.optLong("expire"),
                supportUrl = str("support_url"),
                webUrl = str("web_url"),
                announce = str("announce"),
                renewUrl = str("renew_url"),
                infoText = str("info_text"),
                infoColor = o.optString("info_color", "blue"),
                infoButtonText = str("info_button_text"),
                infoButtonUrl = str("info_button_url"),
                inviteUrl = str("invite_url"),
                inviteDays = o.optInt("invite_days"),
                code = str("code"),
                month = allowance(o.optJSONObject("month")),
                white = allowance(o.optJSONObject("white")),
            )
        }
    }
}
