package app.vlessa.vpn

import android.util.Log
import app.vlessa.BuildConfig
import app.vlessa.core.Core
import app.vlessa.core.Hosted
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs the olcRTC calls the core wants up ([Core.hosted]), each as olcRTC's own program in a process of its own: a
 * crash in it cannot take the tunnel down. The app is outside its own VPN, so a call's connections go out directly.
 * A call is up once a request through its door has come back; then the core gets the door. The core loses it when
 * the call stops carrying (two checks a minute apart fail) or the program ends; while the core still wants the
 * call, the program is started again.
 */
class OlcHost(private val exe: File, private val dir: File, private val scope: CoroutineScope) {
    private class Call(val sig: String) {
        lateinit var job: Job
        @Volatile var proc: Process? = null
    }

    private val calls = HashMap<String, Call>()
    private var stopped = false

    init {
        dir.mkdirs()
        reap()
    }

    /** Brings the calls to what the core wants: those of [paths] it wants up, the rest down. [dns] is the network's
     *  resolver; when it changes the calls start again (a Wi-Fi router's resolver means nothing on mobile data). */
    @Synchronized
    fun sync(paths: List<Hosted>, dns: String) {
        if (stopped) return // a poll that was under way when the tunnel stopped
        val want = paths.filter { it.want }.associateBy { it.id }
        calls.entries.removeAll { (id, call) ->
            (want[id]?.let { sig(it, dns) } != call.sig).also { if (it) end(call) }
        }
        for ((id, p) in want) {
            if (id in calls) continue
            val call = Call(sig(p, dns))
            call.job = scope.launch { run(p, dns, call) }
            calls[id] = call
        }
    }

    @Synchronized
    fun stopAll() {
        stopped = true
        calls.values.forEach(::end)
        calls.clear()
    }

    /** SIGTERM first: olcRTC then leaves its room, which otherwise keeps a ghost of it for minutes. */
    private fun end(call: Call) {
        call.job.cancel()
        call.proc?.destroy()
    }

    private fun sig(p: Hosted, dns: String) = listOf(p.provider, p.transport, p.options, p.room, p.key, dns).joinToString("\n")

    private suspend fun run(p: Hosted, dns: String, call: Call) {
        var failed = 0
        while (true) {
            val carried = try {
                once(p, dns, call)
            } catch (e: IOException) {
                Log.w(TAG, "call ${p.id} did not start: ${e.message}")
                false
            }
            failed = if (carried) 0 else failed + 1
            delay(RESTART_MS[minOf(failed, RESTART_MS.size - 1)])
        }
    }

    /** One run of the program; true when the call carried. */
    private suspend fun once(p: Hosted, dns: String, call: Call): Boolean {
        val port = freePort()
        val user = token()
        val pass = token()
        // One file per run: a run that is still ending (the network changed) deletes its own, not its successor's.
        val config = File(dir, "call-$port.yaml")
        config.writeText(OlcConfig.yaml(p, port, user, pass, dns))
        val proc = try {
            ProcessBuilder(exe.path, config.path).directory(dir).redirectErrorStream(true).start()
        } catch (e: IOException) {
            config.delete()
            throw e
        }
        call.proc = proc
        val out = Output(proc.inputStream)
        var carried = false
        try {
            if (ready(out, port, user, pass)) {
                Core.setHostedEndpoint(p.id, port, user, pass)
                carried = true
                watch(out, port, user, pass)
            }
        } finally {
            if (carried) Core.setHostedEndpoint(p.id, 0, "", "")
            stop(proc)
            config.delete()
        }
        if (BuildConfig.DEBUG) Log.w(TAG, "call ${p.id} down, exit ${runCatching { proc.exitValue() }.getOrNull()}:\n${out.tail()}")
        return carried
    }

    /** Waits up to [READY_MS] for a request through the door to come back: the call is in its room and carries. */
    private suspend fun ready(out: Output, port: Int, user: String, pass: String): Boolean {
        val until = System.currentTimeMillis() + READY_MS
        while (System.currentTimeMillis() < until && !out.ended.isCompleted) {
            if (probe(port, user, pass)) return true
            delay(2_000)
        }
        return false
    }

