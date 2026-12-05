package app.vlessa.core

import android.os.Build
import app.farvater.core.mobile.Mobile
import org.json.JSONArray
import org.json.JSONObject

/** Kotlin face of farvater-core (Go, via gomobile). Everything crosses as JSON. */
object Core {
    /** Starts the switchboard on 127.0.0.1:[socksPort]. Throws with the core's message on failure. */
    fun start(catalogue: String, socksPort: Int, network: String) =
        Mobile.start(catalogue, socksPort.toLong(), network)

    fun stop() = Mobile.stop()

    /** Where the core keeps what it learned about each network between sessions; set before [start]. */
    fun setMemoryFile(path: String) = Mobile.setMemoryFile(path)

    /** Where the Go runtime also writes how the core died of a panic; emptied here, so read the last one first. */
    fun setCrashFile(path: String) = Mobile.setCrashFile(path)

    /** Names the phone to subscription providers (x-hwid and the like); set before the first fetch. */
    fun setDevice(installId: String) =
        Mobile.setDevice(installId, "Android", Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}")

    /** Tells the running core the phone moved to another network (a key from NetworkKey); nothing restarts. */
    fun setNetwork(network: String) = Mobile.setNetwork(network)

    /** Credentials the switchboard's SOCKS5 port admits, fresh for each [start]; hev presents them. */
    fun socksUser(): String = Mobile.socksUser()

    fun socksPass(): String = Mobile.socksPass()

    /** Fetches the catalogue's probe through the switchboard; blocks up to [timeoutMs]. */
    fun proveDelivery(timeoutMs: Int): Proof = Proof.parse(Mobile.proveDelivery("", timeoutMs.toLong()))

    /** Fetches [url] (https) through the switchboard, as any app would; "not running" when the core is off. */
    fun check(url: String, timeoutMs: Int): Proof = Proof.parse(Mobile.proveDelivery(url, timeoutMs.toLong()))

    /** How much of the running delivery proof has arrived; [Progress.total] is -1 when the server sent no length. */
    fun proofProgress(): Progress = Progress.parse(Mobile.proofProgress())

    fun fetch(url: String): Fetched = Fetched.parse(Mobile.fetchCatalogue(url))

    /** Gives the running core a catalogue fetched while connected: a server that moved is reached at its new address, the tunnel stays up. */
    fun reload(text: String): Reloaded = Reloaded.parse(Mobile.reload(text))

    /** What was pasted where a catalogue goes: a link (bare, in another app's import link or in a message), share links or the catalogue text. */
    fun importCatalogue(input: String): Fetched = Fetched.parse(Mobile.importCatalogue(input))

    /** The core's full status, for the journal: every path's answer times, volumes and bond legs among the rest. */
    fun status(): Status = Status.parse(Mobile.statusJSON())

    /**
     * The status as the screens draw it, asked every two seconds while one is in sight: the leader, the flows, each
     * path's row and the latest receipts, without what only the journal reads (core 0f1ad1d; half the JSON at 453 paths).
     */
    fun screenStatus(): Status = Status.parse(Mobile.screenStatusJSON())

    /** Kinds of path the app runs beside the core ("olcrtc"); set before [start]. */
    fun setHostedKinds(kinds: String) = Mobile.setHostedKinds(kinds)

    /** The running core's hosted paths and whether it wants each up now. */
    fun hosted(): List<Hosted> = Hosted.parseAll(Mobile.hostedJSON())

    /** Hands the core a hosted path's door on 127.0.0.1:[port]; [port] 0 takes it back (the path went down). */
    fun setHostedEndpoint(id: String, port: Int, user: String, pass: String) =
        Mobile.setHostedEndpoint(id, port.toLong(), user, pass)

    fun version(): String = Mobile.version()

    /** Caps the Go runtime's memory at [bytes] (a soft limit: its collector works harder near it); set before [start]. */
    fun setMemoryLimit(bytes: Long) = Mobile.setMemoryLimit(bytes)

    /** The Go runtime's share of the process. */
    fun memory(): Memory = Memory.parse(Mobile.memoryJSON())
}

