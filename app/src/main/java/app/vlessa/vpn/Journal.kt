package app.vlessa.vpn

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.PowerManager
import app.vlessa.AccessCode
import app.vlessa.BuildConfig
import app.vlessa.core.PathState
import app.vlessa.core.Proof
import app.vlessa.core.Status
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The connection journal an Provider subscription sends to Provider, so its support sees how the tunnel behaves on the
 * person's phone. Only for an Provider link: the access code (or key) in it is what Provider files the journal under.
 * Any other subscription has no journal. And only with the person's consent (asked in the app before anything is
 * kept, withdrawn from the menu at any time, App Store 5.1.1 and Google Play's VpnService policy): without it
 * nothing is written down or sent, and the app works the same.
 *
 * What goes out: the tunnel coming up (path, rail, how long the proof took) or not (the error); the leading path
 * changing; the breaker taking a path off and the block it saw; the network kind changing (Wi-Fi, mobile, with the
 * mobile operator's code); every 30 minutes and when the tunnel goes down, bytes and flows per path, and how many of
 * its flows and shared connections ended at what volume (counts by steps of size, [JournalEvents.VOL]); how long the
 * tunnel lived; how the app's process ended before, as Android recorded it (a tunnel killed with the process leaves
 * no "down"), and for a crash where in the code it happened ([CrashTrace]). Never the sites, addresses or contents
 * of the person's traffic.
 *
 * Events wait in [file] until Provider takes them, so what happened with no way out is sent once there is one.
 */
