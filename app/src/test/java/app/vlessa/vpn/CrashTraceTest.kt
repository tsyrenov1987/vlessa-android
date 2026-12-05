package app.vlessa.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class CrashTraceTest {
    /** Just enough protobuf writing to build a tombstone (tombstone.proto field numbers). */
    private class Msg {
        private val out = ByteArrayOutputStream()

        private fun varint(v: Long) {
            var x = v
            while (x and 0x7fL.inv() != 0L) {
                out.write(((x and 0x7f) or 0x80).toInt())
                x = x ushr 7
            }
            out.write(x.toInt())
        }

        fun num(field: Int, v: Long) = apply { varint((field shl 3).toLong()); varint(v) }
        fun str(field: Int, v: String) = bytes(field, v.toByteArray())
        fun msg(field: Int, m: Msg) = bytes(field, m.bytes())
        fun fixed64(field: Int) = apply { varint((field shl 3 or 1).toLong()); out.write(ByteArray(8)) }
        private fun bytes(field: Int, b: ByteArray) = apply { varint((field shl 3 or 2).toLong()); varint(b.size.toLong()); out.write(b) }
        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun frame(relPc: Long, file: String, fn: String = "", off: Long = 0) =
        Msg().num(1, relPc).num(2, 0x7f00000000 + relPc).also { if (fn.isNotEmpty()) it.str(4, fn).num(5, off) }
            .str(6, file).str(8, "0123456789abcdef")

    private fun thread(id: Long, name: String, vararg frames: Msg) =
        Msg().num(1, id).str(2, name).msg(3, Msg().str(1, "x0").num(2, 0x1234)).also { t -> frames.forEach { t.msg(4, it) } }
            .msg(5, Msg().str(1, "sp"))

    private fun tombstone(abort: String = "") = Msg()
        .num(1, 1).str(2, "google/device:14/ABC/123:user/release-keys").num(5, 4242).num(6, 4250).num(7, 10123)
        .str(9, "app.vlessa")
        .msg(10, Msg().num(1, 6).str(2, "SIGABRT").num(3, -6L).str(4, "SI_TKILL").num(5, 1).num(8, 0))
        .also { if (abort.isNotEmpty()) it.str(14, abort) }
        .msg(15, Msg().str(1, "null pointer dereference"))
        .msg(16, Msg().num(1, 4242).msg(2, thread(4242, "app.vlessa", frame(0x100, "/apex/com.android.runtime/lib64/bionic/libc.so", "epoll_wait", 8))))
        .msg(16, Msg().num(1, 4250).msg(2, thread(4250, "hev-task",
            frame(0x5e2a4, "/apex/com.android.runtime/lib64/bionic/libc.so", "abort", 164),
            frame(0x1a2b3c, "/data/app/~~Xy==/app.vlessa-Ab==/lib/arm64/libgojni.so"),
            frame(0x4410, "/data/app/~~Xy==/app.vlessa-Ab==/lib/arm64/libhev-socks5-tunnel.so", "hev_task_io_yielder", 52),
        )))
        .msg(17, Msg().num(1, 0x7f0000).num(2, 0x7f1000).str(7, "/data/app/~~Xy==/app.vlessa-Ab==/lib/arm64/libgojni.so"))
        .msg(18, Msg().str(1, "main").msg(2, Msg().str(5, "GoLog").str(6, "dial tcp 203.0.113.7:443 to speed.cloudflare.com")))
        .msg(19, Msg().num(1, 42).str(2, "socket:[12345]"))
        .fixed64(99)
        .bytes()

    @Test
    fun aTombstoneGivesTheSignalAndTheCrashingThreadsFramesOnly() {
        val t = CrashTrace.tombstone(tombstone(abort = "FORTIFY: pthread_mutex_lock called on a destroyed mutex"))
        assertEquals("SIGABRT SI_TKILL", t.getString("sig"))
        assertEquals("hev-task", t.getString("thr"))
        assertEquals("null pointer dereference", t.getString("cause"))
        assertEquals("FORTIFY: pthread_mutex_lock called on a destroyed mutex", t.getString("abort"))
        val bt = t.getJSONArray("bt")
        assertEquals(3, bt.length())
        assertEquals("libc.so+0x5e2a4 abort+164", bt.getString(0))
        assertEquals("libgojni.so+0x1a2b3c", bt.getString(1))
        assertEquals("libhev-socks5-tunnel.so+0x4410 hev_task_io_yielder+52", bt.getString(2))
        assertFalse(t.has("fault"))
        // The log lines, the maps, the open files, the paths of the app's directory never leave the phone.
        val all = t.toString()
        for (no in listOf("203.0.113.7", "cloudflare", "GoLog", "socket:", "~~Xy", "/data/app", "google/device", "epoll_wait")) {
            assertFalse(no, all.contains(no))
        }
    }

    @Test
    fun aFaultAddressSaysOnlyWhetherItWasNull() {
        val pb = Msg().num(6, 7).msg(10, Msg().num(1, 11).str(2, "SIGSEGV").str(4, "SEGV_MAPERR").num(8, 1).num(9, 0x18)).bytes()
        val t = CrashTrace.tombstone(pb)
        assertEquals("SIGSEGV SEGV_MAPERR", t.getString("sig"))
        assertEquals("near_null", t.getString("fault"))
        val far = Msg().msg(10, Msg().str(2, "SIGSEGV").num(8, 1).num(9, 0x7f12345678)).bytes()
        assertEquals("addr", CrashTrace.tombstone(far).getString("fault"))
    }

    @Test
    fun whatIsNotATombstoneGivesNothing() {
        assertEquals(0, CrashTrace.tombstone(ByteArray(0)).length())
        assertEquals(0, CrashTrace.tombstone("----- pid 123 at 2026 -----\nCmd line: app.vlessa".toByteArray()).length())
        assertEquals(0, CrashTrace.tombstone(byteArrayOf(0x0a, 0x7f, 1, 2)).length()) // a length past the end
    }

    private val goPanic = """
        panic: runtime error: invalid memory address or nil pointer dereference [recovered]
        [signal SIGSEGV: segmentation violation code=0x1 addr=0x18 pc=0x7b1c2d]

        goroutine 412 gp=0x40001a2c40 m=7 mp=0x4000500808 [running]:
        panic({0x8a2b40?, 0x10f5e60?})
        	runtime/panic.go:860 +0x12c
        runtime.panicmem(...)
        	runtime/panic.go:262
        runtime.sigpanic()
        	runtime/signal_unix.go:925 +0x36c
        github.com/tsyrenov1987/farvater-core/switchboard.(*flow).serve(0x4000b8e000, {0x9c1e28, 0x4000a10000})
        	github.com/tsyrenov1987/farvater-core/switchboard/flow.go:188 +0x2a4
        golang.org/x/net/http2.(*ClientConn).roundTrip(0x4000c00000, 0x4000d00000, 0x0)
        	golang.org/x/net@v0.40.0/http2/transport.go:1301 +0x1c
        created by github.com/tsyrenov1987/farvater-core/switchboard.(*Switchboard).handle in goroutine 88
        	github.com/tsyrenov1987/farvater-core/switchboard/switchboard.go:612 +0x88

        goroutine 1 gp=0x40000021c0 m=nil [select, 3 minutes]:
        github.com/tsyrenov1987/farvater-core/mobile.Start(...)
        	github.com/tsyrenov1987/farvater-core/mobile/mobile.go:140 +0x10
    """.trimIndent().replace("        \t", "\t")

    @Test
    fun aGoPanicGivesItsLineAndTheDyingGoroutinesFunctions() {
        val p = CrashTrace.goPanic(goPanic)!!
        assertEquals("panic: runtime error: invalid memory address or nil pointer dereference [recovered]", p.getString("msg"))
        val trace = p.getJSONArray("trace")
        assertEquals(3, trace.length())
        assertEquals("switchboard.(*flow).serve flow.go:188", trace.getString(0))
        assertEquals("golang.org/x/net/http2.(*ClientConn).roundTrip transport.go:1301", trace.getString(1))
        assertEquals("by switchboard.(*Switchboard).handle switchboard.go:612", trace.getString(2))
        assertFalse(p.toString().contains("0x4000b8e000"))
        assertFalse(p.toString().contains("mobile.Start")) // another goroutine
    }

    @Test
    fun aFatalErrorIsAPanicToo() {
        val p = CrashTrace.goPanic("fatal error: concurrent map writes\n\ngoroutine 9 [running]:\ninternal/runtime/maps.fatal({0x1, 0x2})\n\truntime/panic.go:1046 +0x20\ngithub.com/tsyrenov1987/farvater-core/brain.(*Brain).Observe(0x40)\n\tgithub.com/tsyrenov1987/farvater-core/brain/brain.go:790 +0x40\n")!!
        assertEquals("fatal error: concurrent map writes", p.getString("msg"))
        assertEquals("brain.(*Brain).Observe brain.go:790", p.getJSONArray("trace").getString(0))
        assertNull(CrashTrace.goPanic(""))
        assertNull(CrashTrace.goPanic("hello\nworld"))
    }

    @Test
    fun addressesAndNamesInAMessageAreMasked() {
        assertEquals(
            "panic: dial tcp <ip>:443: connect to <name> failed, [<ip>]:8443",
            CrashTrace.mask("panic: dial tcp 203.0.113.7:443: connect to speed.cloudflare.com failed, [2001:db8::1]:8443"),
        )
        assertEquals("panic: bad frame in flow.go and libgojni.so", CrashTrace.mask("panic: bad frame in flow.go and libgojni.so"))
        assertTrue(CrashTrace.mask("example.org").startsWith("<name>"))
    }
}
