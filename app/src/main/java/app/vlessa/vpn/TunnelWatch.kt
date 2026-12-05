package app.vlessa.vpn

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import app.vlessa.Prefs

/**
 * Brings the tunnel back after Android killed it while it ran. START_STICKY does not cover it: a maker's memory
 * cleaner (PeriodicCleaner, GarbageClean in the journal) ends the process and Android does not start the
 * service again, so the person stays without the tunnel until they open the app. While the tunnel is meant to be on
 * ([Prefs.liveSince]) this job looks about once a minute, and starts the service when the process came back without it.
 *
 * Android runs a periodic job at most every 15 minutes, and the journal showed people 8 to 14 minutes without the
 * tunnel after a kill (11.11). So two one-shot jobs pass the watch to each other a minute apart ([SOON_A], [SOON_B]:
 * a job that schedules its own id while it runs gets stopped), and the periodic job stays behind them in case the
 * chain breaks. While the tunnel runs a look costs nothing: the process is alive and only reads the state.
 *
 * Android 12+ lets the app start the service from the background only with battery optimisation off for it; with
 * it on, the start is refused and nothing changes. A cleaner that force-stops the app cancels the job as well.
 */
class TunnelWatch : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        VpnWidget.sync(this)
        if (Prefs(this).liveSince == 0L) {
            cancel(this)
            return false
        }
        when (params?.jobId) {
            SOON_A -> soon(this, SOON_B)
            SOON_B -> soon(this, SOON_A)
            else -> if (!pending(this, SOON_A) && !pending(this, SOON_B)) soon(this, SOON_A)
        }
        // In this process the service sets the state; Off is a process that came back without it.
        if (Tunnel.state.value == TunnelState.Off && VpnService.prepare(this) == null) {
            runCatching {
                startForegroundService(
                    Intent(this, FarvaterVpnService::class.java)
                        .setAction(FarvaterVpnService.ACTION_START)
                        .putExtra(FarvaterVpnService.EXTRA_BY, "watch")
                )
            }
        }
        return false
    }

    override fun onStopJob(params: JobParameters?) = false

    companion object {
        private const val JOB_ID = 7001
        private const val EVERY_MS = 15 * 60_000L
        private const val SOON_A = 7002
        private const val SOON_B = 7003
        private const val SOON_MS = 60_000L

        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (!pending(context, SOON_A) && !pending(context, SOON_B)) soon(context, SOON_A)
            if (js.getPendingJob(JOB_ID) != null) return
            runCatching {
                js.schedule(
                    JobInfo.Builder(JOB_ID, ComponentName(context, TunnelWatch::class.java))
                        .setPeriodic(EVERY_MS)
                        .build()
                )
            }
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.run {
                cancel(JOB_ID)
                cancel(SOON_A)
                cancel(SOON_B)
            }
        }

        private fun pending(context: Context, id: Int) =
            context.getSystemService(JobScheduler::class.java)?.getPendingJob(id) != null

        /** The next look in about a minute, under the id that is not running now. */
        private fun soon(context: Context, id: Int) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            runCatching {
                js.schedule(
                    JobInfo.Builder(id, ComponentName(context, TunnelWatch::class.java))
                        .setMinimumLatency(SOON_MS)
                        .build()
                )
            }
        }
    }
}
