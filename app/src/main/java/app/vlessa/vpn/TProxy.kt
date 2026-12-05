package app.vlessa.vpn

/**
 * JNI surface of hev-socks5-tunnel (MIT, git submodule): it reads the VPN interface and hands
 * every TCP flow to the switchboard's SOCKS5 port. The library registers its natives on this
 * exact class (-DPKGNAME/-DCLSNAME in app/build.gradle.kts), so the name must not change.
 */
@Suppress("FunctionName")
object TProxy {
    init {
        System.loadLibrary("hev-socks5-tunnel")
    }

    /** Starts the packet loop on its own thread; the caller keeps ownership of [fd]. */
    @JvmStatic external fun TProxyStartService(configPath: String, fd: Int): Boolean

    /** Stops the loop and joins its thread. */
    @JvmStatic external fun TProxyStopService(): Boolean

    @JvmStatic external fun TProxyIsRunning(): Boolean

    /** Unused, but the library registers all four natives and refuses to load if one is missing. */
    @JvmStatic external fun TProxyGetStats(): LongArray?
}
