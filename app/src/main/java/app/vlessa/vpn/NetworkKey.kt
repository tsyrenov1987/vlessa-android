package app.vlessa.vpn

import java.security.MessageDigest

/**
 * The core's key for the network the phone is on (farvater-core DESIGN §9): the core keeps what it learned per
 * network and resumes it when the phone comes back. A Wi-Fi is told apart by its gateways, hashed, so neither
 * its name nor its addresses go further than this; mobile and wired are one network each.
 */
object NetworkKey {
    /** Null: no usable network. A Wi-Fi whose gateways are not known yet is plain "wifi". */
    fun of(wifi: Boolean, cellular: Boolean, wired: Boolean, gateways: List<String>): String? = when {
        wifi && gateways.isEmpty() -> "wifi"
        wifi -> "wifi:" + MessageDigest.getInstance("SHA-256")
            .digest(gateways.sorted().joinToString(",").toByteArray())
            .take(4).joinToString("") { "%02x".format(it) }
        cellular -> "cell"
        wired -> "wired"
        else -> null
    }

    /**
     * The key to tell the core when the phone reports [next] after [last]: null when nothing changed. A Wi-Fi
     * seen for a moment without its gateways is taken for the one the phone is on.
     */
    fun change(last: String, next: String?): String? =
        next?.takeIf { it != last && !(it == "wifi" && last.startsWith("wifi:")) }
}
