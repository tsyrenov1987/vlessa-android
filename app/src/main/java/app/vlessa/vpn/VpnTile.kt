package app.vlessa.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.vlessa.MainActivity
import app.vlessa.Prefs
import app.vlessa.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The on/off tile in the quick settings shade. It starts and stops the tunnel the way the app's button does;
 * when there is no catalogue yet or the VPN consent is missing, it opens the app, since the consent dialog
 * can't show over the shade.
 */
class VpnTile : TileService() {
    private var watch: Job? = null

    override fun onStartListening() {
        watch = CoroutineScope(Dispatchers.Main).launch { Tunnel.state.collect(::show) }
    }

    override fun onStopListening() {
        watch?.cancel()
        watch = null
    }

    override fun onClick() {
        val running = Tunnel.state.value.let { it is TunnelState.On || it is TunnelState.Loading || it is TunnelState.Proving }
        when {
            running -> send(FarvaterVpnService.ACTION_STOP)
            Prefs(this).source == null || VpnService.prepare(this) != null -> openApp()
            !send(FarvaterVpnService.ACTION_START) -> openApp()
        }
    }

    private fun send(action: String): Boolean =
        runCatching { startService(Intent(this, FarvaterVpnService::class.java).setAction(action)) }.isSuccess

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun show(state: TunnelState) {
        val tile = qsTile ?: return
        tile.state = when (state) {
            is TunnelState.On, TunnelState.Loading, is TunnelState.Proving -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        // The subtitle came in Android 10; before it the tile shows its state by colour alone.
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(
            when (state) {
                is TunnelState.On -> R.string.tile_on
                TunnelState.Loading, is TunnelState.Proving -> R.string.tile_connecting
                else -> R.string.tile_off
            },
        )
        tile.updateTile()
    }
}
