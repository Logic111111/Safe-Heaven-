package lk.safeheaven.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** "Midnight Rose": deep plum, rose and lavender. Dark on purpose: readable at night, discreet in a taxi. */
object Sh {
    val Ink = Color(0xFF170F1F)
    val InkDeep = Color(0xFF0E0913)
    val Surface = Color(0xFF221829)
    val SurfaceHigh = Color(0xFF2E2238)
    val Outline = Color(0xFF41304D)
    val Rose = Color(0xFFF2789F)
    val RoseDeep = Color(0xFFD6517D)
    val Lavender = Color(0xFFB9A3F5)
    val Mint = Color(0xFF8FE3C6)
    val Gold = Color(0xFFF5C27A)
    val Bone = Color(0xFFFBEFF4)
    val Muted = Color(0xFFB7A4BC)
    val Danger = Color(0xFFFF5C7A)
    val OnRose = Color(0xFF2A0F1E)

    val background = Brush.verticalGradient(listOf(Color(0xFF26153A), Ink, InkDeep))
    val sosBackground = Brush.verticalGradient(listOf(Color(0xFF4A1530), Color(0xFF2A0F22), InkDeep))
}

private val Dark = darkColorScheme(
    primary = Sh.Rose,
    onPrimary = Sh.OnRose,
    secondary = Sh.Lavender,
    onSecondary = Sh.Ink,
    tertiary = Sh.Mint,
    background = Sh.Ink,
    onBackground = Sh.Bone,
    surface = Sh.Surface,
    onSurface = Sh.Bone,
    surfaceVariant = Sh.SurfaceHigh,
    onSurfaceVariant = Sh.Muted,
    outline = Sh.Outline,
    error = Sh.Danger,
)

@Composable
fun SafeHeavenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dark, typography = ShTypography) {
        // Screens draw on our own gradient, not a Surface, so text without a colour would default to black.
        CompositionLocalProvider(LocalContentColor provides Sh.Bone, content = content)
    }
}
