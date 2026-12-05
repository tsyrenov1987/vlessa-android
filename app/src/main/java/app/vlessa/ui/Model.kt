package app.vlessa.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.vlessa.R
import app.vlessa.core.PathState
import app.vlessa.core.Receipt
import app.vlessa.core.Status
import java.util.Locale

/** How a flow ended, as its receipt row says it: the breaker's verdict, worded. */
enum class Ending { DELIVERED, CLOSED, RESET, HANDSHAKE, SILENCE, STALL, TIMEOUT }

fun Receipt.ending(): Ending = when (sig) {
    "" -> if (firstByteMs >= 0) Ending.DELIVERED else Ending.CLOSED
    "reset" -> Ending.RESET
    "handshake" -> Ending.HANDSHAKE
    "blackhole" -> Ending.SILENCE
    else -> if (end == "timeout") Ending.TIMEOUT else Ending.STALL // throttle: shaped after the first byte
}

/** The share of a path's receipts the breaker counts as served, among those with a verdict; null before any. */
fun PathState.servedShare(): Float? = (served + blocked).takeIf { it > 0 }?.let { served.toFloat() / it }

/** A path's standing, as its chip says it. Bypassing is always temporary. */
enum class Mood { LEADING, RESERVE, SCOUTING, BENCHED }

/** Scouting: the brain sent an exploration flow down the path within the last minute. */
fun Status.mood(p: PathState, nowMs: Long): Mood = when {
    p.leader -> Mood.LEADING
    p.tripped.isNotEmpty() -> Mood.BENCHED
    recent.any { it.path == p.id && it.explore && nowMs - it.atMs < 60_000 } -> Mood.SCOUTING
    else -> Mood.RESERVE
}

/**
 * The path's name on screen: its exit country with the flag when the catalogue gave one, else the catalogue's
 * label, or null when it only gave the address (the screen then says "Path N").
 */
fun PathState.label(locale: Locale = Locale.getDefault()): String? = when {
    exit.length == 2 && exit.all { it in 'A'..'Z' } ->
        exit.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("") + " " +
            Locale("", exit).getDisplayCountry(locale).ifEmpty { exit }
    id == server || id.startsWith("$server#") -> null
    else -> id
}

fun Status.railOf(path: String) = paths.firstOrNull { it.id == path }?.rail.orEmpty()

/** Transport names as the design code writes them. */
val RailNames = mapOf(
    "reality" to "Reality", "hy2" to "Hysteria 2", "xhttp" to "XHTTP",
    "ws" to "WebSocket", "grpc" to "gRPC", "tls" to "TLS", "kilvater" to "Kilvater", "ss" to "Shadowsocks",
)

/** Kinds of catalogue failure the screens explain in plain words. */
enum class CatalogueProblem { HTTP, HOST, TIMEOUT, TLS, NO_PATHS, PATH, FORMAT, CONNECT }

private val HttpStatus = Regex("HTTP (\\d{3})")

/** Classifies the core's error text (catalogue.Fetch/Parse, or Go's net/http); null when it is none of the known kinds. */
fun catalogueProblem(error: String): CatalogueProblem? = when {
    error.isEmpty() -> null
    HttpStatus.containsMatchIn(error) -> CatalogueProblem.HTTP
    "no such host" in error -> CatalogueProblem.HOST
    "timeout" in error || "deadline exceeded" in error -> CatalogueProblem.TIMEOUT
    "x509" in error || "tls:" in error || "certificate" in error -> CatalogueProblem.TLS
    "no supported paths" in error -> CatalogueProblem.NO_PATHS
    error.startsWith("path ") -> CatalogueProblem.PATH
    "neither JSON" in error || "empty catalogue" in error || "catalogue json" in error || error == "base64" -> CatalogueProblem.FORMAT
    "dial tcp" in error || "connection" in error || "EOF" in error || "unreachable" in error -> CatalogueProblem.CONNECT
    else -> null
}

/**
 * Why a catalogue didn't load or check, in plain words; null for an unknown error.
 * The raw text is never shown: it can carry the subscription link itself, and screenshots travel.
 */
@Composable
fun catalogueReason(error: String): String? = when (catalogueProblem(error)) {
    null -> null
    CatalogueProblem.HTTP -> when (val status = HttpStatus.find(error)!!.groupValues[1].toInt()) {
        // a provider's own answers about the code (see AccessCode.settled): said in words, not as a number.
        404 -> stringResource(R.string.reason_http_404)
        403 -> stringResource(R.string.reason_http_403)
        409 -> stringResource(R.string.reason_http_409)
        402 -> stringResource(R.string.reason_http_402)
        else -> stringResource(R.string.reason_http, status)
    }
    CatalogueProblem.HOST -> stringResource(R.string.reason_host)
    CatalogueProblem.TIMEOUT -> stringResource(R.string.reason_timeout)
    CatalogueProblem.TLS -> stringResource(R.string.reason_tls)
    CatalogueProblem.NO_PATHS -> stringResource(R.string.reason_no_paths)
    CatalogueProblem.PATH -> stringResource(R.string.reason_path)
    CatalogueProblem.FORMAT -> stringResource(R.string.reason_format)
    CatalogueProblem.CONNECT -> stringResource(R.string.reason_connect)
}
