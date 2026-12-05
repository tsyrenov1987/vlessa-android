package app.vlessa.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.vlessa.Provider
import app.vlessa.Providers
import app.vlessa.R
import app.vlessa.bytes
import app.vlessa.core.Progress
import app.vlessa.core.Status
import app.vlessa.vpn.TunnelState
import kotlinx.coroutines.delay

/** What the screen shows of the saved catalogue. */
data class CatalogueInfo(val present: Boolean, val title: String, val paths: Int, val updatedMs: Long)

@Composable
fun HomeScreen(
    state: TunnelState,
    status: Status,
    progress: Progress,
    catalogue: CatalogueInfo,
    provider: Provider?,
    providers: Providers.Listing?,
    busy: Boolean,
    error: String?,
    onToggle: () -> Unit,
    onAdd: (String) -> Unit,
    onScan: () -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(18.dp))
        PowerCircle(state, enabled = catalogue.present || state !is TunnelState.Off, onClick = onToggle)
        Spacer(Modifier.height(20.dp))
        StatusText(state, progress, catalogue.present)
        Spacer(Modifier.height(24.dp))

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state is TunnelState.On) ConnectionCard(state, status)
            var replacing by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(catalogue.updatedMs) { replacing = false }
            if (catalogue.present && !replacing) {
                provider?.let { AccountCard(it, onOpen) }
                CurrentCard(catalogue, busy, onRefresh = onRefresh, onReplace = { replacing = true })
            } else {
                SubscriptionCard(busy, error, onAdd, onScan, onCancel = if (catalogue.present) ({ replacing = false }) else null)
            }
            if (!catalogue.present) providers?.let { ProvidersCard(it, onOpen) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PowerCircle(state: TunnelState, enabled: Boolean, onClick: () -> Unit) {
    val on = state is TunnelState.On
    val going = state is TunnelState.Loading || state is TunnelState.Proving
    val ring by animateColorAsState(
        when {
            on -> V.green
            going -> V.amber
            state is TunnelState.Failed -> V.red
            else -> V.line
        },
        label = "ring",
    )
    val pulse = rememberInfiniteTransition(label = "pulse")
    val k by pulse.animateFloat(1f, if (going) 1.06f else 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "k")
    Box(
        Modifier.size(196.dp).scale(k).clip(CircleShape).background(ring.copy(alpha = 0.10f))
            .border(3.dp, ring, CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(150.dp).clip(CircleShape).background(V.surface), contentAlignment = Alignment.Center) {
            Icon(if (on) VIcons.Lock else VIcons.LockOpen, null, tint = if (on) V.green else V.primary, modifier = Modifier.size(64.dp))
        }
    }
}

@Composable
private fun StatusText(state: TunnelState, progress: Progress, present: Boolean) {
    val (title, color) = when (state) {
        is TunnelState.On -> stringResource(R.string.v_protected) to V.green
        is TunnelState.Loading, is TunnelState.Proving -> stringResource(R.string.v_connecting) to V.amber
        is TunnelState.Failed -> stringResource(R.string.state_failed) to V.red
        TunnelState.Off -> stringResource(R.string.v_not_protected) to V.text
    }
    Text(title, style = MaterialTheme.typography.headlineSmall, color = color)
    Spacer(Modifier.height(6.dp))
    when (state) {
        TunnelState.Off -> Muted(stringResource(if (present) R.string.v_tap_connect else R.string.v_add_first), center = true)
        TunnelState.Loading -> Muted(stringResource(R.string.state_loading), center = true)
        is TunnelState.Proving -> {
            Muted(stringResource(R.string.state_proving), center = true)
            if (progress.total > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (progress.bytes.toFloat() / progress.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(0.5f), color = V.amber, trackColor = V.line,
                )
            }
        }
        is TunnelState.On -> Muted(stringResource(R.string.v_tap_disconnect), center = true)
        is TunnelState.Failed -> Muted(failText(state), center = true)
    }
}

@Composable
fun failText(state: TunnelState.Failed): String = when (state.reason) {
    TunnelState.Reason.NO_CATALOGUE -> stringResource(R.string.fail_no_catalogue_hint)
    TunnelState.Reason.CATALOGUE -> catalogueReason(state.detail) ?: stringResource(R.string.fail_catalogue_hint)
    TunnelState.Reason.PERMISSION -> stringResource(R.string.fail_permission_hint)
    TunnelState.Reason.ESTABLISH -> stringResource(R.string.fail_establish_hint)
    TunnelState.Reason.TUNNEL -> stringResource(R.string.fail_tunnel_hint)
}

@Composable
private fun ConnectionCard(state: TunnelState.On, status: Status) {
    val now by produceState(System.currentTimeMillis(), state.sinceMs) {
        while (true) { value = System.currentTimeMillis(); delay(1_000) }
    }
    val path = status.paths.firstOrNull { it.id == status.leader } ?: status.paths.firstOrNull { it.id == state.proof.path }
    val rail = path?.rail ?: state.proof.rail
    VCard {
        InfoLine(stringResource(R.string.v_server), path?.label() ?: stringResource(R.string.v_server_auto))
        if (rail.isNotEmpty()) InfoLine(stringResource(R.string.v_protocol), RailNames[rail] ?: rail)
        InfoLine(stringResource(R.string.v_time), clock((now - state.sinceMs).coerceAtLeast(0) / 1000))
    }
}

private fun clock(sec: Long) = "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60)

@Composable
private fun AccountCard(p: Provider, onOpen: (String) -> Unit) {
    val res = LocalResources.current
    VCard {
        CardTitle(p.title.ifBlank { stringResource(R.string.v_account) })
        val nowSec = System.currentTimeMillis() / 1000
        if (p.expire > 0) {
            val days = daysLeft(p.expire, nowSec)
            InfoLine(stringResource(R.string.v_days_left_label), days.toString(), if (days <= 3) V.amber else V.text)
        }
        if (p.total > 0) {
            InfoLine(stringResource(R.string.v_traffic), stringResource(R.string.v_of, res.bytes(p.used), res.bytes(p.total)))
            LinearProgressIndicator(
                progress = { (p.used.toFloat() / p.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
                color = V.accent, trackColor = V.line,
            )
        } else if (p.used > 0) {
            InfoLine(stringResource(R.string.v_traffic), res.bytes(p.used))
        }
        p.announce?.let { Muted(it) }
        p.infoText?.let { Text(it, color = when (p.infoColor) { "red" -> V.red; "green" -> V.green; else -> V.accent }) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            p.renewUrl?.let { u -> SecondaryButton(stringResource(R.string.v_renew), Modifier.weight(1f)) { onOpen(u) } }
            p.supportUrl?.let { u -> SecondaryButton(stringResource(R.string.v_support), Modifier.weight(1f)) { onOpen(u) } }
        }
    }
}

@Composable
private fun CurrentCard(c: CatalogueInfo, busy: Boolean, onRefresh: () -> Unit, onReplace: () -> Unit) {
    VCard {
        CardTitle(stringResource(R.string.v_sub_title))
        Text(c.title.ifBlank { stringResource(R.string.v_sub_unnamed) }, color = V.text)
        Muted(stringResource(R.string.v_paths, c.paths))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.v_refresh), Modifier.weight(1f), VIcons.Refresh, enabled = !busy, onClick = onRefresh)
            SecondaryButton(stringResource(R.string.v_replace), Modifier.weight(1f), enabled = !busy, onClick = onReplace)
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = V.accent, trackColor = V.line)
    }
}

