package app.vlessa.vpn

import org.json.JSONArray
import org.json.JSONObject

/**
 * Where a crash happened, for the journal: what Android's tombstone says about a native crash, and what the Go
 * runtime printed when the core died of a panic. Only the code is named (signal, message, function names); the
 * tombstone's memory, registers, maps, open files and log lines stay on the phone, and an address in a message
 * is masked.
 */
internal object CrashTrace {
    private const val FRAMES = 16
    private const val FRAME_CHARS = 96

    /**
     * The fields a native crash adds to its "exit" event, from the tombstone (tombstone.proto, which
     * ApplicationExitInfo.getTraceInputStream returns on Android 12+): "sig" (signal and code), "fault" (whether
     * there was a fault address and if it was null), "abort", "cause", "thr" (the crashing thread) and "bt" (its
     * frames, "lib.so+0x… function+offset"). Empty when [pb] is not a tombstone.
     */
    fun tombstone(pb: ByteArray): JSONObject {
        val out = JSONObject()
        var tid = -1L
        var signal: Pb.Range? = null
        var abort = ""
        var cause = ""
        val threads = ArrayList<Pb.Range>()
        runCatching {
            Pb(pb).fields { f, r ->
                when (f) {
                    6 -> tid = r.varint
                    10 -> signal = r
                    14 -> abort = r.string()
                    15 -> if (cause.isEmpty()) Pb(pb, r).fields { cf, cr -> if (cf == 1) cause = cr.string() }
                    16 -> Pb(pb, r).fields { mf, mr -> if (mf == 2) threads += mr }
                }
            }
        }
        signal?.let { s ->
            var name = ""
            var code = ""
            var hasFault = false
            var fault = 0L
            runCatching {
                Pb(pb, s).fields { f, r ->
                    when (f) {
                        2 -> name = r.string()
                        4 -> code = r.string()
                        8 -> hasFault = r.varint != 0L
                        9 -> fault = r.varint
                    }
                }
            }
            if (name.isNotEmpty()) out.put("sig", "$name $code".trim().take(48))
            if (hasFault) out.put("fault", if (fault == 0L) "null" else if (fault in 1 until 4096) "near_null" else "addr")
        }
        if (abort.isNotEmpty()) out.put("abort", mask(abort).take(160))
        if (cause.isNotEmpty()) out.put("cause", mask(cause).take(120))
        for (t in threads) {
            var id = -1L
            var name = ""
            val frames = ArrayList<String>()
            runCatching {
                Pb(pb, t).fields { f, r ->
                    when (f) {
                        1 -> id = r.varint
                        2 -> name = r.string()
                        4 -> if (frames.size < FRAMES) frame(pb, r)?.let(frames::add)
                    }
                }
            }
            if (id != tid) continue
            if (name.isNotEmpty()) out.put("thr", name.take(32))
            if (frames.isNotEmpty()) out.put("bt", JSONArray(frames))
            break
        }
        return out
    }

    /** One backtrace frame: the library by its file name only, the offset in it, and the function if it has one. */
    private fun frame(pb: ByteArray, r: Pb.Range): String? {
        var relPc = 0L
        var fn = ""
        var fnOff = 0L
        var file = ""
        Pb(pb, r).fields { f, v ->
            when (f) {
                1 -> relPc = v.varint
                4 -> fn = v.string()
                5 -> fnOff = v.varint
                6 -> file = v.string()
            }
        }
        if (file.isEmpty() && relPc == 0L) return null
        val lib = file.substringAfterLast('/').ifEmpty { "?" }
        val at = "$lib+0x${java.lang.Long.toHexString(relPc)}"
        return (if (fn.isEmpty()) at else "$at $fn+$fnOff").take(FRAME_CHARS)
    }

