package app.vlessa

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.vlessa.core.Core
import app.vlessa.core.Progress
import app.vlessa.core.Status
import app.vlessa.ui.AppsPage
import app.vlessa.ui.CatalogueInfo
import app.vlessa.ui.CheckPage
import app.vlessa.ui.CodePage
import app.vlessa.ui.EulaScreen
import app.vlessa.ui.HomeScreen
import app.vlessa.ui.JournalConsentDialog
import app.vlessa.ui.KilledDialog
import app.vlessa.ui.Logo
import app.vlessa.ui.MenuRow
import app.vlessa.ui.Muted
import app.vlessa.ui.ProvidersPage
import app.vlessa.ui.SettingsPage
import app.vlessa.ui.TopBar
import app.vlessa.ui.UpdateReadyDialog
import app.vlessa.ui.V
import app.vlessa.ui.VIcons
import app.vlessa.ui.VTheme
import app.vlessa.ui.catalogueReason
import app.vlessa.vpn.FarvaterVpnService
import app.vlessa.vpn.Journal
import app.vlessa.vpn.Tunnel
import app.vlessa.vpn.TunnelState
import app.vlessa.vpn.VpnWidget
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The policy the Play listing links to; Play wants it reachable from inside the app too. */
const val PRIVACY_URL = "https://ntsautosiga.com/vlessa/privacy/"

private enum class Screen { HOME, APPS, CHECK, CODE, SETTINGS, PROVIDERS }

class MainActivity : ComponentActivity() {
    private val prefs by lazy { Prefs(this) }

