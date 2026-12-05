package app.vlessa

import android.content.Context
import app.vlessa.vpn.AppRouting
import java.util.UUID

/**
 * The user's subscription. [source] is what they entered: a URL or the catalogue text itself.
 * For a URL, [saved] is the last body that parsed, used when the URL is unreachable.
 * App-private and excluded from backup (it carries the subscription secret).
 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("farvater", Context.MODE_PRIVATE)

    val source: String? get() = sp.getString(SOURCE, null)
    val saved: String? get() = sp.getString(SAVED, null)
    val title: String get() = sp.getString(TITLE, "").orEmpty()
    val paths: Int get() = sp.getInt(PATHS, 0)

    /** When the catalogue was last saved or refreshed from its URL. */
    val updatedMs: Long get() = sp.getLong(UPDATED, 0)

    /** What the provider last said about the account; null when it says nothing. */
    val provider: Provider? get() = Provider.parse(sp.getString(PROVIDER, null).orEmpty())

    fun save(source: String, text: String, title: String, paths: Int, provider: String) = sp.edit()
        .putString(SOURCE, source).putString(SAVED, text).putString(TITLE, title).putInt(PATHS, paths)
        .putString(PROVIDER, provider).putLong(UPDATED, System.currentTimeMillis())
        .apply()

    fun refresh(text: String, paths: Int, provider: String) =
        sp.edit().putString(SAVED, text).putInt(PATHS, paths).putString(PROVIDER, provider).putLong(UPDATED, System.currentTimeMillis()).apply()

    /** An id made once for this install: the x-hwid that device-limited subscription panels count devices by. */
    val installId: String
        get() = sp.getString(INSTALL_ID, null) ?: UUID.randomUUID().toString().also { sp.edit().putString(INSTALL_ID, it).apply() }

    /** The apps chosen for [appMode]: around the tunnel in EXCLUDE, the only ones in it in INCLUDE. */
    val appPicks: Set<String> get() = sp.getStringSet(BYPASSED, null).orEmpty().toSet()

    /** How apps use the tunnel, an [AppRouting] mode. Before modes existed, chosen apps went around it. */
    val appMode: String
        get() = sp.getString(APP_MODE, null) ?: if (appPicks.isEmpty()) AppRouting.ALL else AppRouting.EXCLUDE

    fun setApps(mode: String, picks: Set<String>) =
        sp.edit().putString(APP_MODE, mode).putStringSet(BYPASSED, picks.toSet()).apply()

    /** The explainer opens by itself the first time the apps sheet does. */
    var appsHelpSeen: Boolean
        get() = sp.getBoolean(APPS_HELP, false)
        set(v) = sp.edit().putBoolean(APPS_HELP, v).apply()

    /**
     * When the tunnel last came up and is meant to stay on; 0 once the person or Android turned it off. Still set
     * when the process is gone: Android, or a maker's memory cleaner, killed the tunnel while it ran ([app.vlessa.vpn.TunnelWatch]).
     */
    var liveSince: Long
        get() = sp.getLong(LIVE_SINCE, 0)
        set(v) = sp.edit().putLong(LIVE_SINCE, v).commit().let {} // a kill may come any moment after

    /** [TrafficLog] as JSON: bytes the tunnel carried, by day. */
    var traffic: String?
        get() = sp.getString(TRAFFIC, null)
        set(v) = sp.edit().putString(TRAFFIC, v).apply()

    /** When the tunnel was last killed while it ran, as Android recorded it; 0: never. */
    var killedAt: Long
        get() = sp.getLong(KILLED_AT, 0)
        set(v) = sp.edit().putLong(KILLED_AT, v).apply()

    /** Whether the kill at [killedAt] was a maker's cleaner ([app.vlessa.vpn.JournalEvents.cleaner]). */
    var killedByCleaner: Boolean
        get() = sp.getBoolean(KILLED_CLEAN, false)
        set(v) = sp.edit().putBoolean(KILLED_CLEAN, v).apply()

    /** The [killedAt] the person was last told about (the background settings hint). */
    var killHintFor: Long
        get() = sp.getLong(KILL_HINT, 0)
        set(v) = sp.edit().putLong(KILL_HINT, v).apply()

    /** The update build the person put off with «Later», and when ([Update]). */
    val updateSnoozedCode: Int get() = sp.getInt(UPDATE_SNOOZED, 0)
    val updateSnoozedAt: Long get() = sp.getLong(UPDATE_SNOOZED_AT, 0)
    fun snoozeUpdate(code: Int) = sp.edit().putInt(UPDATE_SNOOZED, code).putLong(UPDATE_SNOOZED_AT, System.currentTimeMillis()).apply()

    /** The tunnel was on when the person restarted Farvater to install a Play update: bring it back on the next start. */
    var resumeAfterUpdate: Boolean
        get() = sp.getBoolean(RESUME_AFTER_UPDATE, false)
        set(v) = sp.edit().putBoolean(RESUME_AFTER_UPDATE, v).commit().let {} // the process ends right after

    /** The person accepted the terms on the first screen (or in Vlessa 1.x, carried over by [app.vlessa.Migration]). */
    var eulaAccepted: Boolean
        get() = sp.getBoolean(EULA, false)
        set(v) = sp.edit().putBoolean(EULA, v).apply()

    /** Connect as soon as the app opens. */
    var autoconnect: Boolean
        get() = sp.getBoolean(AUTOCONNECT, false)
        set(v) = sp.edit().putBoolean(AUTOCONNECT, v).apply()

    /** Vlessa 1.x settings were looked at once (see [app.vlessa.Migration]). */
    var migrated: Boolean
        get() = sp.getBoolean(MIGRATED, false)
        set(v) = sp.edit().putBoolean(MIGRATED, v).commit().let {}

    /** Keeps the install id Vlessa 1.x gave its servers, so the code's device count does not grow by one. */
    fun adoptInstallId(id: String) = sp.edit().putString(INSTALL_ID, id).commit().let {}

    private companion object {
        const val RESUME_AFTER_UPDATE = "resume_after_update"
        const val EULA = "eula"
        const val AUTOCONNECT = "autoconnect"
        const val MIGRATED = "migrated_v1"
        const val SOURCE = "source"
        const val INSTALL_ID = "install_id"
        const val SAVED = "saved"
        const val TITLE = "title"
        const val PATHS = "paths"
        const val UPDATED = "updated"
        const val PROVIDER = "provider"
        const val BYPASSED = "bypassed"
        const val APP_MODE = "app_mode"
        const val APPS_HELP = "apps_help"
        const val LIVE_SINCE = "live_since"
        const val TRAFFIC = "traffic"
        const val KILLED_AT = "killed_at"
        const val KILLED_CLEAN = "killed_clean"
        const val KILL_HINT = "kill_hint"
        const val UPDATE_SNOOZED = "update_snoozed"
        const val UPDATE_SNOOZED_AT = "update_snoozed_at"
    }
}

fun String.isUrl() = startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)
