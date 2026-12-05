package app.vlessa.vpn

import org.json.JSONObject

/**
 * When the catalogue is fetched again while the tunnel runs. A server that moves to another address is in the
 * next catalogue; the core takes it with no reconnect ([app.vlessa.core.Core.reload]).
 */
object CatalogueRefresh {
    /** The provider says nothing: once an hour. */
    const val DEFAULT_MS = 60 * 60_000L
    const val MIN_MS = 30 * 60_000L
    const val MAX_MS = 12 * 60 * 60_000L

    /** A fetch that failed, or a core that could not take the catalogue now, is tried again after this. */
    const val RETRY_MS = 5 * 60_000L

    /** After a network change: the new network settles first, and two changes in a row fetch once. */
    const val SETTLE_MS = 10_000L
    const val NET_GAP_MS = 5 * 60_000L

    /** [provider]: the provider's JSON as the core reports it; update_hours is its profile-update-interval. */
    fun everyMs(provider: String?): Long {
        val hours = runCatching { JSONObject(provider.orEmpty()).optInt("update_hours") }.getOrDefault(0)
        return if (hours <= 0) DEFAULT_MS else (hours * 3_600_000L).coerceIn(MIN_MS, MAX_MS)
    }

    /** The core refused the catalogue for now (a network that lets only allow-listed sites through): try soon. */
    fun later(error: String) = error.startsWith("restricted")
}