class Journal(
    private val auth: Pair<String, String>,
    private val file: File,
    private val allowed: () -> Boolean,
    private val operator: () -> String,
) {
    private var net = ""
    private var last: Status? = null
    private var upAtMs = 0L
    private var sumAtMs = 0L
    private var sentAtMs = 0L
    private val sending = AtomicBoolean(false)

    /** The phone is on [networkKey] (a [NetworkKey]); a change of kind is an event. */
    @Synchronized
    fun network(networkKey: String) {
        val kind = JournalEvents.kind(networkKey)
        if (kind == net) return
        val moved = net.isNotEmpty()
        net = kind
        if (moved) add(JSONObject().put("ev", "net"))
    }

    @Synchronized
    fun proof(p: Proof, attempt: Int, by: String = "") {
        if (p.ok) {
            upAtMs = System.currentTimeMillis()
            sumAtMs = upAtMs
            last = null
        }
        add(if (p.ok) JournalEvents.up(p, attempt, by) else JournalEvents.fail(p, attempt))
    }

    /** The tunnel could not come up at all ([err]: the catalogue, the interface, the packet loop). */
    @Synchronized
    fun problem(err: String) = add(JSONObject().put("ev", "fail").put("err", err))

    /** The catalogue was fetched while connected ([why]: "timer" or "net") and the core took its new paths, or could not ([err]). */
    @Synchronized
    fun catalogue(why: String, paths: Int, err: String) =
        add(JSONObject().put("ev", "cat").put("why", why).put("flows", paths).also { if (err.isNotEmpty()) it.put("err", err.take(48)) })

    /** A look at the running core, every [TICK_MS] while traffic is routed; [mem] is the process's memory ([ProcessMemory]). */
    @Synchronized
    fun look(s: Status, mem: JSONObject? = null) {
        if (s.paths.isEmpty()) return
        val now = System.currentTimeMillis()
        last?.let { JournalEvents.changes(it, s).forEach(::add) }
        last = s
        if (now - sumAtMs >= SUM_MS) {
            add(JournalEvents.sum(s, now - upAtMs, mem))
            sumAtMs = now
        }
    }

    /** The tunnel went down for [why]; [s] is the core's last state, null when it is already gone. */
    @Synchronized
    fun down(why: String, s: Status?, mem: JSONObject? = null) {
        if (upAtMs == 0L) return
        val life = System.currentTimeMillis() - upAtMs
        if (s != null && s.paths.isNotEmpty()) add(JournalEvents.sum(s, life, mem))
        add(JSONObject().put("ev", "down").put("why", why).put("life", life))
        upAtMs = 0
        last = null
    }

    /** How the app's process ended before this start, oldest first ([exitsSince]). */
    @Synchronized
    fun exits(events: List<JSONObject>) = events.forEach(::add)

    /** How the core died of a panic before this start ([panicSince]). */
    @Synchronized
    fun panicked(event: JSONObject?) = event?.let(::add)

    /** Time to send: never sent yet, or [SEND_MS] since the last time. */
    @Synchronized
    fun due() = System.currentTimeMillis() - sentAtMs >= SEND_MS

    /**
     * Sends what waits, through a provider's mirror first; what does not get through waits for the next time. Blocks.
     * One send at a time: two would each drop the head of the queue, and the second could drop unsent events.
     */
    fun send() {
        if (!allowed() || !sending.compareAndSet(false, true)) return
        try {
            sendAll()
        } finally {
            sending.set(false)
        }
    }

    private fun sendAll() {
        synchronized(this) { sentAtMs = System.currentTimeMillis() }
        repeat(MAX / BATCH) {
            val batch = synchronized(this) { read() }.let { a -> JSONArray((0 until minOf(a.length(), BATCH)).map { a.get(it) }) }
            if (batch.length() == 0) return
            val body = JSONObject().put(auth.first, auth.second).put("v", VERSION).put("events", batch).toString()
            val taken = REPORT.any { url ->
                // 403: the code was revoked, so the events have nowhere to go; drop them too.
                runCatching { post(url, body) }.getOrDefault(-1).let { it == 200 || it == 403 }
            }
            if (!taken) return
            synchronized(this) { write(read().let { a -> JSONArray((batch.length() until a.length()).map { a.get(it) }) }) }
        }
    }

    private fun add(e: JSONObject) {
        if (!allowed()) return
        e.put("ts", System.currentTimeMillis() / 1000).put("net", net)
        if (net == "cell") operator().takeIf { it.isNotEmpty() }?.let { e.put("op", it) }
        val a = read().put(e)
        // A phone with no way out for days keeps the latest events, not the oldest.
        write(if (a.length() > MAX) JSONArray((a.length() - MAX until a.length()).map { a.get(it) }) else a)
    }

    private fun read(): JSONArray = runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray())

    private fun write(a: JSONArray) {
        runCatching { file.writeText(a.toString()) }
    }

    private fun post(url: String, body: String): Int {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("User-Agent", "Farvater/$VERSION")
            c.outputStream.use { it.write(body.toByteArray()) }
            c.responseCode
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val TICK_MS = 15_000L
        private const val SUM_MS = 30 * 60_000L
        private const val SEND_MS = 5 * 60_000L
        private const val MAX = 300
        private const val BATCH = 100
        private val VERSION = "${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})"

        /** Where a provider takes the journal. The public build sends it nowhere. */
        internal val REPORT = emptyList<String>()

        private const val PREFS = "journal"
        private const val CONSENT = "consent"
        private const val EXIT_AT = "exit_at"
        private const val TRACE_MAX = 4 shl 20  // a tombstone with every thread and map; what is past it is not read
        private const val PANIC_MAX = 64 shl 10 // the dying goroutine comes first; the others are not needed

        /** The journal of the subscription [source]; null when it is not a provider's. It writes only with consent. */
        fun of(context: Context, source: String, operator: () -> String): Journal? {
            val auth = JournalEvents.auth(source) ?: return null
            val file = File(context.noBackupFilesDir, "journal-${auth.second.take(16)}.json")
            return Journal(auth, file, { consent(context) == true }, operator)
        }

        /**
         * How the app's process ended since the last look, as Android recorded it (Android 11+), oldest first. A
         * native crash on Android 12+ also says where, from the tombstone Android kept ([CrashTrace.tombstone]). An
         * ending after [liveSince] ([app.vlessa.Prefs.liveSince], 0: the tunnel was off) killed a running tunnel.
         */
        fun exitsSince(context: Context, liveSince: Long): List<JSONObject> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val seen = prefs.getLong(EXIT_AT, 0)
            val exits = runCatching {
                context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 5)
            }.getOrDefault(emptyList()).filter { it.timestamp > seen }.sortedBy { it.timestamp }
            if (exits.isEmpty()) return emptyList()
            prefs.edit().putLong(EXIT_AT, exits.last().timestamp).apply()
            val bat = runCatching { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }.getOrNull()
            return exits.map { x ->
                val live = liveSince in 1..x.timestamp && !JournalEvents.updated(x.reason, x.description.orEmpty())
                JournalEvents.exit(x.reason, x.description, x.importance, x.pss, x.rss, x.timestamp, live, bat.takeIf { live }).also { e ->
                    if (x.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        // The tombstone sits in a ring the whole system shares: it can be gone already.
                        runCatching { x.traceInputStream?.use { readCapped(it, TRACE_MAX) } }.getOrNull()
                            ?.let(CrashTrace::tombstone)?.let { t -> t.keys().forEach { k -> e.put(k, t.get(k)) } }
                    }
                }
            }
        }

        private fun readCapped(s: InputStream, max: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 shl 10)
            while (out.size() < max) {
                val n = s.read(buf, 0, minOf(buf.size, max - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        /** The file the core's runtime writes a panic to ([app.vlessa.core.Core.setCrashFile]). */
        fun crashFile(context: Context) = File(context.noBackupFilesDir, "core-crash.txt")

        /** The panic the core died of after the last start, if any ([CrashTrace.goPanic]), as a "panic" event. */
        fun panicSince(context: Context): JSONObject? {
            val f = crashFile(context)
            if (f.length() == 0L) return null
            val text = runCatching { f.inputStream().use { String(readCapped(it, PANIC_MAX), Charsets.UTF_8) } }.getOrNull() ?: return null
            val at = f.lastModified() / 1000
            return CrashTrace.goPanic(text)?.put("ev", "panic")?.put("at", at)
        }

        /** Whether [source] is an Provider subscription, the only kind that has a journal to consent to. */
        fun isProvider(source: String?) = source != null && JournalEvents.auth(source) != null

        /** The person's answer to the journal question; null until they gave one. */
        fun consent(context: Context): Boolean? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).run { if (contains(CONSENT)) getBoolean(CONSENT, false) else null }

        /** A no also drops what was waiting to be sent. */
        fun setConsent(context: Context, yes: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CONSENT, yes).apply()
            if (!yes) context.noBackupFilesDir.listFiles { f -> f.name.startsWith("journal-") }?.forEach { it.delete() }
        }
    }
}

