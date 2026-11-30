package lk.safeheaven.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import lk.safeheaven.ui.theme.Sh

private val CardShape = RoundedCornerShape(24.dp)
private val Pill = RoundedCornerShape(50)

@Composable
fun ShCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(Sh.Surface.copy(alpha = 0.92f))
            .border(1.dp, Sh.Outline.copy(alpha = 0.7f), CardShape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Sh.Rose, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = Pill,
        colors = ButtonDefaults.buttonColors(
            containerColor = color, contentColor = Sh.OnRose,
            disabledContainerColor = Sh.SurfaceHigh, disabledContentColor = Sh.Muted,
        ),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = Pill,
        border = BorderStroke(1.dp, Sh.Outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Sh.Bone),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Sh.Rose, checkedThumbColor = Sh.OnRose),
        )
    }
}

/** Soft tinted chip: the colour carries the meaning, the text stays readable. */
@Composable
fun StatusPill(text: String, color: Color) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(Pill).background(color.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 5.dp),
    )
}
