package app.vlessa

/**
 * Provider-specific access codes. The public build knows none: every input is taken as a subscription link or
 * server keys, and a link is fetched as it is, with no mirrors.
 */
object AccessCode {
    fun link(input: String): String? = null

    fun mirrors(url: String): List<String> = listOf(url)

    fun settled(error: String): Boolean = false

    fun settled(url: String, error: String): Boolean = false

    fun refused(source: String, error: String): Boolean = false

    fun signedMirrors(url: String, doors: () -> List<String>, tried: List<String>): List<String> = emptyList()

    /** Fetches [url] with [get]. Same shape as the provider build, so the callers stay unchanged. */
    @Suppress("UNUSED_PARAMETER")
    inline fun <T> walk(url: String, ok: (T) -> Boolean, error: (T) -> String, noinline doors: () -> List<String>, get: (String) -> T): T =
        get(url)

    fun telling(error: String): Boolean = "no supported paths" in error

    fun kept(url: String, fetchedFrom: String): String = fetchedFrom
}
