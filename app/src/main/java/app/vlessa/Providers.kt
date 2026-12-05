package app.vlessa

import java.net.HttpURLConnection
import org.json.JSONObject

/**
 * "Where to get a catalogue": the providers come from our site, as in Vlessa, so the app itself names none and the
 * list changes without a release. An empty or broken file means the menu has no such item.
 */
object Providers {
    const val URL = "https://ntsautosiga.com/vlessa/providers.json"

    class Item(val name: String, val description: String, val url: String)

    /** The list and the address for services that want a place in it. */
    class Listing(val items: List<Item>, val contact: String?)

    /** Blocking; null when the file did not come. */
    fun fetch(): String? = runCatching {
        val c = java.net.URL(URL).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** [lang]: "ru", or anything else for the English text (the Russian one when there is none). */
    fun parse(json: String, lang: String): Listing {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return Listing(emptyList(), null)
        val arr = o.optJSONArray("providers")
        val items = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val p = arr?.optJSONObject(i) ?: return@mapNotNull null
            val name = p.optString("name").trim().take(40)
            val url = p.optString("url").trim()
            // Only https: the file is ours, but the link leaves for the browser.
            if (name.isEmpty() || !url.startsWith("https://")) return@mapNotNull null
            val ru = p.optString("ru").trim()
            val en = p.optString("en").trim()
            Item(name, (if (lang == "ru") ru else en.ifEmpty { ru }).take(200), url)
        }
        val contact = o.optString("contact").trim().takeIf { Regex("^[^@\\s]+@[^@\\s]+\\.[a-z]{2,}$").matches(it) }
        return Listing(items, contact)
    }
}
