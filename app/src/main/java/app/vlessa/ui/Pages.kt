package app.vlessa.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.vlessa.BuildConfig
import app.vlessa.Catalogue
import app.vlessa.Providers
import app.vlessa.R
import app.vlessa.Reach
import app.vlessa.core.Core
import app.vlessa.millis
import app.vlessa.vpn.AppRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val pad = Modifier.padding(horizontal = 20.dp)

/** A page under a back bar, scrolled as one column. */
@Composable
fun Page(title: String, onBack: () -> Unit, bottom: PaddingValues, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, VIcons.Back, backLabel(), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(pad).padding(bottom),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            content()
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ---- Terms -------------------------------------------------------------------------------------------------

@Composable
fun EulaScreen(onAccept: () -> Unit, onPrivacy: () -> Unit, bottom: PaddingValues) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).then(pad).padding(bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(48.dp))
        Logo(size = 40)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.v_eula_title), style = MaterialTheme.typography.headlineSmall, color = V.text)
        VCard {
            Text(stringResource(R.string.v_eula_b2c), color = V.text)
            Text(stringResource(R.string.v_eula_restricted), color = V.text)
            Muted(stringResource(R.string.v_eula_consent))
        }
        TextButton(onClick = onPrivacy) { Text(stringResource(R.string.privacy), color = V.accent) }
        PrimaryButton(stringResource(R.string.v_eula_accept), Modifier.fillMaxWidth(), onClick = onAccept)
    }
}

// ---- Activation --------------------------------------------------------------------------------------------

@Composable
fun CodePage(
    initial: String,
    notice: String?,
    busy: Boolean,
    error: String?,
    onSave: (String) -> Unit,
    onScan: () -> Unit,
    onBack: () -> Unit,
    bottom: PaddingValues,
) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    val clipboard = LocalClipboardManager.current
    Page(stringResource(R.string.v_code_title), onBack, bottom) {
        notice?.let { VCard { Text(it, color = V.amber) } }
        VCard {
            Muted(stringResource(R.string.v_code_text))
            VField(text, { text = it }, stringResource(R.string.v_sub_hint))
            error?.let { Text(it, color = V.red) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.v_paste), Modifier.weight(1f), VIcons.Paste, enabled = !busy) {
                    clipboard.getText()?.text?.trim()?.let { text = it }
                }
                PrimaryButton(stringResource(R.string.v_activate), Modifier.weight(1f), enabled = !busy && text.isNotBlank()) {
                    onSave(text.trim())
                }
            }
            SecondaryButton(stringResource(R.string.v_scan), Modifier.fillMaxWidth(), VIcons.Qr, enabled = !busy, onClick = onScan)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = V.accent, trackColor = V.line)
        }
        Muted(stringResource(R.string.v_code_secret))
    }
}

// ---- Check -------------------------------------------------------------------------------------------------

private enum class Mark { WAIT, OK, BAD, SKIP }

private class Line(val name: String) {
    var mark by mutableStateOf(Mark.WAIT)
    var note by mutableStateOf("")
    /** The core's raw error, shown only as plain words (it can carry the link). */
    var err by mutableStateOf<String?>(null)
}

