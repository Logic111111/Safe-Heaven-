package lk.safeheaven.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.ui.theme.Outfit
import lk.safeheaven.ui.theme.Sh

private val CardShape = RoundedCornerShape(24.dp)

@Composable
fun GlassCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(CardShape)
            .background(Brush.verticalGradient(listOf(Sh.SurfaceHigh.copy(alpha = 0.95f), Sh.Surface.copy(alpha = 0.95f))))
            .border(1.dp, Sh.Outline.copy(alpha = 0.7f), CardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = Sh.Bone) }
        }
        Column {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Sh.Bone)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Sh.Muted) }
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, accent: Color, size: Int = 44) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = accent, modifier = Modifier.size((size * 0.55f).dp)) }
}

@Composable
fun FeatureTile(icon: ImageVector, title: String, subtitle: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GlassCard(modifier, onClick = onClick) {
        IconBadge(icon, accent)
        Text(title, style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Sh.Muted, maxLines = 2, minLines = 2)
    }
}

/** Expanding soft rings behind the SOS orb and on the active-SOS screen. */
@Composable
fun PulseRings(color: Color, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "pulse")
    val phases = (0 until 3).map { i ->
        t.animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart, StartOffset(i * 800)),
            label = "ring$i",
        )
    }
    Canvas(modifier) {
        val maxR = size.minDimension / 2
        phases.forEach { p ->
            val f = p.value
            drawCircle(color.copy(alpha = (1f - f) * 0.35f), radius = maxR * (0.55f + 0.45f * f))
        }
    }
}

/**
 * Press and hold for [holdMs] to fire: a ring fills while held, so a pocket tap never texts anyone.
 * Screen readers get a plain double-tap action instead.
 */
@Composable
fun SosHoldButton(label: String, sublabel: String, holdMs: Long = 1500, onTriggered: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val fire by rememberUpdatedState(onTriggered)
    Box(
        Modifier.size(250.dp)
            .semantics {
                role = Role.Button
                contentDescription = "$label. $sublabel"
                onClick(label) { fire(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        progress.animateTo(1f, tween(holdMs.toInt(), easing = LinearEasing))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        fire()
                    }
                    tryAwaitRelease()
                    job.cancel()
                    scope.launch { progress.animateTo(0f, tween(300)) }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        PulseRings(Sh.Rose, Modifier.fillMaxSize())
        Box(
            Modifier.size(176.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFFFF9BBB), Sh.Rose, Sh.RoseDeep)))
                .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SOS", style = MaterialTheme.typography.displayMedium.copy(fontFamily = Outfit), color = Sh.OnRose)
                Text(label, style = MaterialTheme.typography.labelMedium, color = Sh.OnRose, textAlign = TextAlign.Center)
            }
        }
        Canvas(Modifier.size(196.dp)) {
            val stroke = 6.dp.toPx()
            drawArc(
                Color.White.copy(alpha = 0.9f), -90f, 360f * progress.value, false,
                topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun Avatar(name: String, color: Color) {
    val initials = name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(color.copy(alpha = 0.22f)).border(1.dp, color.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(initials.ifEmpty { "?" }, style = MaterialTheme.typography.titleMedium, color = color) }
}

/** Small centred caption row used under hero elements. */
@Composable
fun Caption(text: String, color: Color = Sh.Muted) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
}
