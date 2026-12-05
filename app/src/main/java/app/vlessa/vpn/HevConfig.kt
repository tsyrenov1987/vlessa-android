package app.vlessa.vpn

/** Addresses of the VPN interface and the matching hev-socks5-tunnel config. */
object HevConfig {
    const val MTU = 8500
    const val TUN_V4 = "198.18.0.1"
    const val TUN_V6 = "fc00::1"

    /**
     * Mapped DNS: A queries are answered from 100.64.0.0/10 and the name is remembered, so the
     * switchboard gets CONNECT by name and names resolve at the exit. AAAA gets no answers, so
     * apps use IPv4. UDP reaches the switchboard inside TCP (`udp: 'tcp'`, one loopback connection
     * per app socket); it refuses UDP/443 (QUIC) at once, so apps fall back to TCP.
     */
    const val DNS = "198.18.0.2"

    /** [user]/[pass]: the switchboard's per-session credentials; other apps can reach its port. */
    fun yaml(socksPort: Int, user: String, pass: String): String = """
        |tunnel:
        |  mtu: $MTU
        |  ipv4: $TUN_V4
        |  ipv6: '$TUN_V6'
        |socks5:
        |  port: $socksPort
        |  address: 127.0.0.1
        |  username: '$user'
        |  password: '$pass'
        |  udp: 'tcp'
        |mapdns:
        |  address: $DNS
        |  port: 53
        |  network: 100.64.0.0
        |  netmask: 255.192.0.0
        |  cache-size: 10000
        |misc:
        |  log-level: warn
        |""".trimMargin()
}