    /**
     * What the Go runtime printed when the core died (SetCrashFile): "msg", its first line ("panic: …",
     * "fatal error: …"), and "trace", the functions of the goroutine that died, outside the runtime, with the
     * file and line in the core. Null when [text] is not such a report.
     */
    fun goPanic(text: String): JSONObject? {
        val lines = text.lineSequence().take(4000).toList()
        val first = lines.indexOfFirst { it.isNotBlank() }.takeIf { it >= 0 } ?: return null
        val msg = lines[first].trim()
        if (!msg.startsWith("panic:") && !msg.startsWith("fatal error:") && !msg.startsWith("fatal ")) return null
        val trace = ArrayList<String>()
        var i = lines.indexOfFirst { it.startsWith("goroutine ") }
        if (i >= 0) {
            i++
            while (i < lines.size && lines[i].isNotBlank() && trace.size < FRAMES) {
                val fn = lines[i]
                val loc = lines.getOrNull(i + 1)?.takeIf { it.startsWith("\t") }
                i += if (loc != null) 2 else 1
                if (fn.startsWith("\t")) continue
                val created = fn.startsWith("created by ")
                val name = fn.removePrefix("created by ").substringBefore(" in goroutine").let(::funcName)
                if (!created && (name.startsWith("runtime.") || name.startsWith("internal/") || name == "panic")) continue
                val where = loc?.trim()?.substringBefore(" +0x")?.substringAfterLast('/').orEmpty()
                trace += ((if (created) "by " else "") + name + (if (where.isEmpty()) "" else " $where")).take(FRAME_CHARS)
            }
        }
        return JSONObject().put("msg", mask(msg).take(160)).put("trace", JSONArray(trace))
    }

    /** "github.com/tsyrenov1987/farvater-core/switchboard.(*flow).serve(0x4000…, …)" → "switchboard.(*flow).serve". */
    private fun funcName(line: String): String =
        line.substring(0, argsStart(line)).removePrefix("github.com/tsyrenov1987/farvater-core/")

    /** Where the argument list of a Go frame line begins: the last "(" that is not part of a receiver "(*T)". */
    private fun argsStart(line: String): Int {
        if (!line.endsWith(")")) return line.length
        var depth = 0
        for (k in line.indices.reversed()) {
            when (line[k]) {
                ')' -> depth++
                '(' -> if (--depth == 0) return k
            }
        }
        return line.length
    }

    private val IP4 = Regex("\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b")
    private val IP6 = Regex("(?<![0-9A-Za-z:])(?:[0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}(?![0-9A-Za-z:])")
    private val NAME = Regex("\\b[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.([A-Za-z]{2,24})\\b")
    private val CODE_EXT = setOf("so", "go", "kt", "java", "cc", "cpp", "rs")

    /** Addresses and names out of a message: a crash text is about the code, never where the traffic went. */
    fun mask(s: String): String = s.replace(IP4, "<ip>")
        // An IPv6 address has a "::" or seven colons; "12:30:45" is a time.
        .replace(IP6) { m -> if ("::" in m.value || m.value.count { it == ':' } >= 7) "<ip>" else m.value }
        .replace(NAME) { m -> if (m.groupValues[1].lowercase() in CODE_EXT) m.value else "<name>" }

    /** A protobuf reader just big enough for tombstone.proto: fields of one message, nested ones as ranges. */
    private class Pb(private val b: ByteArray, private val from: Int = 0, private val to: Int = b.size) {
        constructor(b: ByteArray, r: Range) : this(b, r.start, r.end)

        class Range(private val b: ByteArray, val start: Int, val end: Int, val varint: Long) {
            fun string() = String(b, start, end - start, Charsets.UTF_8)
        }

        private var p = from

        private fun varint(): Long {
            var v = 0L
            var shift = 0
            while (true) {
                require(p < to && shift < 64)
                val x = b[p++].toInt() and 0xff
                v = v or ((x and 0x7f).toLong() shl shift)
                if (x < 0x80) return v
                shift += 7
            }
        }

        /** Calls [each] with the field number and its value: varints in [Range.varint], the rest as a byte range. */
        fun fields(each: (Int, Range) -> Unit) {
            while (p < to) {
                val key = varint()
                val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> each(field, Range(b, p, p, varint()))
                    1 -> { require(p + 8 <= to); p += 8 }
                    2 -> {
                        val n = varint()
                        require(n in 0..(to - p).toLong())
                        val r = Range(b, p, p + n.toInt(), 0)
                        p += n.toInt()
                        each(field, r)
                    }
                    5 -> { require(p + 4 <= to); p += 4 }
                    else -> throw IllegalArgumentException("wire type")
                }
            }
        }
    }
}