/** The journal's events, from what the core reports; kept apart from sending so they can be tested. */
internal object JournalEvents {

    /** What Provider knows the subscription [source] by: ("code", …) or ("token", its key); null when not a provider's. */
    fun auth(source: String): Pair<String, String>? = null

    /** "wifi", "cell" or "wired" for a [NetworkKey]: which Wi-Fi it is does not leave the phone. */
    fun kind(networkKey: String) = networkKey.substringBefore(':')

    /** [by]: "watch" when [TunnelWatch] brought back a tunnel Android had killed, "boot" when [BootStart] did after a restart or an update; empty when the person or Android started it. */
    fun up(p: Proof, attempt: Int, by: String = ""): JSONObject = JSONObject().put("ev", "up").put("path", p.path).put("rail", p.rail)
        .put("ms", p.ms).put("fb", p.firstByteMs).put("try", attempt).also { if (by.isNotEmpty()) it.put("why", by) }

    // err: without Go's «Get "<probe URL>": » prefix, which used to fill all 48 characters (fvlog audit 16.11)
    fun fail(p: Proof, attempt: Int): JSONObject = JSONObject().put("ev", "fail").put("err", p.error.replace(PROBE_PREFIX, "").take(120))
        .put("ms", p.ms).put("try", attempt)

    private val PROBE_PREFIX = Regex("^(Get|Post|Head) \"[^\"]*\": ")

    /** ApplicationExitInfo's reasons by number (REASON_UNKNOWN 0 … REASON_PACKAGE_UPDATED 16). */
    private val EXIT = listOf(
        "unknown", "exit_self", "signaled", "low_memory", "crash", "crash_native", "anr", "init_failure",
        "permission_change", "excessive_resource", "user_requested", "user_stopped", "dependency_died", "other",
        "freezer", "package_state", "package_updated",
    )

    /**
     * One ending of the app's process: [imp] its importance then (125 a foreground service), memory in kB; [live]:
     * the tunnel was on and nobody turned it off, so the ending took it down. [bat]: whether Farvater's battery use
     * was «Unrestricted» when the app looked next (null: unknown), so a kill can be told from a held-back app's.
     */
    fun exit(
        reason: Int, desc: String?, imp: Int, pssKb: Long, rssKb: Long, atMs: Long, live: Boolean = false, bat: Boolean? = null,
    ): JSONObject = JSONObject()
        .put("ev", "exit").put("why", EXIT.getOrElse(reason) { "r$reason" }).put("desc", desc.orEmpty().take(48))
        .put("imp", imp).put("pss", pssKb).put("rss", rssKb).put("at", atMs / 1000)
        .also { if (live) it.put("live", 1) }
        .also { e -> bat?.let { e.put("bat", if (it) 1 else 0) } }

    /**
     * The makers' cleaners in an ending's description: Xiaomi's «clean» in recent apps (OneKeyClean) and its
     * Security app's cleaning (GarbageClean, OptimizationClean), a swipe that clears recent apps (SwipeUpClean,
     * REMOVE TASK), Huawei's and Honor's SmartClean. They close apps the battery setting leaves alone: fvlog
     * 14–21.11, 26 of 57 kills of a running tunnel on builds with the battery hint, at 7 people. Locking the app in
     * recent apps keeps them off. A kill under memory pressure (PeriodicCleaner(…|pressure), LowMem) is not one.
     */
    fun cleaner(desc: String): Boolean = CLEANERS.any { it in desc }