/** Bytes the Go runtime holds from the OS ([total]), of them live heap objects and goroutine stacks, and how many goroutines run. */
data class Memory(val total: Long, val heap: Long, val stacks: Long, val goroutines: Long) {
    companion object {
        fun parse(json: String): Memory = JSONObject(json).run {
            Memory(optLong("total"), optLong("heap"), optLong("stacks"), optLong("goroutines"))
        }
    }
}

/** A path whose transport the app runs (an olcRTC call), with what it takes to run it. */
data class Hosted(
    val id: String,
    val provider: String,
    val transport: String,
    /** The transport's parameters as the link has them, "key=value&key=value". */
    val options: String,
    val room: String,
    val key: String,
    val want: Boolean,
    val up: Boolean,
) {
    companion object {
        fun parseAll(json: String): List<Hosted> {
            val a = JSONArray(json)
            return (0 until a.length()).map { i ->
                a.getJSONObject(i).run {
                    Hosted(
                        optString("id"), optString("provider"), optString("transport"), optString("options"),
                        optString("room"), optString("key"), optBoolean("want"), optBoolean("up"),
                    )
                }
            }
        }
    }
}

/** What ProveDelivery measured: bytes that actually arrived, and the path that carried them. */
data class Proof(
    val ok: Boolean,
    val bytes: Long,
    val ms: Long,
    val firstByteMs: Long,
    val path: String,
    val rail: String,
    val error: String,
) {
    companion object {
        fun parse(json: String): Proof = JSONObject(json).run {
            Proof(
                optBoolean("ok"), optLong("bytes"), optLong("ms"), optLong("first_byte_ms"),
                optString("path"), optString("rail"), optString("error"),
            )
        }
    }
}

data class Progress(val bytes: Long, val total: Long) {
    companion object {
        val NONE = Progress(0, 0)

        fun parse(json: String): Progress = JSONObject(json).run { Progress(optLong("bytes"), optLong("total")) }
    }
}

/**
 * A catalogue as fetched or pasted: [text] is what gets stored and started from. [source], from an import, is what
 * the app keeps and refreshes from: the link found in what was pasted, or the text itself.
 */
/** [provider]: what the provider said in the response headers, as the core's JSON, "" when nothing (see [app.vlessa.Provider]). */
data class Fetched(
    val ok: Boolean, val text: String, val paths: Int, val title: String, val error: String, val source: String = "", val provider: String = "",
) {
    companion object {
        fun parse(json: String): Fetched = JSONObject(json).run {
            Fetched(
                optBoolean("ok"), optString("text"), optInt("paths"), optString("title"), optString("error"), optString("source"),
                optJSONObject("provider")?.toString().orEmpty(),
            )
        }
    }
}

/** What [Core.reload] did: [changed] false when the catalogue has the same paths as the running one. */
data class Reloaded(val ok: Boolean, val changed: Boolean, val paths: Int, val error: String) {
    companion object {
        fun parse(json: String): Reloaded = JSONObject(json).run {
            Reloaded(optBoolean("ok"), optBoolean("changed"), optInt("paths"), optString("error"))
        }
    }
}

/** One flow's receipt, as the core recorded it. */
data class Receipt(
    val atMs: Long,
    val path: String,
    val end: String,
    val wireMs: Long,
    val firstByteMs: Long,
    val up: Long,
    val down: Long,
    val durMs: Long,
    val dst: String,
    val explore: Boolean,
    /** The breaker's block signature (reset, handshake, blackhole, throttle); empty when nothing blocked the flow. */
    val sig: String,
) {
    companion object {
        fun parse(o: JSONObject) = Receipt(
            o.optLong("at_ms"), o.optString("path"), o.optString("end"), o.optLong("wire_ms", -1),
            o.optLong("first_byte_ms", -1), o.optLong("up"), o.optLong("down"), o.optLong("dur_ms"),
            o.optString("dst"), o.optBoolean("explore"), o.optString("sig"),
        )
    }
}

