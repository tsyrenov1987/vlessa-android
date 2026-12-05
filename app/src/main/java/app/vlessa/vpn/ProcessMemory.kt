package app.vlessa.vpn

import android.os.Debug
import app.vlessa.core.Core
import org.json.JSONObject

/**
 * The process's memory for the journal's summaries ([JournalEvents.sum]'s `mem`, in KiB, the keys the iOS app sends):
 * `fp` its PSS now and `peak` the most since the tunnel came up, `go` the Go runtime's share now and `peak_go` its
 * share at the peak. Android kills the process as it grows (the journal's `exit` with `low_memory`), so the summaries
 * say how big it got and whether it was the core or the rest that grew.
 */
internal object ProcessMemory {
    private var peakKb = 0L
    private var peakGoKb = 0L

    /** The tunnel came up: the peak is this session's. */
    @Synchronized
    fun reset() {
        peakKb = 0
        peakGoKb = 0
    }

    @Synchronized
    fun sample(): JSONObject {
        val pss = Debug.getPss()
        val go = runCatching { Core.memory().total }.getOrDefault(0L) / 1024
        if (pss > peakKb) {
            peakKb = pss
            peakGoKb = go
        }
        return JSONObject().put("fp", pss).put("peak", peakKb).put("go", go).put("peak_go", peakGoKb)
    }
}