/** Direct internet (this app is outside the tunnel), the subscription's server, then the tunnel and the services. */
@Composable
fun CheckPage(source: String?, on: Boolean, onBack: () -> Unit, bottom: PaddingValues) {
    val context = LocalContext.current
    val res = LocalResources.current
    val clipboard = LocalClipboardManager.current
    var round by remember { mutableIntStateOf(0) }
    val sInternet = stringResource(R.string.v_check_internet)
    val sServer = stringResource(R.string.v_check_server)
    val sVpn = stringResource(R.string.v_check_vpn)
    val sNoSub = stringResource(R.string.v_check_no_sub)
    val sOff = stringResource(R.string.reach_no_core)
    val sSilent = stringResource(R.string.reach_silent)
    val sRefused = stringResource(R.string.reach_refused)
    val codeFmt = stringResource(R.string.reach_code)
    val lines = remember(round) {
        mutableStateListOf(Line(sInternet), Line(sServer), Line(sVpn)).apply { Reach.services.forEach { add(Line(it.name)) } }
    }
    var running by remember { mutableStateOf(false) }
    val pathsFmt = stringResource(R.string.v_paths)

    LaunchedEffect(round) {
        running = true
        withContext(Dispatchers.IO) {
            // 1. Internet without VPN.
            val t0 = System.currentTimeMillis()
            val direct = runCatching {
                (URL("https://www.gstatic.com/generate_204").openConnection() as HttpURLConnection).run {
                    connectTimeout = 8_000; readTimeout = 8_000
                    try { responseCode } finally { disconnect() }
                }
            }
            lines[0].apply {
                val code = direct.getOrNull()
                mark = if (code != null && code in 200..399) Mark.OK else Mark.BAD
                note = if (code != null) res.millis(System.currentTimeMillis() - t0) else sSilent
            }
            // 2. The subscription's server answers and gives paths.
            lines[1].apply {
                if (source == null) { mark = Mark.SKIP; note = sNoSub } else {
                    val f = Catalogue.import(context, source)
                    mark = if (f.ok) Mark.OK else Mark.BAD
                    if (f.ok) note = pathsFmt.format(f.paths) else err = f.error
                }
            }
            // 3. Through the tunnel.
            val probes = listOf(Triple(2, "https://www.gstatic.com/generate_204", emptySet<Int>())) +
                Reach.services.mapIndexed { i, s -> Triple(3 + i, s.url, s.accepted) }
            for ((i, url, accepted) in probes) {
                val l = lines[i]
                if (!on) { l.mark = Mark.SKIP; l.note = sOff; continue }
                val r = Reach.judge(accepted, Core.check(url, 10_000))
                l.mark = when (r.verdict) { Reach.Verdict.ANSWERS -> Mark.OK; Reach.Verdict.OFF -> Mark.SKIP; else -> Mark.BAD }
                l.note = when (r.verdict) {
                    Reach.Verdict.ANSWERS -> res.millis(r.ms) + (RailNames[r.rail]?.let { " · $it" } ?: "")
                    Reach.Verdict.REFUSED -> sRefused
                    Reach.Verdict.CODE -> codeFmt.format(r.code)
                    Reach.Verdict.SILENT -> sSilent
                    Reach.Verdict.OFF -> sOff
                }
            }
        }
        running = false
    }

    Page(stringResource(R.string.v_check_title), onBack, bottom) {
        Muted(stringResource(R.string.v_check_intro))
        VCard {
            lines.forEachIndexed { i, l ->
                if (i == 3) { Spacer(Modifier.height(4.dp)); CardTitle(stringResource(R.string.reach_title)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        when (l.mark) {
                            Mark.WAIT -> CircularProgressIndicator(Modifier.size(16.dp), color = V.muted, strokeWidth = 2.dp)
                            Mark.OK -> androidx.compose.material3.Icon(VIcons.Ok, null, tint = V.green)
                            Mark.BAD -> androidx.compose.material3.Icon(VIcons.Fail, null, tint = V.red)
                            Mark.SKIP -> androidx.compose.material3.Icon(VIcons.Warning, null, tint = V.muted)
                        }
                    }
                    Text(l.name, color = V.text, modifier = Modifier.padding(start = 10.dp).weight(1f))
                    val shown = l.err?.let { catalogueReason(it) ?: stringResource(R.string.fail_catalogue) } ?: l.note
                    Text(shown, color = V.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.reach_again), Modifier.weight(1f), VIcons.Refresh, enabled = !running) { round++ }
            SecondaryButton(stringResource(R.string.key_copy), Modifier.weight(1f), enabled = !running) {
                // No subscription, code or address goes into the report: only what was checked and how it went.
                val text = buildString {
                    appendLine("Vlessa ${BuildConfig.VERSION_NAME} · ${Core.version()} · Android ${android.os.Build.VERSION.RELEASE}")
                    lines.forEach { l -> appendLine("${l.name}: ${l.mark.name.lowercase()} ${l.err?.let { catalogueProblem(it)?.name?.lowercase() ?: "error" } ?: l.note}") }
                }
                clipboard.setText(AnnotatedString(text))
            }
        }
    }
}

// ---- Settings ----------------------------------------------------------------------------------------------

@Composable
fun SettingsPage(
    autoconnect: Boolean,
    onAutoconnect: (Boolean) -> Unit,
    onBoot: () -> Unit,
    journal: Boolean?,
    onJournal: () -> Unit,
    onBattery: () -> Unit,
    onBack: () -> Unit,
    bottom: PaddingValues,
) {
    Page(stringResource(R.string.v_settings), onBack, bottom) {
        VCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.v_autoconnect), color = V.text)
                    Muted(stringResource(R.string.v_autoconnect_sub))
                }
                Switch(
                    autoconnect, onAutoconnect,
                    colors = SwitchDefaults.colors(checkedTrackColor = V.accent, checkedThumbColor = V.onPrimary),
                )
            }
        }
        VCard {
            MenuRow(VIcons.Shield, stringResource(R.string.v_always_on), stringResource(R.string.v_always_on_sub), onClick = onBoot)
            MenuRow(VIcons.Settings, stringResource(R.string.v_battery), stringResource(R.string.v_battery_sub), onClick = onBattery)
            journal?.let {
                MenuRow(VIcons.Open, stringResource(if (it) R.string.journal_menu_on else R.string.journal_menu_off), onClick = onJournal)
            }
        }
        VCard {
            CardTitle(stringResource(R.string.v_server_choice))
            Muted(stringResource(R.string.v_server_choice_text))
        }
        Muted(stringResource(R.string.version, BuildConfig.VERSION_NAME, Core.version()), center = true, modifier = Modifier.fillMaxWidth())
    }
}

