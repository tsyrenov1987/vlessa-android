package app.vlessa

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import app.vlessa.vpn.AppRouting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import org.json.JSONArray

/**
 * Vlessa 1.x kept its settings in a DataStore file named tunnel_settings. Read once, on the first start of 2.x:
 * the code or subscription, the install id its servers count devices by, the terms, app routing and autoconnect.
 * Only the keys are known here: the file's format is DataStore's own.
 */
object Migration {
    private const val FILE = "tunnel_settings"

    /** What 1.x had, as plain values. */
    class Old(
        val source: String?,
        val raw: String?,
        val hwid: String?,
        val eula: Boolean,
        val autoconnect: Boolean,
        val routingMode: String?,
        val routingPkgs: Set<String>,
    )

    /** The 1.x source to import: the code first, then the active subscription's link, then its body. */
    fun pick(values: Map<String, Any?>): Old {
        fun str(k: String) = (values[k] as? String)?.trim()?.ifBlank { null }
        val code = (str("access_code") ?: str("vlessa_parked_code"))?.takeIf { AccessCode.link(it) != null }
        var src: String? = null
        var body: String? = null
        str("vlessa_subs")?.let { json ->
            val subs = runCatching { JSONArray(json) }.getOrNull()
            val active = str("vlessa_sub_active")
            if (subs != null) for (i in 0 until subs.length()) {
                val o = subs.optJSONObject(i) ?: continue
                if (active != null && o.optString("id") != active && subs.length() > 1) continue
                src = o.optString("src").ifBlank { null }
                body = o.optString("body").ifBlank { null }
                break
            }
        }
        val legacySource = str("sub_source")?.takeIf { it.isUrl() }
        val legacyBody = str("subscription_url")
        @Suppress("UNCHECKED_CAST")
        val pkgs = (values["routing_pkgs"] as? Set<String>).orEmpty()
        val mode = str("routing_mode")?.takeIf { it == AppRouting.ALL || it == AppRouting.EXCLUDE || it == AppRouting.INCLUDE }
        return Old(
            source = code ?: src ?: legacySource ?: body ?: legacyBody,
            raw = if (code != null) null else body ?: legacyBody,
            hwid = str("vlessa_hwid"),
            eula = values["eula_accepted"] == true,
            autoconnect = values["vlessa_autoconnect"] == true,
            routingMode = mode,
            routingPkgs = pkgs,
        )
    }

    private val lock = Any()
    private var loaded = false
    private var values: Map<String, Any?>? = null

    /**
     * Read once per process: DataStore refuses a second store on the same file while the first lives, so a
     * recreated activity or the service reading it again would see nothing and end the migration unfinished.
     */
    private fun read(context: Context): Map<String, Any?>? = synchronized(lock) {
        if (!loaded) {
            values = runCatching { load(context) }.getOrNull()
            loaded = true
        }
        values
    }

    private fun load(context: Context): Map<String, Any?>? {
        val file = context.applicationContext.preferencesDataStoreFile(FILE)
        if (!file.exists()) return null
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val prefs: Preferences = kotlinx.coroutines.runBlocking { runCatching { store.data.first() }.getOrNull() } ?: return null
            return prefs.asMap().mapKeys { it.key.name }
        } finally {
            scope.cancel()
        }
    }

    /** Whether 1.x is still to be carried over: nothing of 2.x saved yet. */
    fun pending(prefs: Prefs) = !prefs.migrated && prefs.source == null

    /** After an update from 1.x: whether its person had the tunnel come up by itself (autoconnect, with a source). */
    fun wantedTunnel(context: Context, prefs: Prefs): Boolean =
        pending(prefs) && read(context)?.let(::pick)?.let { it.autoconnect && it.source != null } == true

    /** begin and finish together, off the main thread: the service's way when it starts before the app was opened. */
    fun run(context: Context, prefs: Prefs) {
        if (!pending(prefs)) return
        begin(context, prefs)?.let { finish(context, prefs, it) }
    }

    /**
     * Applies the cheap settings at once (call before Core.setDevice) and returns the source still to import, or null.
     * Runs only until an import succeeds: offline on the first start, it tries again on the next.
     */
    fun begin(context: Context, prefs: Prefs): Old? {
        if (prefs.migrated) return null
        val old = read(context)?.let(::pick)
        if (old == null) {
            prefs.migrated = true
            return null
        }
        if (prefs.source == null) {
            old.hwid?.let(prefs::adoptInstallId)
            if (old.eula) prefs.eulaAccepted = true
            if (old.autoconnect) prefs.autoconnect = true
            old.routingMode?.let { prefs.setApps(it, old.routingPkgs) }
        }
        if (old.source == null || prefs.source != null) {
            prefs.migrated = true
            return null
        }
        return old
    }

    /**
     * Network: imports the 1.x source; when the link does not answer, the saved body still gives a working catalogue.
     * Returns the failed answer, or null when the catalogue is in. A refusal of the code itself (expired, unknown) ends
     * the migration: the caller then opens the code screen with the old code in it, so the person sees why and can renew.
     */
    fun finish(context: Context, prefs: Prefs, old: Old): app.vlessa.core.Fetched? {
        val src = old.source ?: return null
        var r = Catalogue.import(context, src)
        if (!r.ok && old.raw != null && old.raw != src) Catalogue.import(context, old.raw).let {
            // Keep the link as the source so later connects refresh from it.
            if (it.ok) r = if (src.isUrl()) it.copy(source = src) else it
        }
        if (!r.ok) {
            if (AccessCode.settled(r.error)) prefs.migrated = true
            return r
        }
        prefs.save(r.source.ifBlank { src }, r.text, r.title, r.paths, r.provider)
        prefs.migrated = true
        return null
    }
}