    private var screen by mutableStateOf(Screen.HOME)
    /** What the code page opens with, and why it was opened for the person (an old code that no longer works). */
    private var codeInitial by mutableStateOf("")
    private var codeNotice by mutableStateOf<String?>(null)
    private var codeNoticeErr by mutableStateOf<String?>(null)
    private var catalogueVersion by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    /** The core's raw error of the last failed import; shown only through [catalogueReason]. */
    private var importError by mutableStateOf<String?>(null)
    private var eula by mutableStateOf(false)

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) startTunnel()
        else Tunnel.state.value = TunnelState.Failed(TunnelState.Reason.PERMISSION)
    }

    // The tunnel works without notifications; ask, then connect either way.
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { connect() }

    private val playUpdateFlow = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {}
    private var updateReady by mutableStateOf(false)
    private val playUpdate by lazy { PlayUpdate(this, prefs) { updateReady = true } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Settings of an old Vlessa (its own store) come over before the core learns the device id.
        val old = if (prefs.migrated) null else Migration.begin(this, prefs)
        Core.setDevice(prefs.installId)
        eula = prefs.eulaAccepted
        VpnWidget.sync(this)
        if (prefs.resumeAfterUpdate) {
            prefs.resumeAfterUpdate = false
            if (Tunnel.state.value !is TunnelState.On && VpnService.prepare(this) == null) startTunnel()
        }
        if (old != null) migrate(old)
        else if (savedInstanceState == null) {
            takeShared(intent)
            autoconnect()
        }
        setContent { VTheme { Root() } }
    }

    /** The old app's subscription is checked again by the new core; one that no longer loads goes to the code page. */
    private fun migrate(old: Migration.Old) {
        busy = true
        lifecycleScope.launch {
            val failed = withContext(Dispatchers.IO) { Migration.finish(this@MainActivity, prefs, old) }
            busy = false
            catalogueVersion++
            if (failed != null) {
                codeInitial = old.source ?: ""
                codeNoticeErr = failed.error
                codeNotice = getString(R.string.v_migrate_failed)
                if (prefs.eulaAccepted) screen = Screen.CODE
            } else autoconnect()
        }
    }

    private fun autoconnect() {
        if (prefs.autoconnect && prefs.eulaAccepted && prefs.source != null && Tunnel.state.value is TunnelState.Off &&
            VpnService.prepare(this) == null
        ) startTunnel()
    }

    override fun onStart() {
        super.onStart()
        if (BuildConfig.UPDATE_URLS.isEmpty()) runCatching { playUpdate.check(playUpdateFlow) }
    }

    override fun onDestroy() {
        runCatching { playUpdate.stop() }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    private fun takeShared(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            // Only an access code is taken from a link: any page can open one, and it must not bring someone else's catalogue.
            // An opaque link (vlessa:x) throws from getQueryParameter; the activity is exported, so any app could send one.
            Intent.ACTION_VIEW -> intent.data?.let { runCatching { it.getQueryParameter("code") ?: it.getQueryParameter("c") }.getOrNull() }?.trim()
                ?.takeIf { AccessCode.link(it) != null }
            else -> null
        } ?: return
        codeInitial = text
        codeNotice = null
        codeNoticeErr = null
        importError = null
        screen = Screen.CODE
    }

    private fun import(input: String, then: () -> Unit = {}) {
        busy = true
        importError = null
        lifecycleScope.launch {
            // Saved on IO with the fetch: an activity closed meanwhile still leaves the new catalogue in.
            val f = withContext(Dispatchers.IO) {
                Catalogue.import(this@MainActivity, input).also { if (it.ok) prefs.save(it.source.ifBlank { input }, it.text, it.title, it.paths, it.provider) }
            }
            busy = false
            if (f.ok) {
                catalogueVersion++
                codeNotice = null
                codeNoticeErr = null
                val live = Tunnel.state.value.let { it is TunnelState.On || it is TunnelState.Proving }
                if (live) startTunnel()
                then()
            } else importError = f.error.ifBlank { "error" }
        }
    }

    private fun onToggle() {
        when (Tunnel.state.value) {
            is TunnelState.On, is TunnelState.Proving, TunnelState.Loading -> disconnect()
            else -> onConnect()
        }
    }

    private fun onConnect() {
        if (prefs.source == null) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        connect()
    }

    private fun connect() {
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else startTunnel()
    }

    private fun startTunnel() {
        startService(Intent(this, FarvaterVpnService::class.java).setAction(FarvaterVpnService.ACTION_START))
    }

    private fun disconnect() {
        startService(Intent(this, FarvaterVpnService::class.java).setAction(FarvaterVpnService.ACTION_STOP))
    }

    private fun unrestricted() = getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun appSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }

    private fun scan(onCode: (String) -> Unit) {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { b -> b.rawValue?.trim()?.takeIf { it.isNotEmpty() }?.let(onCode) }
    }

    @Composable
    private fun Root() {
        val state by Tunnel.state.collectAsStateWithLifecycle()
        var status by remember { mutableStateOf(Status.EMPTY) }
        var progress by remember { mutableStateOf(Progress.NONE) }
        val live = state is TunnelState.On || state is TunnelState.Proving
        val proving = state is TunnelState.Proving
        // The service refreshes the catalogue on every connect, so re-read it when the tunnel comes up.
        val catalogue = remember(catalogueVersion, state is TunnelState.On) {
            CatalogueInfo(prefs.source != null, prefs.title, prefs.paths, prefs.updatedMs)
        }
        val provider = remember(catalogueVersion, state is TunnelState.On) { prefs.provider }
        // Only where a link to a paid service may be shown (see PayLink).
        val providers by produceState<Providers.Listing?>(null) {
            if (PayLink.allowed(this@MainActivity)) value = withContext(Dispatchers.IO) {
                Providers.fetch()?.let { Providers.parse(it, java.util.Locale.getDefault().language) }
            }?.takeIf { it.items.isNotEmpty() }
        }
        var journalConsent by remember { mutableStateOf(Journal.consent(this)) }
        var journalAsk by rememberSaveable { mutableStateOf(false) }
        val provided = remember(catalogueVersion) { Journal.isProvider(prefs.source) }

        LaunchedEffect(live) {
            if (live) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    status = withContext(Dispatchers.IO) { Core.screenStatus() }
                    delay(2_000)
                }
            }
        }
        LaunchedEffect(proving) {
            progress = Progress.NONE
            if (proving) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    progress = withContext(Dispatchers.IO) { Core.proofProgress() }
                    delay(100)
                }
            }
        }
        Haptics(state)
        BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }

        val insets = WindowInsets.systemBars.asPaddingValues()
        val bottom = PaddingValues(bottom = insets.calculateBottomPadding())
        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val importReason = importError?.let { catalogueReason(it) ?: stringResource(R.string.fail_catalogue_hint) }

        Surface(Modifier.fillMaxSize(), color = V.bg) {
            Box(Modifier.fillMaxSize().padding(top = insets.calculateTopPadding())) {
                if (!eula) {
                    EulaScreen(
                        onAccept = {
                            prefs.eulaAccepted = true
                            eula = true
                            if (codeNotice != null) screen = Screen.CODE
                        },
                        onPrivacy = { open(PRIVACY_URL) },
                        bottom = bottom,
                    )
                    return@Box
                }
                when (screen) {
                    Screen.HOME -> ModalNavigationDrawer(
                        drawerState = drawer,
                        drawerContent = {
                            ModalDrawerSheet(drawerContainerColor = V.surface) {
                                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                                    Logo(size = 32)
                                    Spacer(Modifier.height(6.dp))
                                    Muted(stringResource(R.string.version, BuildConfig.VERSION_NAME, Core.version()))
                                    Spacer(Modifier.height(12.dp))
                                    HorizontalDivider(color = V.line)
                                    fun go(s: Screen) { scope.launch { drawer.close() }; screen = s }
                                    MenuRow(VIcons.Apps, stringResource(R.string.apps_title)) { go(Screen.APPS) }
                                    MenuRow(VIcons.Wifi, stringResource(R.string.v_check_title)) { go(Screen.CHECK) }
                                    MenuRow(VIcons.Key, stringResource(R.string.v_code_title)) {
                                        codeInitial = ""; codeNotice = null; codeNoticeErr = null; importError = null; go(Screen.CODE)
                                    }
                                    if (providers != null) MenuRow(VIcons.Store, stringResource(R.string.providers_title)) { go(Screen.PROVIDERS) }
                                    MenuRow(VIcons.Settings, stringResource(R.string.v_settings)) { go(Screen.SETTINGS) }
                                    MenuRow(VIcons.Shield, stringResource(R.string.privacy)) { scope.launch { drawer.close() }; open(PRIVACY_URL) }
                                }
                            }
                        },
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            TopBar(null, VIcons.Menu, stringResource(R.string.menu)) { scope.launch { drawer.open() } }
                            HomeScreen(
                                state = state, status = status, progress = progress, catalogue = catalogue,
                                provider = provider, providers = providers, busy = busy, error = importReason,
                                onToggle = ::onToggle,
                                onAdd = { import(it) },
                                onScan = { scan { import(it) } },
                                onRefresh = { prefs.source?.let { import(it) } },
                                onOpen = ::open,
                                modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom),
                            )
                        }
                    }
                    Screen.APPS -> AppsPage(
                        prefs.appMode, prefs.appPicks, live,
                        onSave = { mode, picks ->
                            prefs.setApps(mode, picks)
                            screen = Screen.HOME
                            // The tunnel's app list is fixed when it comes up, so bring it up again.
                            if (live) startTunnel()
                        },
                        onBack = { screen = Screen.HOME }, bottom = bottom,
                    )
                    Screen.CHECK -> CheckPage(prefs.source, state is TunnelState.On, onBack = { screen = Screen.HOME }, bottom = bottom)
                    Screen.CODE -> {
                        val notice = codeNotice?.let { n -> n + (codeNoticeErr?.let { e -> "\n" + (catalogueReason(e) ?: "") } ?: "") }
                        CodePage(
                            initial = codeInitial, notice = notice?.trim(), busy = busy, error = importReason,
                            onSave = { import(it) { screen = Screen.HOME } },
                            onScan = { scan { codeInitial = it } },
                            onBack = { screen = Screen.HOME; importError = null }, bottom = bottom,
                        )
                    }
                    Screen.SETTINGS -> {
                        var auto by remember { mutableStateOf(prefs.autoconnect) }
                        SettingsPage(
                            autoconnect = auto,
                            onAutoconnect = { prefs.autoconnect = it; auto = it },
                            onBoot = { runCatching { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } },
                            journal = if (provided) journalConsent == true else null,
                            onJournal = { journalAsk = true },
                            onBattery = ::appSettings,
                            onBack = { screen = Screen.HOME }, bottom = bottom,
                        )
                    }
                    Screen.PROVIDERS -> providers?.let {
                        ProvidersPage(it, ::open, onBack = { screen = Screen.HOME }, bottom = bottom)
                    } ?: LaunchedEffect(Unit) { screen = Screen.HOME }
                }
            }
        }

        if (eula && provided && (journalConsent == null || journalAsk)) JournalConsentDialog { yes ->
            Journal.setConsent(this, yes)
            journalConsent = yes
            journalAsk = false
        }
        // Android killed the tunnel while it ran: say where to change it.
        var killed by remember(state is TunnelState.On) {
            mutableStateOf(prefs.killedAt.takeIf { it > prefs.killHintFor && (!unrestricted() || prefs.killedByCleaner) } ?: 0L)
        }
        if (eula && killed != 0L) KilledDialog(
            cleaner = prefs.killedByCleaner && unrestricted(),
            onAutostart = if (Oem.hasAutostart(this)) {
                {
                    prefs.killHintFor = killed
                    killed = 0L
                    if (!Oem.openAutostart(this)) appSettings()
                }
            } else null,
            onOpen = { prefs.killHintFor = killed; killed = 0L; appSettings() },
            onDismiss = { prefs.killHintFor = killed; killed = 0L },
        )
        if (updateReady) UpdateReadyDialog(
            onRestart = {
                updateReady = false
                prefs.resumeAfterUpdate = state is TunnelState.On
                playUpdate.restart()
            },
            onLater = { updateReady = false },
        )
    }

    /** A tap of confirmation when delivery is proven, a reject when connecting fails. */
    @Composable
    private fun Haptics(state: TunnelState) {
        val haptics = LocalHapticFeedback.current
        var last by remember { mutableStateOf(state::class) }
        LaunchedEffect(state::class) {
            if (state::class == last) return@LaunchedEffect
            last = state::class
            when (state) {
                is TunnelState.On -> haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                is TunnelState.Failed -> haptics.performHapticFeedback(HapticFeedbackType.Reject)
                else -> Unit
            }
        }
    }
}
