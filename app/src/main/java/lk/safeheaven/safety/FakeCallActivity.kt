package lk.safeheaven.safety

import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import android.content.Context
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.ui.Lang
import lk.safeheaven.sos.Alarms
import lk.safeheaven.trip.Notifications
import lk.safeheaven.ui.theme.SafeHeavenTheme

/**
 * A believable incoming call to get out of an uncomfortable situation. Plain, generic call screen
 * (not a copy of any phone maker's), the phone's own ringtone, and a running timer once answered.
 */
class FakeCallActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null
    private var answered by mutableStateOf(false)
    private var answeredAt by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(NotificationManager::class.java).cancel(Notifications.ID_FAKECALL)
        val name = intent.getStringExtra(Alarms.EXTRA_NAME) ?: getString(R.string.fc_default_name)
        startRinging()
        setContent { SafeHeavenTheme { CallScreen(name) } }
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    private fun startRinging() {
        ringtone = runCatching {
            RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                isLooping = true
                play()
            }
        }.getOrNull()
        runCatching {
            getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 700), 0))
        }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }
        runCatching { getSystemService(Vibrator::class.java)?.cancel() }
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }

    @Composable
    private fun CallScreen(name: String) {
        var now by androidx.compose.runtime.remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
        // Like a real call, an unanswered ring stops after 45 seconds.
        LaunchedEffect(answered) { if (!answered) { delay(45_000); finish() } }

        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1C2A3A), Color(0xFF0E141C))))
                .statusBarsPadding().navigationBarsPadding().padding(28.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (answered) "%02d:%02d".format((now - answeredAt) / 60_000, (now - answeredAt) / 1000 % 60) else stringResource(R.string.fc_incoming),
                    color = Color(0xFFB8C4D0), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier.size(104.dp).clip(CircleShape).background(Color(0xFF3A5068)),
                    contentAlignment = Alignment.Center,
                ) { Text(name.take(1).uppercase(), color = Color.White, fontSize = 44.sp) }
                Spacer(Modifier.height(18.dp))
                Text(name, color = Color.White, fontSize = 34.sp)
                Text(stringResource(R.string.fc_mobile), color = Color(0xFFB8C4D0), style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 36.dp),
                horizontalArrangement = if (answered) Arrangement.SpaceEvenly else Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (answered) {
                    RoundButton(Icons.Rounded.MicOff, stringResource(R.string.fc_mute), Color(0xFF2B3A4C)) {}
                    RoundButton(Icons.Rounded.CallEnd, stringResource(R.string.fc_end), Color(0xFFE5484D)) { finish() }
                    RoundButton(Icons.Rounded.VolumeUp, stringResource(R.string.fc_speaker), Color(0xFF2B3A4C)) {}
                } else {
                    RoundButton(Icons.Rounded.CallEnd, stringResource(R.string.fc_decline), Color(0xFFE5484D)) { finish() }
                    RoundButton(Icons.Rounded.Call, stringResource(R.string.fc_answer), Color(0xFF30A46C)) {
                        stopRinging()
                        answeredAt = System.currentTimeMillis()
                        answered = true
                    }
                }
            }
        }
    }

    @Composable
    private fun RoundButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledIconButton(
                onClick = onClick, modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = color, contentColor = Color.White),
            ) { Icon(icon, label, modifier = Modifier.size(32.dp)) }
            Text(label, color = Color(0xFFB8C4D0), style = MaterialTheme.typography.labelMedium)
        }
    }
}