// ---- Providers ---------------------------------------------------------------------------------------------

@Composable
fun ProvidersPage(list: Providers.Listing, onOpen: (String) -> Unit, onBack: () -> Unit, bottom: PaddingValues) {
    Page(stringResource(R.string.providers_title), onBack, bottom) {
        ProvidersCard(list, onOpen)
    }
}

// ---- Apps --------------------------------------------------------------------------------------------------

@Composable
fun AppsPage(
    mode: String,
    picks: Set<String>,
    live: Boolean,
    onSave: (String, Set<String>) -> Unit,
    onBack: () -> Unit,
    bottom: PaddingValues,
) {
    val context = LocalContext.current
    var m by rememberSaveable { mutableStateOf(mode) }
    var chosen by rememberSaveable { mutableStateOf(picks.toList()) }
    var query by rememberSaveable { mutableStateOf("") }
    val apps by produceState<List<InstalledApp>?>(null) { value = withContext(Dispatchers.IO) { launcherApps(context) } }
    // Sections are fixed when the list loads or the mode changes, so a tap does not move the row under the finger.
    val sections = remember(apps, m) {
        apps?.let { appSections(it, chosen.toSet(), m, { a -> a.pkg }, { a -> a.label }) }
    }
    val changed = m != mode || chosen.toSet() != picks
    val modes = listOf(AppRouting.ALL to R.string.apps_mode_all, AppRouting.EXCLUDE to R.string.apps_mode_exclude, AppRouting.INCLUDE to R.string.apps_mode_include)

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.apps_title), VIcons.Back, backLabel(), onBack)
        Column(pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, (key, label) ->
                    SegmentedButton(
                        selected = m == key, onClick = { m = key },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = V.card, activeContentColor = V.text, inactiveContainerColor = V.bg,
                            inactiveContentColor = V.muted, activeBorderColor = V.line, inactiveBorderColor = V.line,
                        ),
                    ) { Text(stringResource(label)) }
                }
            }
            Muted(
                stringResource(
                    when (m) { AppRouting.EXCLUDE -> R.string.apps_exclude_explain; AppRouting.INCLUDE -> R.string.apps_include_explain; else -> R.string.apps_help_all },
                ),
            )
            if (m == AppRouting.EXCLUDE) Muted(stringResource(R.string.apps_banks_note))
            if (m != AppRouting.ALL) VField(query, { query = it }, stringResource(R.string.apps_search), singleLine = true)
        }
        Box(Modifier.weight(1f)) {
            when {
                m == AppRouting.ALL -> Unit
                sections == null -> Muted(stringResource(R.string.apps_loading), pad.padding(top = 16.dp))
                else -> {
                    val set = chosen.toSet()
                    fun filt(l: List<InstalledApp>) = matchApps(l, query, { it.pkg }, { it.label })
                    val groups = listOf(
                        R.string.apps_section_chosen to filt(sections.chosen),
                        (if (m == AppRouting.INCLUDE) R.string.apps_suggest_vpn else R.string.apps_suggest_direct) to filt(sections.suggested),
                        R.string.apps_section_all to filt(sections.rest),
                    ).filter { it.second.isNotEmpty() }
                    if (groups.isEmpty()) Muted(stringResource(R.string.apps_none), pad.padding(top = 16.dp))
                    LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)) {
                        groups.forEach { (title, list) ->
                            item(key = "h$title") {
                                Text(stringResource(title), color = V.muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                            }
                            items(list, key = { "$title/${it.pkg}" }) { app ->
                                val fixed = alwaysDirect(app.pkg, m)
                                val on = fixed || app.pkg in set
                                Row(
                                    Modifier.fillMaxWidth().clickable(enabled = !fixed) {
                                        chosen = if (app.pkg in set) chosen - app.pkg else chosen + app.pkg
                                    }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    app.icon?.let { Image(it, null, Modifier.size(36.dp)) } ?: Spacer(Modifier.size(36.dp))
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(app.label, color = V.text)
                                        if (fixed) Muted(stringResource(R.string.apps_already_direct))
                                    }
                                    Checkbox(
                                        on, null, enabled = !fixed,
                                        colors = CheckboxDefaults.colors(checkedColor = V.accent, checkmarkColor = V.onPrimary, uncheckedColor = V.muted),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Column(pad.padding(bottom).padding(vertical = 10.dp)) {
            if (changed && live) Muted(stringResource(R.string.apps_reconnect), Modifier.padding(bottom = 6.dp))
            PrimaryButton(stringResource(R.string.apps_done), Modifier.fillMaxWidth(), enabled = changed) {
                onSave(m, chosen.toSet()) // «all» ignores the list; it stays for the next switch back
            }
        }
    }
}
