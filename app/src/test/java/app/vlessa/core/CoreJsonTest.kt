package app.vlessa.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Field names follow the JSON tags in farvater-core (switchboard.Status, mobile.proof). */
class CoreJsonTest {
    @Test
    fun parsesProof() {
        val p = Proof.parse("""{"ok":true,"bytes":262144,"ms":952,"first_byte_ms":575,"path":"p3","rail":"hy2"}""")
        assertTrue(p.ok)
        assertEquals(262144L, p.bytes)
        assertEquals(575L, p.firstByteMs)
        assertEquals("hy2", p.rail)
        assertEquals("", p.error)
    }

    @Test
    fun parsesStatus() {
        val s = Status.parse(
            """{"version":"0.1","leader":"p3","flows":7,
               "paths":[{"id":"p3","rail":"hy2","server":"example.net:443","leader":true,"deliv_mean":0.92,
                         "receipts":5,"p90_first_byte_ms":610,"tripped":"reset","tripped_left_ms":42000,"served":3,"blocked":1,
                         "asleep":true,"up_bytes":4096,"down_bytes":1048576}],
               "recent_receipts":[
                 {"at_ms":1,"path":"p3","end":"remote_fin","wire_ms":40,"first_byte_ms":300,"up":512,"down":40960,"dur_ms":900,"dst":"a.example","explore":true},
                 {"at_ms":2,"path":"p3","end":"timeout","wire_ms":-1,"first_byte_ms":-1,"up":512,"down":0,"dur_ms":5000,"dst":"b.example","sig":"handshake"}]}"""
        )
        assertEquals("p3", s.leader)
        assertEquals(0.92, s.paths.single().delivMean, 1e-9)
        assertEquals("reset", s.paths.single().tripped)
        assertEquals(42000L, s.paths.single().trippedLeftMs)
        assertEquals(3, s.paths.single().served)
        assertEquals(1, s.paths.single().blocked)
        assertTrue(s.paths.single().asleep)
        assertEquals(4096L, s.paths.single().upBytes)
        assertEquals(1048576L, s.paths.single().downBytes)
        assertEquals("", s.recent[0].sig)
        assertTrue(s.recent[0].explore)
        assertEquals(40L, s.recent[0].wireMs)
        assertEquals("handshake", s.recent[1].sig)
        assertEquals(-1L, s.recent[1].wireMs)
    }

    @Test
    fun parsesProgress() {
        assertEquals(Progress(5516, 262144), Progress.parse("""{"bytes":5516,"total":262144}"""))
    }

    @Test
    fun parsesImport() {
        val f = Fetched.parse("""{"ok":true,"source":"https://sub.example.com/s/abc","text":"dmxlc3M6Ly8=","paths":2,"title":"t"}""")
        assertEquals("https://sub.example.com/s/abc", f.source)
        assertEquals(2, f.paths)
        assertEquals("", Fetched.parse("""{"ok":false,"error":"catalogue: HTTP 404"}""").source)
    }

    @Test
    fun stoppedCoreIsEmpty() {
        assertEquals(Status.EMPTY, Status.parse("{}"))
    }
}
