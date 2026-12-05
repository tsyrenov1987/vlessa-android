package app.vlessa.vpn

import app.vlessa.core.Hosted

/** olcRTC's YAML for one call (its docs/configuration.md): the client side of the path's room. */
object OlcConfig {
    /** Yandex's resolver, for when the network names none: it answers inside allow-list zones. */
    const val DEFAULT_DNS = "77.88.8.8:53"

    /** The link's transport parameters (olcRTC docs/uri.md) and the YAML fields they set. */
    private val PARAMS = mapOf(
        "vp8-fps" to ("vp8" to "fps"), "vp8-batch" to ("vp8" to "batch_size"),
        "fps" to ("sei" to "fps"), "batch" to ("sei" to "batch_size"), "frag" to ("sei" to "fragment_size"),
        "ack-ms" to ("sei" to "ack_timeout_ms"),
        "video-w" to ("video" to "width"), "video-h" to ("video" to "height"), "video-fps" to ("video" to "fps"),
        "video-codec" to ("video" to "codec"), "video-qr-size" to ("video" to "qr_size"),
        "video-qr-recovery" to ("video" to "qr_recovery"), "video-tile-module" to ("video" to "tile_module"),
        "video-tile-rs" to ("video" to "tile_rs"),
    )
    private val WORD = Regex("[A-Za-z0-9_-]+")

    /**
     * The call of [p] with its SOCKS5 door on 127.0.0.1:[port] behind [user]/[pass] (other apps can reach a loopback
     * port); [dns] ("ip:53") resolves the call service's names. Parameters the link names but olcRTC does not know,
     * or with values that are not plain words, are left out.
     */
    fun yaml(p: Hosted, port: Int, user: String, pass: String, dns: String): String {
        val sections = sortedMapOf<String, MutableList<String>>()
        for (kv in p.options.split('&')) {
            val (k, v) = kv.split('=', limit = 2).takeIf { it.size == 2 } ?: continue
            val (section, field) = PARAMS[k] ?: continue
            if (v.matches(WORD)) sections.getOrPut(section) { mutableListOf() } += "  $field: $v"
        }
        val params = sections.entries.joinToString("") { (s, fields) -> "$s:\n" + fields.joinToString("") { "$it\n" } }
        return """
            |mode: cnc
            |auth:
            |  provider: ${q(p.provider)}
            |room:
            |  id: ${q(p.room)}
            |crypto:
            |  key: ${q(p.key)}
            |net:
            |  transport: ${q(p.transport)}
            |  dns: ${q(dns)}
            |socks:
            |  host: '127.0.0.1'
            |  port: $port
            |  user: ${q(user)}
            |  pass: ${q(pass)}
            |""".trimMargin() + params
    }

    /** A YAML single-quoted scalar. */
    private fun q(s: String) = "'" + s.replace("'", "''") + "'"
}