    /** Returns when the program ends or two checks in a row find the call not carrying. */
    private suspend fun watch(out: Output, port: Int, user: String, pass: String) {
        var fails = 0
        while (fails < 2) {
            if (withTimeoutOrNull(CHECK_MS) { out.ended.await() } != null) return
            fails = if (probe(port, user, pass)) 0 else fails + 1
        }
    }

    private fun stop(proc: Process) {
        proc.destroy()
        if (!proc.waitFor(3, TimeUnit.SECONDS)) proc.destroyForcibly()
    }

    /** Ends the calls an earlier run of the app left behind when it died without stopping them. */
    private fun reap() {
        File("/proc").listFiles()?.forEach { d ->
            val pid = d.name.toIntOrNull() ?: return@forEach
            val cmd = runCatching { File(d, "cmdline").readText() }.getOrNull() ?: return@forEach
            if (cmd.startsWith(exe.path)) android.os.Process.sendSignal(pid, 15)
        }
        dir.listFiles { f -> f.name.endsWith(".yaml") }?.forEach { it.delete() }
    }

    /** Reads the program's output so it never blocks on a full pipe; debug builds keep the last lines. */
    private class Output(stream: InputStream) {
        val ended = CompletableDeferred<Unit>()
        private val lines = ArrayDeque<String>()

        init {
            thread(isDaemon = true, name = "olc-out") {
                runCatching {
                    stream.bufferedReader().forEachLine { line ->
                        if (BuildConfig.DEBUG) synchronized(lines) {
                            lines.addLast(line)
                            if (lines.size > 20) lines.removeFirst()
                        }
                    }
                }
                ended.complete(Unit)
            }
        }

        fun tail(): String = synchronized(lines) { lines.joinToString("\n") }
    }

    companion object {
        private const val TAG = "OlcHost"
        private const val READY_MS = 90_000L
        private const val CHECK_MS = 60_000L
        private const val PROBE_TIMEOUT_MS = 15_000
        private val RESTART_MS = longArrayOf(2_000, 5_000, 15_000, 30_000, 60_000)
        private val random = SecureRandom()

        /** The door's address as the call's config names it; Android's getLoopbackAddress() is ::1. */
        private val LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        private fun freePort(): Int = ServerSocket(0, 1, LOOPBACK).use { it.localPort }

        private fun token(): String = ByteArray(12).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        /** One request through the door: HEAD to 1.1.1.1:80 (an address: no name to resolve). Any HTTP answer means
         *  the call took it there and back. */
        private fun probe(port: Int, user: String, pass: String): Boolean = runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(LOOPBACK, port), 2_000)
                s.soTimeout = PROBE_TIMEOUT_MS
                val o = s.getOutputStream()
                val i = s.getInputStream()
                o.write(byteArrayOf(5, 1, 2))
                if (i.readN(2)[1] != 2.toByte()) return false
                o.write(byteArrayOf(1, user.length.toByte()) + user.toByteArray() + byteArrayOf(pass.length.toByte()) + pass.toByteArray())
                if (i.readN(2)[1] != 0.toByte()) return false
                o.write(byteArrayOf(5, 1, 0, 1, 1, 1, 1, 1, 0, 80))
                if (i.readN(10)[1] != 0.toByte()) return false // the bound address of an IPv4 target: 4 bytes
                o.write("HEAD / HTTP/1.1\r\nHost: 1.1.1.1\r\nConnection: close\r\n\r\n".toByteArray())
                String(i.readN(5)) == "HTTP/"
            }
        }.getOrDefault(false)

        private fun InputStream.readN(n: Int): ByteArray {
            val b = ByteArray(n)
            var got = 0
            while (got < n) {
                val r = read(b, got, n - got)
                if (r < 0) throw java.io.EOFException()
                got += r
            }
            return b
        }
    }
}
