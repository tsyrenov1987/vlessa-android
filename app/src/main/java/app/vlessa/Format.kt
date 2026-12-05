package app.vlessa

import android.content.res.Resources
import java.text.NumberFormat

/** The design code's numbers: one decimal below ten, none from ten up, a trailing zero dropped, the locale's separator. */
private fun Resources.num(v: Double, decimals: Int): String =
    NumberFormat.getNumberInstance(configuration.locales[0]).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = decimals
        isGroupingUsed = false
    }.format(v)

private fun Resources.scaled(v: Double) = num(v, if (v < 10) 1 else 0)

/** Bytes by steps of 1024, as Provider counts a plan's gigabytes, written the way people write them: KB, MB, GB. */
fun Resources.bytes(n: Long): String = when {
    n < 1024 -> getString(R.string.unit_b, n.toString())
    n < 1024 * 1024 -> getString(R.string.unit_kb, scaled(n / 1024.0))
    n < 1024L * 1024 * 1024 -> getString(R.string.unit_mb, scaled(n / (1024.0 * 1024.0)))
    else -> getString(R.string.unit_gb, scaled(n / (1024.0 * 1024.0 * 1024.0)))
}

fun Resources.millis(ms: Long): String =
    if (ms < 1000) getString(R.string.unit_ms, ms.toString()) else getString(R.string.unit_s, num(ms / 1000.0, 1))

