package app.vlessa.vpn

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.widget.RemoteViews
import app.vlessa.MainActivity
import app.vlessa.Prefs
import app.vlessa.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The home screen switch: shows whether the tunnel is on, and a tap turns it on or off, as [VpnTile] does.
 * With no catalogue yet, or without the VPN consent, the tap opens the app: a broadcast can show neither.
 */
class VpnWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        sync(context)
        draw(context, Tunnel.state.value)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) return super.onReceive(context, intent)
        sync(context)
        val running = Tunnel.state.value.let { it is TunnelState.On || it is TunnelState.Loading || it is TunnelState.Proving }
        when {
            // The running service keeps the process in the foreground, so a plain start reaches it.
            running -> runCatching { context.startService(service(context, FarvaterVpnService.ACTION_STOP)) }
            // The widget was drawn with a switch, and the catalogue or the consent went away since.
            !ready(context) -> {
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                draw(context, Tunnel.state.value)
            }
            else -> runCatching { context.startForegroundService(service(context, FarvaterVpnService.ACTION_START)) }
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "app.vlessa.widget.TOGGLE"
        private var watch: Job? = null

        /** What a state looks like on the widget: only this much of it is drawn. */
        private fun label(state: TunnelState) = when (state) {
            is TunnelState.On -> R.string.tile_on
            TunnelState.Loading, is TunnelState.Proving -> R.string.tile_connecting
            else -> R.string.tile_off
        }

        private fun ready(context: Context) = Prefs(context).source != null && VpnService.prepare(context) == null

        private fun service(context: Context, action: String) = Intent(context, FarvaterVpnService::class.java).setAction(action)

        /**
         * Redraws the widgets on every change of the tunnel for as long as the process lives. Called from whatever
         * starts the process (the service, the watch, the widget itself); the first call counts, the rest do nothing.
         */
        fun sync(context: Context) {
            if (watch != null) return
            val app = context.applicationContext
            watch = CoroutineScope(Dispatchers.Main.immediate).launch {
                Tunnel.state.map(::label).distinctUntilChanged().collect { draw(app, Tunnel.state.value) }
            }
        }

        private fun draw(context: Context, state: TunnelState) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, VpnWidget::class.java))
            if (ids.isEmpty()) return
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val tap = if (state is TunnelState.Off || state is TunnelState.Failed) {
                if (ready(context)) null else PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags)
            } else null
            val views = RemoteViews(context.packageName, R.layout.widget_vpn).apply {
                setTextViewText(R.id.widget_state, context.getString(label(state)))
                setTextColor(R.id.widget_state, if (state is TunnelState.On) 0xFF74DBA5.toInt() else 0xFFA3BBC1.toInt())
                setOnClickPendingIntent(
                    R.id.widget_root,
                    tap ?: PendingIntent.getBroadcast(
                        context, 0, Intent(context, VpnWidget::class.java).setAction(ACTION_TOGGLE), flags,
                    ),
                )
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