data class PathState(
    val id: String,
    val rail: String,
    val server: String,
    val leader: Boolean,
    val delivMean: Double,
    val receipts: Int,
    val p90FirstByteMs: Long,
    val tripped: String,
    /** How long the breaker still avoids this path as a primary. */
    val trippedLeftMs: Long,
    /** Receipts the breaker counts as served (first byte, no block signature) and as blocked; the rest closed before any answer. */
    val served: Int,
    val blocked: Int,
    /** A hosted path whose call is down. */
    val asleep: Boolean = false,
    /** Bytes the path carried this session, running flows and UDP included. */
    val upBytes: Long = 0,
    val downBytes: Long = 0,
    /** ISO country the catalogue says the path comes out in ("" when it did not say); shown, never used to choose. */
    val exit: String = "",
    /**
     * At what volume the path's flows and shared connections ended on this network, as the core counts them by the
     * steps of its ladder (flow_reset, flow_stall, flow_ended, conn_ours, conn_fin, conn_reset, conn_dead); empty
     * with a core that does not count. For the journal, never used to choose.
     */
    val vol: Map<String, List<Int>> = emptyMap(),
    /**
     * How soon the path's flows had their answer: the median from dial to first byte over the last half hour, of
     * [answerN] flows (0 and 0 when none answered, or with a core that does not say), and the download rate while
     * bytes flowed (0 until measured). For the journal, never used to choose.
     */
    val answerMs: Long = 0,
    val answerN: Int = 0,
    val goodputBps: Long = 0,
    /** A kilbond path's legs as the core counts them ({leg, d, u, drop, back, fail}); null for other paths. Journal only. */
    val bond: JSONArray? = null,
) {
    companion object {
        fun parse(o: JSONObject) = PathState(
            o.optString("id"), o.optString("rail"), o.optString("server"), o.optBoolean("leader"),
            o.optDouble("deliv_mean", 0.0), o.optInt("receipts"), o.optLong("p90_first_byte_ms"),
            o.optString("tripped"), o.optLong("tripped_left_ms"), o.optInt("served"), o.optInt("blocked"),
            o.optBoolean("asleep"), o.optLong("up_bytes"), o.optLong("down_bytes"), o.optString("exit"),
            o.optJSONObject("vol")?.let { v ->
                v.keys().asSequence().mapNotNull { k -> v.optJSONArray(k)?.let { a -> k to List(a.length()) { a.optInt(it) } } }.toMap()
            }.orEmpty(),
            o.optLong("answer_ms"), o.optInt("answer_n"), o.optLong("goodput_bps"),
            o.optJSONArray("bond")?.takeIf { it.length() > 0 },
        )
    }
}

/**
 * [served] and [blocked]: the session's receipts on every network, the core's own probes left out (-1: not said);
 * [slept], those of flows the phone slept through, in neither. [drops]: receipts the brain did not hold against a
 * path, by why (sleep, blocked, netchange, netdown, dst).
 */
data class Status(
    val leader: String,
    val flows: Long,
    val paths: List<PathState>,
    val recent: List<Receipt>,
    val served: Long = -1,
    val blocked: Long = -1,
    val slept: Long = -1,
    val drops: Map<String, Long> = emptyMap(),
    /** The core sees a white-list network; bare vkturn paths may lead there now ([vkOpen]). Journal only. */
    val white: Boolean = false,
    val vkOpen: Boolean = false,
) {
    companion object {
        val EMPTY = Status("", 0, emptyList(), emptyList())

        fun parse(json: String): Status {
            val o = JSONObject(json)
            if (!o.has("paths")) return EMPTY
            return Status(
                o.optString("leader"),
                o.optLong("flows"),
                o.optJSONArray("paths").objects().map(PathState::parse),
                o.optJSONArray("recent_receipts").objects().map(Receipt::parse),
                o.optLong("served", -1),
                o.optLong("blocked", -1),
                o.optLong("slept", -1),
                o.optJSONObject("drops")?.let { d -> d.keys().asSequence().associateWith { d.optLong(it) } }.orEmpty(),
                o.optBoolean("white"),
                o.optBoolean("vk_open"),
            )
        }

        private fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
    }
}
