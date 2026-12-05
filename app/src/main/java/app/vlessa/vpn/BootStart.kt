package app.vlessa.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import app.vlessa.Migration
import app.vlessa.Prefs

/**
 * Brings the tunnel back after the phone restarted, or after Farvater was updated, when it ran before that
 * ([Prefs.liveSince]): both end the process and drop [TunnelWatch]'s jobs, so nothing else would start it.
 * A tunnel the person turned off stays off. The watch is scheduled as well: if Android refuses the start here,
 * it tries again in a minute.
 */
class BootStart : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        VpnWidget.sync(context)
        val prefs = Prefs(context)
        // The first update from 1.x: 2.x has nothing saved yet, so 1.x's autoconnect says whether the tunnel comes back.
        val from1x = intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && Migration.wantedTunnel(context, prefs)
        if (prefs.liveSince == 0L && !from1x) return
        if (!from1x) TunnelWatch.schedule(context)
        if (Tunnel.state.value != TunnelState.Off || VpnService.prepare(context) != null) return
        runCatching {
            context.startForegroundService(
                Intent(context, FarvaterVpnService::class.java)
                    .setAction(FarvaterVpnService.ACTION_START)
                    .putExtra(FarvaterVpnService.EXTRA_BY, "boot")
            )
        }
    }
}
