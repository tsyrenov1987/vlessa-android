package app.vlessa

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * The vendor screens that hold an app back on top of Android's battery setting (fvlog, 16.11: the tunnel killed
 * in the background is the commonest end of a session on Xiaomi, Huawei/Honor, OPPO/realme, vivo). Each entry is
 * a known activity of the vendor's security app; the first one that opens wins. Nothing here needs a permission.
 */
object Oem {
    private val autostart = listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
        "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
    )

    /** Whether this phone has a vendor autostart screen we know. */
    fun hasAutostart(context: Context): Boolean = autostart.any { (p, _) ->
        runCatching { context.packageManager.getPackageInfo(p, 0) }.isSuccess
    }

    /** Opens the vendor autostart screen; false when none would open. */
    fun openAutostart(context: Context): Boolean = autostart.any { (p, c) ->
        runCatching {
            context.startActivity(Intent().setComponent(ComponentName(p, c)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }
}