@Composable
private fun SubscriptionCard(busy: Boolean, error: String?, onAdd: (String) -> Unit, onScan: () -> Unit, onCancel: (() -> Unit)?) {
    var text by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    VCard {
        CardTitle(stringResource(R.string.v_sub_title))
        Muted(stringResource(R.string.v_sub_text))
        VField(text, { text = it }, stringResource(R.string.v_sub_hint))
        error?.let { Text(it, color = V.red, style = MaterialTheme.typography.bodyMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.v_paste), Modifier.weight(1f), VIcons.Paste, enabled = !busy) {
                clipboard.getText()?.text?.trim()?.let { text = it }
            }
            PrimaryButton(stringResource(R.string.v_add), Modifier.weight(1f), enabled = !busy && text.isNotBlank()) { onAdd(text.trim()) }
        }
        SecondaryButton(stringResource(R.string.v_scan), Modifier.fillMaxWidth(), VIcons.Qr, enabled = !busy, onClick = onScan)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = V.accent, trackColor = V.line)
        onCancel?.let { TextButton(onClick = it, enabled = !busy) { Text(stringResource(R.string.v_cancel), color = V.muted) } }
    }
}

@Composable
fun ProvidersCard(list: Providers.Listing, onOpen: (String) -> Unit) {
    VCard {
        CardTitle(stringResource(R.string.v_where_title))
        Muted(stringResource(R.string.v_where_text))
        list.items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = V.text, style = MaterialTheme.typography.bodyLarge)
                    if (item.description.isNotBlank()) Muted(item.description)
                }
                TextButton(onClick = { onOpen(item.url) }) { Text(stringResource(R.string.v_open), color = V.accent) }
            }
        }
        list.contact?.let { c ->
            Muted(stringResource(R.string.v_ads, c), Modifier.clickable { onOpen(if ("@" in c && !c.contains(":")) "mailto:$c" else c) })
        }
    }
}
