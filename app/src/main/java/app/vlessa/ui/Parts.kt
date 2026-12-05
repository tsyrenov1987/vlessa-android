package app.vlessa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vlessa.R

/** The round purple V with the word next to it: the top bar's middle and the drawer's head. */
@Composable
fun Logo(modifier: Modifier = Modifier, size: Int = 28) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(V.logo), contentAlignment = Alignment.Center) {
            Text("V", color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size * 0.55f).sp)
        }
        Spacer(Modifier.width(10.dp))
        Text("VLESSA", color = V.text, fontWeight = FontWeight.Bold, fontSize = (size * 0.62f).sp, letterSpacing = 3.sp)
    }
}

/** The bar on every page: the menu at home, a back arrow elsewhere, the logo or the page's name in the middle. */
@Composable
fun TopBar(title: String?, icon: ImageVector, iconLabel: String, onIcon: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp)) {
        IconButton(onClick = onIcon, modifier = Modifier.align(Alignment.CenterStart)) {
            Icon(icon, contentDescription = iconLabel, tint = V.text)
        }
        if (title == null) Logo(Modifier.align(Alignment.Center))
        else Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
fun VCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(V.card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun CardTitle(text: String) = Text(text, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = V.text)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, center: Boolean = false) = Text(
    text, color = V.muted, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = modifier,
    textAlign = if (center) TextAlign.Center else null,
)

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick = onClick, enabled = enabled, modifier = modifier.height(48.dp), shape = RoundedCornerShape(14.dp),
    colors = ButtonDefaults.buttonColors(containerColor = V.primary, contentColor = V.onPrimary),
) { Text(text) }

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(48.dp), shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, V.line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = V.text),
    ) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }

@Composable
fun VField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, singleLine: Boolean = false) =
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = singleLine, maxLines = if (singleLine) 1 else 4, shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = V.accent, unfocusedBorderColor = V.line, focusedLabelColor = V.accent, cursorColor = V.accent,
        ),
    )

/** A row of the drawer or of a list: icon, text, an optional line under it. */
@Composable
fun MenuRow(icon: ImageVector, text: String, sub: String? = null, tint: Color = V.text, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(text, color = tint, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
            sub?.let { Muted(it) }
        }
    }
}

/** Two words in a line: what, and its value on the right. */
@Composable
fun InfoLine(label: String, value: String, valueColor: Color = V.text) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Muted(label, Modifier.weight(1f))
        Text(value, color = valueColor, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End)
    }
}

@Composable
fun backLabel() = stringResource(R.string.v_back)
