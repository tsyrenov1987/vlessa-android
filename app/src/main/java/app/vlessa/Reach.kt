package app.vlessa

import app.vlessa.core.Proof
import java.net.URI

/**
 * "Does this service answer through the VPN": one small page per service, fetched by the core through the
 * running tunnel. An answer says the site is reachable from the exit; it says nothing about signing in.
 */
object Reach {
    /** [accepted]: codes besides 2xx that mean the service answered as it should (an API asking for a key). */
    data class Service(val id: String, val name: String, val url: String, val accepted: Set<Int> = emptySet())

    enum class Verdict {
        /** The service answered as expected. */
        ANSWERS,

        /** The service answered, and refused this exit: 403 or 451. */
        REFUSED,

        /** Some other HTTP answer. */
        CODE,

        /** Nothing came back: a timeout, a reset, a name that does not resolve. */
        SILENT,

        /** The core is not running, so nothing was asked. */
        OFF,
    }

    data class Result(val verdict: Verdict, val code: Int, val ms: Long, val rail: String)

    /** Small pages only: a robots.txt or an API's refusal weighs a few kilobytes, a home page hundreds. */
    val services = listOf(
        Service("youtube", "YouTube", "https://www.youtube.com/generate_204"),
        Service("instagram", "Instagram", "https://www.instagram.com/robots.txt"),
        Service("whatsapp", "WhatsApp", "https://web.whatsapp.com/robots.txt"),
        Service("telegram", "Telegram", "https://telegram.org/"),
        // Without a key both APIs say 401 where they serve, and 403 where they do not serve the country.
        Service("chatgpt", "ChatGPT", "https://api.openai.com/v1/models", setOf(401)),
        Service("claude", "Claude", "https://api.anthropic.com/v1/models", setOf(401)),
        Service("tiktok", "TikTok", "https://www.tiktok.com/robots.txt"),
        Service("x", "X", "https://x.com/robots.txt"),
        Service("facebook", "Facebook", "https://www.facebook.com/robots.txt"),
        Service("discord", "Discord", "https://discord.com/api/v10/gateway"),
    )

    private val http = Regex("""^HTTP (\d{3})$""")

    fun judge(accepted: Set<Int>, p: Proof): Result {
        val code = if (p.ok) 200 else http.find(p.error)?.groupValues?.get(1)?.toInt() ?: 0
        val verdict = when {
            p.ok || code in accepted -> Verdict.ANSWERS
            code == 403 || code == 451 -> Verdict.REFUSED
            code != 0 -> Verdict.CODE
            p.error == "not running" -> Verdict.OFF
            else -> Verdict.SILENT
        }
        return Result(verdict, code, p.ms, p.rail)
    }

    /** What the user typed, as the https address to ask; null when it is not a site's address. */
    fun address(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val url = when {
            text.startsWith("https://", ignoreCase = true) -> text
            text.startsWith("http://", ignoreCase = true) -> "https://" + text.substring(7)
            "://" in text -> return null
            else -> "https://$text"
        }
        val host = runCatching { URI(url).host }.getOrNull() ?: return null
        return url.takeIf { '.' in host && !host.startsWith('.') && !host.endsWith('.') }
    }
}
