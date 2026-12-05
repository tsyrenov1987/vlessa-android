package app.vlessa

import android.app.Activity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Updates for the Play install (fvlog, 16.11: half the Android fleet sat 5–15 builds behind, on cores with fixed
 * faults). Play's own flexible flow: the build downloads in the background while the tunnel keeps running, and
 * the app restarts only when the person taps «Restart» ([onDownloaded]). A copy from an APK is left to [Update].
 */
class PlayUpdate(private val activity: Activity, private val prefs: Prefs, private val onDownloaded: () -> Unit) {
    private val manager = AppUpdateManagerFactory.create(activity)
    private val listener = InstallStateUpdatedListener { if (it.installStatus() == InstallStatus.DOWNLOADED) onDownloaded() }

    /** Asks Play; offers the update once a day at most, and only after it has been out [MIN_STALE_DAYS]. */
    fun check(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        manager.registerListener(listener)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.installStatus() == InstallStatus.DOWNLOADED) return@addOnSuccessListener onDownloaded()
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE ||
                !info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
            ) return@addOnSuccessListener
            val stale = info.clientVersionStalenessDays() ?: 0
            if (stale < MIN_STALE_DAYS && info.updatePriority() < 3) return@addOnSuccessListener
            val code = info.availableVersionCode()
            if (code <= prefs.updateSnoozedCode && System.currentTimeMillis() - prefs.updateSnoozedAt < SNOOZE_MS) return@addOnSuccessListener
            prefs.snoozeUpdate(code)
            runCatching { manager.startUpdateFlowForResult(info, launcher, AppUpdateOptions.defaultOptions(AppUpdateType.FLEXIBLE)) }
        }
    }

    fun restart() {
        manager.completeUpdate()
    }

    fun stop() = manager.unregisterListener(listener)

    private companion object {
        const val MIN_STALE_DAYS = 1
        const val SNOOZE_MS = 24L * 60 * 60 * 1000
    }
}
