package app.vlessa.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import app.vlessa.AccessCode
import app.vlessa.MainActivity
import app.vlessa.Migration
import app.vlessa.Prefs
import app.vlessa.TrafficLog
import app.vlessa.TrafficMeter
import app.vlessa.R
import app.vlessa.SignedDoors
import app.vlessa.core.Core
import app.vlessa.core.Fetched
import app.vlessa.isUrl
import app.vlessa.vpn.TunnelState.Reason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

/**
 * Order of bring-up: catalogue → switchboard → delivery proof → VPN interface → packet loop.
 * Traffic is routed only after the core has proved that data arrives through it; until then the
 * phone's network is left alone. The app itself is excluded from the VPN, so the core's own
 * connections to the paths go out directly without socket protection.
 */
class FarvaterVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var job: Job? = null
    private var tun: ParcelFileDescriptor? = null
    private var watch: ConnectivityManager.NetworkCallback? = null
    private var olc: OlcHost? = null
    private var hostJob: Job? = null
    @Volatile private var journal: Journal? = null
    private var journalJob: Job? = null
    private var trafficJob: Job? = null
    private var meter = TrafficMeter()
    private var refreshJob: Job? = null
    /** A network change asks [refreshCatalogue] for a fetch. */
    private val netKick = Channel<Unit>(Channel.CONFLATED)

    /** The network the core was last told about; guarded by the service. */
    private var toldNetwork = ""

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        VpnWidget.sync(this)
        if (intent?.action == ACTION_STOP) {
            stop("stop")
            return START_NOT_STICKY
        }
        // ACTION_START from the app, or the system starting an always-on VPN.
        try {
            startForeground(NOTIFICATION_ID, notification(getString(R.string.state_loading)))
        } catch (e: RuntimeException) {
            // Not allowed from the background on this Android version; the system's VPN binding
            // keeps the service alive once the interface is up.
        }
        val by = intent?.getStringExtra(EXTRA_BY).orEmpty()
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin()
            lock.withLock {
                teardown("restart")
                bringUp(by)
            }
        }
        // Sticky: when the system kills the process (memory, a maker's battery saver) it starts the service again
        // with a null intent, which brings the tunnel up like ACTION_START. stop() and fail() call stopSelf(), so a
        // tunnel turned off by the person or the system is not brought back.
        return START_STICKY
    }

    override fun onRevoke() = stop("revoke")

    override fun onDestroy() {
        job?.cancel()
        Core.stop() // ends a delivery proof in flight
        scope.launch { lock.withLock { teardown("destroy") } }.invokeOnCompletion { scope.cancel() }
        super.onDestroy()
    }

    private fun stop(why: String) {
        job?.cancel()
        off()
        // The core's last state goes into the journal before the core stops.
        journalDown(why)
        Core.stop()
        Tunnel.state.value = TunnelState.Off
        scope.launch {
            lock.withLock { teardown(why) }
            Tunnel.state.value = TunnelState.Off
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** [by]: who started it, "watch" for [TunnelWatch], "boot" for [BootStart]; empty for the person or Android. */
    private suspend fun bringUp(by: String) {
        val prefs = Prefs(this)
        Tunnel.state.value = TunnelState.Loading
        // Updated from 1.x and started by always-on or BootStart before the app was opened: carry its source over here.
        if (Migration.pending(prefs)) runCatching { Migration.run(this, prefs) }
        val source = prefs.source ?: return fail(Reason.NO_CATALOGUE)
        val exits = Journal.exitsSince(this, prefs.liveSince)
        exits.lastOrNull { it.has("live") }?.let {
            prefs.killedByCleaner = JournalEvents.cleaner(it.optString("desc"))
            prefs.killedAt = it.optLong("at") * 1000
        }
        journal = Journal.of(this, source) {
            getSystemService(TelephonyManager::class.java)?.networkOperator.orEmpty()
        }?.apply {
            exits(exits)
            panicked(Journal.panicSince(this@FarvaterVpnService))
        }
        // After the journal took the last one: the runtime writes the next panic over an empty file.
        runCatching { Core.setCrashFile(Journal.crashFile(this).path) }
        Core.setDevice(prefs.installId)
        var text = source
        var fromSaved = false
        var provider = ""
        // olcRTC's program, where this ABI has it: the app runs olcrtc:// paths' calls beside the core.
        // Said before the fetch, so the path count it stores is what Start runs.
        val olcExe = File(applicationInfo.nativeLibraryDir, "libolcrtc.so")
        Core.setHostedKinds(if (olcExe.canExecute()) "olcrtc" else "")
        if (source.isUrl()) {
            // A saved Provider link (example.com, cut in most of Russia) is refreshed through a provider's service name first.
            val fetched = fetchCatalogue(source)
            coroutineContext.ensureActive()
            if (fetched.ok) {
                text = fetched.text
                provider = fetched.provider
                prefs.refresh(fetched.text, fetched.paths, fetched.provider)
            } else {
                if (AccessCode.refused(source, fetched.error)) return fail(Reason.CATALOGUE, fetched.error)
                text = prefs.saved ?: return fail(Reason.CATALOGUE, fetched.error)
                fromSaved = true
            }
        }

        Core.setMemoryFile(File(noBackupFilesDir, "brain-memory.json").path)
        val cm = getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork
        val network = networkKey(cm.getNetworkCapabilities(active), cm.getLinkProperties(active)).orEmpty()
        val port = try {
            startCore(text, network)
        } catch (e: Exception) {
            return fail(Reason.CATALOGUE, e.message.orEmpty())
        }
        told(network)
        journal?.network(network)
        watchNetwork(cm)
        if (olcExe.canExecute()) hostCalls(OlcHost(olcExe, File(noBackupFilesDir, "olc"), scope), cm)
        coroutineContext.ensureActive()

        var attempt = 1
        var lastError = ""
        while (true) {
            Tunnel.state.value = TunnelState.Proving(attempt, lastError)
            notify(getString(R.string.state_proving))
            val proof = Core.proveDelivery(PROOF_TIMEOUT_MS)
            coroutineContext.ensureActive()
            journal?.proof(proof, attempt, by)
            if (proof.ok) {
                val fd = establish() ?: return fail(Reason.ESTABLISH)
                tun = fd
                val config = File(filesDir, "tunnel.yml").apply { writeText(HevConfig.yaml(port, Core.socksUser(), Core.socksPass())) }
                if (!TProxy.TProxyStartService(config.absolutePath, fd.fd)) return fail(Reason.TUNNEL)
                Tunnel.state.value = TunnelState.On(proof, System.currentTimeMillis(), fromSaved)
                prefs.liveSince = System.currentTimeMillis()
                ProcessMemory.reset()
                TunnelWatch.schedule(this)
                notify(getString(R.string.tile_on))
                watchJournal()
                watchTraffic()
                if (source.isUrl()) refreshCatalogue(if (fromSaved) CatalogueRefresh.RETRY_MS else CatalogueRefresh.everyMs(provider))
                return
            }
            journal?.let { if (it.due()) sendJournal(it) }
            lastError = proof.error
            Tunnel.state.value = TunnelState.Proving(attempt, lastError)
            notify(getString(R.string.notif_retrying))
            delay(RETRY_DELAYS_MS[minOf(attempt, RETRY_DELAYS_MS.size) - 1])
            attempt++
        }
    }

    /**
     * Fetches [source], through a provider's mirrors when it is an Provider link (example.com is cut in most of Russia), and
     * when all of them are cut, at the doors of a provider's signed list (SignedDoors).
     */
    private suspend fun fetchCatalogue(source: String): Fetched {
        var first = true
        return AccessCode.walk(source, { it.ok }, { it.error }, SignedDoors::fetch) {
            if (!first) coroutineContext.ensureActive()
            first = false
            Core.fetch(it)
        }
    }

    /**
     * Fetches the catalogue again while traffic is routed, first after [firstMs], then as often as the provider asks
     * ([CatalogueRefresh]) and after a network change, and gives the core what changed: a server that moved to another
     * address is reached at the new one with no reconnect. The app is outside the tunnel, so the fetch goes direct.
     */
    private fun refreshCatalogue(firstMs: Long) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            var nextAt = System.currentTimeMillis() + firstMs
            var triedAt = System.currentTimeMillis()
            while (true) {
                val kicked = withTimeoutOrNull((nextAt - System.currentTimeMillis()).coerceAtLeast(1_000)) { netKick.receive() } != null
                if (kicked) {
                    if (System.currentTimeMillis() - triedAt < CatalogueRefresh.NET_GAP_MS) continue
                    delay(CatalogueRefresh.SETTLE_MS)
                }
                triedAt = System.currentTimeMillis()
                val prefs = Prefs(this@FarvaterVpnService)
                val source = prefs.source?.takeIf { it.isUrl() } ?: return@launch
                val fetched = fetchCatalogue(source)
                ensureActive()
                if (!fetched.ok) {
                    nextAt = System.currentTimeMillis() + CatalogueRefresh.RETRY_MS
                    continue
                }
                prefs.refresh(fetched.text, fetched.paths, fetched.provider)
                val r = Core.reload(fetched.text)
                Log.i(TAG, "catalogue refresh (${if (kicked) "net" else "timer"}): ok=${r.ok} changed=${r.changed} paths=${r.paths} ${r.error}")
                if (r.changed || !r.ok) journal?.catalogue(if (kicked) "net" else "timer", r.paths, r.error)
                nextAt = System.currentTimeMillis() +
                    if (!r.ok && CatalogueRefresh.later(r.error)) CatalogueRefresh.RETRY_MS else CatalogueRefresh.everyMs(fetched.provider)
            }
        }
    }

    /** Starts the switchboard on a random loopback port, retrying if the port is taken. */
    private fun startCore(text: String, network: String): Int {
        var last: Exception? = null
        repeat(5) {
            val port = Random.nextInt(20_000, 60_000)
            try {
                Core.start(text, port, network)
                return port
            } catch (e: Exception) {
                if (e.message?.contains("address already in use") != true) throw e
                last = e
            }
        }
        throw last!!
    }

    /** Null when Android refuses: consent revoked, or another VPN took over. */
    private fun establish(): ParcelFileDescriptor? = runCatching {
        Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(HevConfig.MTU)
            .addAddress(HevConfig.TUN_V4, 32)
            .addAddress(HevConfig.TUN_V6, 128)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .addDnsServer(HevConfig.DNS)
            .apply { routeApps(this) }
            .setConfigureIntent(openApp())
            .establish()
    }.getOrNull()

    /** Puts the apps the person chose in or around the tunnel; Farvater itself always stays out. */
    private fun routeApps(b: Builder) {
        val prefs = Prefs(this)
        val plan = AppRouting.plan(prefs.appMode, prefs.appPicks, packageName)
        // An app removed since it was chosen throws here; skip it rather than lose the tunnel.
        if (plan.allowed.count { runCatching { b.addAllowedApplication(it) }.isSuccess } > 0) return
        // None of the «only these» apps is installed any more. An empty allow-list would send every
        // app, Farvater's core too, into the tunnel, so fall back to «all apps».
        val around = plan.disallowed.ifEmpty { AppRouting.plan(AppRouting.ALL, emptySet(), packageName).disallowed }
        b.addDisallowedApplication(packageName)
        around.forEach { if (it != packageName) runCatching { b.addDisallowedApplication(it) } }
    }

    /** Keeps the olcRTC calls where the core wants them: up when it needs a path, down otherwise. */
    private fun hostCalls(host: OlcHost, cm: ConnectivityManager) {
        olc = host
        hostJob = scope.launch {
            while (true) {
                runCatching {
                    val paths = Core.hosted()
                    // The system is asked for the resolver only when a call is wanted: without one it goes unread.
                    host.sync(paths, if (paths.any { it.want }) dnsOf(cm) else "")
                }
                delay(HOSTED_POLL_MS)
            }
        }
    }

    /** The resolver of the network the phone is on ("ip:53"), for the calls to find their service by name. */
    private fun dnsOf(cm: ConnectivityManager): String {
        val servers = cm.getLinkProperties(cm.activeNetwork)?.dnsServers.orEmpty()
        val a = servers.firstOrNull { it is Inet4Address } ?: servers.firstOrNull() ?: return OlcConfig.DEFAULT_DNS
        return if (a is Inet6Address) "[${a.hostAddress}]:53" else "${a.hostAddress}:53"
    }

    /** Looks at the core for the journal while traffic is routed, and sends it every few minutes. */
    private fun watchJournal() {
        val j = journal ?: return
        sendJournal(j)
        journalJob = scope.launch {
            while (true) {
                delay(Journal.TICK_MS)
                runCatching {
                    val s = Core.status()
                    val mem = ProcessMemory.sample()
                    j.look(s, mem)
                    Log.i(TAG, "mem $mem flows=${s.flows}") // mem already has the Go runtime's share
                }
                if (j.due()) sendJournal(j)
            }
        }
    }

    /** Adds what the core carried to the day's count ([TrafficLog]), once a minute and when the tunnel goes down. */
    private fun watchTraffic() {
        trafficJob?.cancel()
        meter = TrafficMeter()
        trafficJob = scope.launch {
            while (true) {
                delay(TRAFFIC_TICK_MS)
                noteTraffic()
            }
        }
    }

    private fun noteTraffic() {
        runCatching {
            val paths = Core.status().paths
            val (up, down) = meter.since(paths.sumOf { it.upBytes }, paths.sumOf { it.downBytes })
            if (up + down == 0L) return
            val prefs = Prefs(this)
            prefs.traffic = TrafficLog.parse(prefs.traffic).apply { add(LocalDate.now().toEpochDay(), up, down) }.json()
        }
    }

    /** On a thread of its own: the service's scope may be cancelled while the tunnel goes down. */
    private fun sendJournal(j: Journal) = Thread { runCatching { j.send() } }.start()

    /** The tunnel is going down for [why]: the journal takes the core's last state and is sent. */
    private fun journalDown(why: String) {
        journalJob?.cancel()
        journalJob = null
        val j = journal ?: return
        journal = null
        j.down(why, runCatching { Core.status() }.getOrNull(), runCatching { ProcessMemory.sample() }.getOrNull())
        sendJournal(j)
    }

    /** Stops the packet loop, closes the interface, the calls and the switchboard. Safe to repeat. */
    private fun teardown(why: String) {
        journalDown(why)
        trafficJob?.let {
            it.cancel()
            trafficJob = null
            noteTraffic()
        }
        watch?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        watch = null
        refreshJob?.cancel()
        refreshJob = null
        hostJob?.cancel()
        hostJob = null
        olc?.stopAll()
        olc = null
        if (TProxy.TProxyIsRunning()) TProxy.TProxyStopService()
        tun?.close()
        tun = null
        Core.stop()
    }

    private fun fail(reason: Reason, detail: String = "") {
        off()
        journal?.problem((reason.name.lowercase() + " " + detail).trim().take(48))
        teardown(reason.name.lowercase())
        Tunnel.state.value = TunnelState.Failed(reason, detail)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** The tunnel is turned off on purpose, not killed: [TunnelWatch] has nothing to bring back. */
    private fun off() {
        Prefs(this).liveSince = 0
        TunnelWatch.cancel(this)
    }

    /** The network the core files what it learns under ([NetworkKey]): paths behave differently on each. */
    private fun networkKey(caps: NetworkCapabilities?, links: LinkProperties?): String? {
        caps ?: return null
        val gateways = links?.routes.orEmpty()
            .filter { it.isDefaultRoute && it.gateway?.isAnyLocalAddress == false }
            .mapNotNull { it.gateway?.hostAddress }
        return NetworkKey.of(
            wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            wired = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            gateways = gateways,
        )
    }

    /** Tells the running core each time the phone moves to another network; the tunnel stays up. */
    private fun watchNetwork(cm: ConnectivityManager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            // A new default network comes as onAvailable, then its capabilities, then its links.
            private var on: Network? = null
            private var caps: NetworkCapabilities? = null
            private var links: LinkProperties? = null

            override fun onAvailable(network: Network) {
                on = network
                caps = null
                links = null
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (network != on) return
                caps = capabilities
                report()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (network != on) return
                links = linkProperties
                report()
            }

            private fun report() {
                if (caps != null && links != null) networkChanged(networkKey(caps, links))
            }
        }
        cm.registerDefaultNetworkCallback(callback)
        watch = callback
    }

    @Synchronized
    private fun told(network: String) {
        toldNetwork = network
    }

    /** Tells the core when [next] is another network than the one it was last told about. */
    @Synchronized
    private fun networkChanged(next: String?) {
        val key = NetworkKey.change(toldNetwork, next) ?: return
        toldNetwork = key
        Core.setNetwork(key)
        journal?.network(key)
        netKick.trySend(Unit)
    }

    private fun openApp() =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val stop = PendingIntent.getService(
            this, 1, Intent(this, FarvaterVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_farvater)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openApp())
            .addAction(0, getString(R.string.disconnect), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun notify(text: String) =
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))

    companion object {
        const val ACTION_START = "app.vlessa.START"
        const val ACTION_STOP = "app.vlessa.STOP"
        const val EXTRA_BY = "by"
        private const val TRAFFIC_TICK_MS = 60_000L
        private const val TAG = "Farvater"
        private const val CHANNEL = "connection"
        private const val NOTIFICATION_ID = 1
        private const val PROOF_TIMEOUT_MS = 15_000
        private const val HOSTED_POLL_MS = 5_000L
        private val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000)
    }
}