    private val CLEANERS = listOf("OneKeyClean", "GarbageClean", "OptimizationClean", "SwipeUpClean", "REMOVE TASK", "SmartClean")

    /**
     * Whether Android ended the process to install an update, so it did not hold Farvater back. Android 13+ says so by
     * its reason (REASON_PACKAGE_UPDATED, 16); Android 11 and 12 record USER_REQUESTED (10) with «stop <package> due
     * to installPackageLI» (Xiaomi, Android 11, 22.11: the update to 78 showed «the phone closed Farvater»).
     */
    fun updated(reason: Int, desc: String): Boolean = reason == 16 || (reason == 10 && "installPackageLI" in desc)

    /**
     * The core's names for its counts by volume and the journal's: flows that had an answer, by the bytes that came
     * down (fr: cut by a reset, fs: stalled, fe: ended otherwise), and connections the path's flows shared, by the
     * bytes both ways (co: we let it go, cf: the server closed it, cr: it broke, cd: it went silent).
     */
    val VOL = listOf(
        "flow_reset" to "fr", "flow_stall" to "fs", "flow_ended" to "fe",
        "conn_ours" to "co", "conn_fin" to "cf", "conn_reset" to "cr", "conn_dead" to "cd",
    )

    /** How many paths a sum names. */
    const val SUM_PATHS = 32

    private fun vol(v: Map<String, List<Int>>): JSONObject? = JSONObject().also { o ->
        VOL.forEach { (core, short) -> v[core]?.takeIf { it.any { n -> n > 0 } }?.let { o.put(short, JSONArray(it)) } }
    }.takeIf { it.length() > 0 }

    /** What changed between two looks at the core: paths the breaker newly took off, and the leader. */
    fun changes(before: Status, now: Status): List<JSONObject> {
        val was = before.paths.associateBy { it.id }
        val out = now.paths.filter { it.tripped.isNotEmpty() && was[it.id]?.tripped.isNullOrEmpty() }
            .map { JSONObject().put("ev", "trip").put("path", it.id).put("rail", it.rail).put("sig", it.tripped) }
            .toMutableList()
        if (before.leader.isNotEmpty() && now.leader.isNotEmpty() && before.leader != now.leader) {
            out += JSONObject().put("ev", "lead").put("from", before.leader).put("to", now.leader)
                .put("sig", now.paths.firstOrNull { it.id == before.leader }?.tripped.orEmpty())
        }
        return out
    }

    /**
     * Bytes and flows of the paths that did anything this session, the leader first; "srv" and "blk", the session's
     * served and blocked receipts on every network, are what Provider reads the half-hour windows from (a path's own
     * counts change with the network). [mem]: the process's memory ([ProcessMemory]), when known. "vol", with a core
     * that counts it: at what volume the path's flows and shared connections ended on this network ([VOL]). "ans" and
     * "an", with a core that says: the median time from dial to first byte and of how many flows; "bps": the download
     * rate while bytes flowed. After the leader come the paths that carried the most flows, [SUM_PATHS] in all: the
     * catalogue's order would keep its first rows and leave out the rest whatever they did.
     */
    fun sum(s: Status, durMs: Long, mem: JSONObject? = null): JSONObject = JSONObject().put("ev", "sum").put("dur", durMs).also { e ->
        if (s.served >= 0 && s.blocked >= 0) e.put("srv", s.served).put("blk", s.blocked)
        // Flows the phone slept through, out of srv and blk, and the receipts the brain did not hold against a path.
        if (s.slept >= 0) e.put("slp", s.slept)
        if (s.drops.isNotEmpty()) e.put("drop", JSONObject(s.drops.filterValues { it > 0 }))
        if (mem != null) e.put("mem", mem)
        if (s.white) e.put("white", 1)
        if (s.vkOpen) e.put("vko", 1)
    }.put(
        "paths",
        JSONArray(
            s.paths.filter { it.leader || it.served + it.blocked > 0 || it.downBytes > 0 }
                .sortedWith(compareByDescending<PathState> { it.leader }.thenByDescending { it.served + it.blocked }.thenByDescending { it.downBytes })
                .take(SUM_PATHS)
                .map {
                    JSONObject().put("id", it.id).put("rail", it.rail).put("lead", it.leader).put("served", it.served)
                        .put("blocked", it.blocked).put("down", it.downBytes).put("up", it.upBytes).put("tripped", it.tripped)
                        .also { o -> vol(it.vol)?.let { v -> o.put("vol", v) } }
                        .also { o -> if (it.answerN > 0) o.put("ans", it.answerMs).put("an", it.answerN) }
                        .also { o -> if (it.goodputBps > 0) o.put("bps", it.goodputBps) }
                        .also { o -> it.bond?.let { b -> o.put("bond", b) } }
                },
        ),
    )
}
