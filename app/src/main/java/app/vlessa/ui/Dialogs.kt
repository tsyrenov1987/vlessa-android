package app.vlessa.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.vlessa.R

@Composable
private fun VDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: Pair<String, () -> Unit>,
    dismiss: Pair<String, () -> Unit>? = null,
    extra: Pair<String, () -> Unit>? = null,
    dismissible: Boolean = true,
    body: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = { if (dismissible) onDismiss() },
    containerColor = V.card,
    titleContentColor = V.text,
    textContentColor = V.text,
    title = { Text(title) },
    text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { body() } },
    confirmButton = { TextButton(onClick = confirm.second) { Text(confirm.first, color = V.accent) } },
    dismissButton = {
        Column {
            extra?.let { TextButton(onClick = it.second) { Text(it.first, color = V.accent) } }
            dismiss?.let { TextButton(onClick = it.second) { Text(it.first, color = V.muted) } }
        }
    },
)

/** Android, or a maker's cleaner, closed the app while the tunnel ran. */
@Composable
fun KilledDialog(cleaner: Boolean, onAutostart: (() -> Unit)?, onOpen: () -> Unit, onDismiss: () -> Unit) {
    if (cleaner) VDialog(
        stringResource(R.string.killed_clean_title), onDismiss,
        confirm = stringResource(R.string.killed_ok) to onDismiss,
    ) { Text(stringResource(R.string.killed_clean_text)) }
    else VDialog(
        stringResource(R.string.killed_title), onDismiss,
        confirm = stringResource(R.string.killed_open) to onOpen,
        dismiss = stringResource(R.string.killed_later) to onDismiss,
        extra = onAutostart?.let { stringResource(R.string.killed_autostart) to it },
    ) { Text(stringResource(R.string.killed_text)) }
}

@Composable
fun UpdateReadyDialog(onRestart: () -> Unit, onLater: () -> Unit) = VDialog(
    stringResource(R.string.update_ready_title), onLater,
    confirm = stringResource(R.string.update_restart) to onRestart,
    dismiss = stringResource(R.string.update_later) to onLater,
) { Text(stringResource(R.string.update_ready_text)) }

/** Asked once an Provider subscription is in; nothing is sent until the person answers. */
@Composable
fun JournalConsentDialog(onAnswer: (Boolean) -> Unit) = VDialog(
    stringResource(R.string.journal_title), {},
    confirm = stringResource(R.string.journal_allow) to { onAnswer(true) },
    dismiss = stringResource(R.string.journal_deny) to { onAnswer(false) },
    dismissible = false,
) {
    Text(stringResource(R.string.journal_what))
    Text("\n" + stringResource(R.string.journal_never))
    Text("\n" + stringResource(R.string.journal_where), color = V.muted)
}
