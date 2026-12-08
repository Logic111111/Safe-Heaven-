package lk.safeheaven.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.data.AlertLog
import lk.safeheaven.trip.SmsFallback
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.IconBadge
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.theme.Sh
import java.text.DateFormat
import java.util.Date

@Composable
fun AlertsScreen(onBack: () -> Unit) {
    val entries by AlertLog.entries.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.alerts_sent), stringResource(R.string.alerts_sub), onBack)
        WhoSeesCard()
        if (entries.isEmpty()) Caption(stringResource(R.string.alerts_empty))
        entries.forEach { EntryCard(it) }
    }
}

/** AlertLog kinds are stored in English; show them in her language. */
@Composable
internal fun kindLabel(kind: String): String = when (kind) {
    "SOS" -> stringResource(R.string.kind_sos)
    "SOS sent again" -> stringResource(R.string.kind_sos_again)
    "I'm safe" -> stringResource(R.string.kind_safe)
    "Trip alarm" -> stringResource(R.string.kind_trip_alarm)
    "Trip started" -> stringResource(R.string.kind_trip_started)
    "Arrived safely" -> stringResource(R.string.kind_arrived)
    "Taxi plate" -> stringResource(R.string.kind_taxi)
    "Test text" -> stringResource(R.string.kind_test)
    "Low battery" -> stringResource(R.string.kind_low_battery)
    else -> kind
}

@Composable
private fun WhoSeesCard() {
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.who_sees), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
        Helper(Icons.Rounded.Sms, Sh.Rose, stringResource(R.string.your_circle), stringResource(R.string.who_circle_body))
        Helper(Icons.Rounded.Storefront, Sh.Mint, stringResource(R.string.who_havens), stringResource(R.string.who_havens_body))
        Helper(Icons.Rounded.Bluetooth, Sh.Lavender, stringResource(R.string.who_phones), stringResource(R.string.who_phones_body))
    }
}

@Composable
private fun Helper(icon: ImageVector, color: Color, title: String, body: String) {
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon, color, 36)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = Sh.Bone)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        }
    }
}

@Composable
private fun EntryCard(e: AlertLog.Entry) {
    val ctx = LocalContext.current
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val (icon, color) = when {
        e.kind.startsWith("SOS") || e.kind == "Trip alarm" -> Icons.Rounded.NotificationsActive to Sh.Rose
        e.kind == "I'm safe" || e.kind == "Arrived safely" -> Icons.Rounded.CheckCircle to Sh.Mint
        e.kind == "Taxi plate" -> Icons.Rounded.PhotoCamera to Sh.Gold
        else -> Icons.Rounded.DirectionsCar to Sh.Lavender
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(icon, color)
            Column(Modifier.weight(1f)) {
                Text(kindLabel(e.kind), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(fmt.format(Date(e.timeMs)), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            }
        }
        e.havens?.let {
            Text(if (it > 0) stringResource(R.string.alerts_havens, it) else stringResource(R.string.alerts_cloud), style = MaterialTheme.typography.bodySmall, color = Sh.Mint)
        }
        e.contacts.forEach { c ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${c.name}  ${c.phone}", style = MaterialTheme.typography.bodyMedium, color = Sh.Bone, modifier = Modifier.weight(1f))
                StatusPill(smsLabel(c.status), smsColor(c.status))
            }
        }
        if (e.lat != null && e.lon != null) {
            TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SmsFallback.mapLink(e.lat, e.lon))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text(stringResource(R.string.alerts_see_location), color = Sh.Rose) }
        }
    }
}
