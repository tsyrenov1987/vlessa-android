package app.vlessa.vpn

import app.vlessa.core.Hosted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OlcConfigTest {
    private val call = Hosted(
        id = "o", provider = "wbstream", transport = "vp8channel", options = "", room = "room-'1",
        key = "d823fa01cb3e0609b67322f7cf984c4ee2e4ce2e294936fc24ef38c9e59f4799", want = true, up = false,
    )

    @Test
    fun clientOfTheRoomBehindALockedLoopbackDoor() {
        assertEquals(
            """
            |mode: cnc
            |auth:
            |  provider: 'wbstream'
            |room:
            |  id: 'room-''1'
            |crypto:
            |  key: 'd823fa01cb3e0609b67322f7cf984c4ee2e4ce2e294936fc24ef38c9e59f4799'
            |net:
            |  transport: 'vp8channel'
            |  dns: '10.0.0.1:53'
            |socks:
            |  host: '127.0.0.1'
            |  port: 43210
            |  user: 'u1'
            |  pass: 'p1'
            |""".trimMargin(),
            OlcConfig.yaml(call, 43210, "u1", "p1", "10.0.0.1:53"),
        )
    }

    @Test
    fun linkParametersBecomeTheirYamlFields() {
        val y = OlcConfig.yaml(
            call.copy(transport = "videochannel", options = "video-codec=tile&vp8-fps=25&video-w=640&nope=1&video-h=6:6"),
            1, "u", "p", "10.0.0.1:53",
        )
        assertTrue(y.endsWith("  pass: 'p'\nvideo:\n  codec: tile\n  width: 640\nvp8:\n  fps: 25\n"))
        assertFalse("unknown keys and odd values stay out", y.contains("nope") || y.contains("height"))
    }

    @Test
    fun hostedPathsFromTheCore() {
        val h = Hosted.parseAll(
            """[{"id":"o","kind":"olcrtc","provider":"wbstream","transport":"vp8channel","options":"vp8-fps=25",""" +
                """"room":"r","key":"k","want":true,"up":false}]""",
        )
        assertEquals(listOf(Hosted("o", "wbstream", "vp8channel", "vp8-fps=25", "r", "k", want = true, up = false)), h)
        assertEquals(emptyList<Hosted>(), Hosted.parseAll("[]"))
    }
}
