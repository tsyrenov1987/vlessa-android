package app.vlessa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersTest {
    private val file = """{"version":1,"contact":"hello@ntsautosiga.com","providers":[
        {"name":"Provider","ru":"По-русски","en":"In English","url":"https://example.org/join?src=list"},
        {"name":"Plain","ru":"Только русский","url":"http://insecure.example"},
        {"name":"","ru":"x","url":"https://nameless.example"},
        {"name":"Ru only","ru":"Только русский","url":"https://ru.example"}]}"""

    @Test fun keepsOnlyNamedHttpsEntries() {
        val l = Providers.parse(file, "ru")
        assertEquals(listOf("Provider", "Ru only"), l.items.map { it.name })
        assertEquals("По-русски", l.items[0].description)
        assertEquals("hello@ntsautosiga.com", l.contact)
    }

    @Test fun englishFallsBackToRussian() {
        val l = Providers.parse(file, "en")
        assertEquals("In English", l.items[0].description)
        assertEquals("Только русский", l.items[1].description)
    }

    @Test fun brokenFileIsEmpty() {
        val l = Providers.parse("<html>", "ru")
        assertTrue(l.items.isEmpty())
        assertNull(l.contact)
        assertNull(Providers.parse("""{"contact":"not a mail"}""", "ru").contact)
    }
}
