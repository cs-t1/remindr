package io.github.cst1.remindr.ui.theme

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.cst1.remindr.container
import kotlinx.coroutines.flow.map
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.cst1.remindr.domain.Energy

private val Light = lightColorScheme(
    primary = Color(0xFF5A3FF0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2DBFF),
    onPrimaryContainer = Color(0xFF1A0B66),
    secondary = Color(0xFFE8552F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBCF),
    onSecondaryContainer = Color(0xFF5A1A06),
    tertiary = Color(0xFF008F7A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC5F3E6),
    onTertiaryContainer = Color(0xFF00382F),
    background = Color(0xFFFBF7F1),
    onBackground = Color(0xFF1B1A1F),
    surface = Color(0xFFFBF7F1),
    onSurface = Color(0xFF1B1A1F),
    surfaceVariant = Color(0xFFECE6DD),
    onSurfaceVariant = Color(0xFF55505C),
    outline = Color(0xFF8A8491),
    outlineVariant = Color(0xFFD9D2C8),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F1EA),
    surfaceContainer = Color(0xFFF0EBE3),
    surfaceContainerHigh = Color(0xFFEAE4DC),
    surfaceContainerHighest = Color(0xFFE4DED5),
    inverseSurface = Color(0xFF26232B),
    inverseOnSurface = Color(0xFFF6F1EA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFBBAAFF),
    onPrimary = Color(0xFF2A1690),
    primaryContainer = Color(0xFF4530C9),
    onPrimaryContainer = Color(0xFFE7E0FF),
    secondary = Color(0xFFFFB59E),
    onSecondary = Color(0xFF5F1602),
    secondaryContainer = Color(0xFF86290D),
    onSecondaryContainer = Color(0xFFFFDBCF),
    tertiary = Color(0xFF62DBC2),
    onTertiary = Color(0xFF00382E),
    tertiaryContainer = Color(0xFF005143),
    onTertiaryContainer = Color(0xFFC5F3E6),
    background = Color(0xFF121115),
    onBackground = Color(0xFFE9E4EC),
    surface = Color(0xFF121115),
    onSurface = Color(0xFFE9E4EC),
    surfaceVariant = Color(0xFF2E2B33),
    onSurfaceVariant = Color(0xFFC9C3CF),
    outline = Color(0xFF938D99),
    outlineVariant = Color(0xFF3A3640),
    surfaceContainerLowest = Color(0xFF1C1A21),
    surfaceContainerLow = Color(0xFF1A191E),
    surfaceContainer = Color(0xFF1F1D24),
    surfaceContainerHigh = Color(0xFF29272F),
    surfaceContainerHighest = Color(0xFF34313A),
    inverseSurface = Color(0xFFE9E4EC),
    inverseOnSurface = Color(0xFF2F2C35),
)

val RemindrShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private fun TextStyle.set(weight: FontWeight, tracking: Double = 0.0) =
    copy(fontWeight = weight, letterSpacing = tracking.em, fontFeatureSettings = "tnum")

private val base = Typography()

val RemindrTypography = Typography(
    displayLarge = base.displayLarge.set(FontWeight.Medium, -0.03),
    displayMedium = base.displayMedium.set(FontWeight.Medium, -0.025),
    displaySmall = base.displaySmall.set(FontWeight.SemiBold, -0.02),
    headlineLarge = base.headlineLarge.set(FontWeight.SemiBold, -0.02),
    headlineMedium = base.headlineMedium.set(FontWeight.SemiBold, -0.015),
    headlineSmall = base.headlineSmall.set(FontWeight.SemiBold, -0.01),
    titleLarge = base.titleLarge.set(FontWeight.SemiBold, -0.01),
    titleMedium = base.titleMedium.set(FontWeight.SemiBold),
    titleSmall = base.titleSmall.set(FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontFeatureSettings = "tnum"),
    bodyMedium = base.bodyMedium.copy(fontFeatureSettings = "tnum"),
    bodySmall = base.bodySmall.copy(fontFeatureSettings = "tnum"),
    labelLarge = base.labelLarge.set(FontWeight.SemiBold),
    labelMedium = base.labelMedium.set(FontWeight.SemiBold),
    labelSmall = base.labelSmall.set(FontWeight.SemiBold, 0.02),
)

@Composable
fun RemindrTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val wallpaper by remember { context.container.settings.settings.map { it.wallpaperColors } }.collectAsState(initial = false)
    val scheme = when {
        wallpaper && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        wallpaper && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = RemindrShapes,
        typography = RemindrTypography,
        content = content,
    )
}

data class Tint(val container: Color, val content: Color)

@Composable
fun energyTint(energy: Energy?): Tint {
    val dark = isSystemInDarkTheme()
    return when (energy) {
        Energy.HIGH -> if (dark) Tint(Color(0xFF574410), Color(0xFFFFE08A)) else Tint(Color(0xFFFFE594), Color(0xFF5A4000))
        Energy.MEDIUM -> if (dark) Tint(Color(0xFF1D3F66), Color(0xFFCFE4FF)) else Tint(Color(0xFFC6E2FF), Color(0xFF0F3B6E))
        Energy.LOW -> if (dark) Tint(Color(0xFF37307A), Color(0xFFDCD6FF)) else Tint(Color(0xFFDCD4FF), Color(0xFF2B1F85))
        null -> if (dark) Tint(Color(0xFF26262B), Color(0xFFE4E4E8)) else Tint(Color(0xFFEFEEEA), Color(0xFF2A2A2E))
    }
}

@Composable
fun calendarTint(color: Int): Tint {
    val dark = isSystemInDarkTheme()
    val base = Color(color or 0xFF000000.toInt())
    return if (dark) {
        Tint(lerp(base, Color(0xFF131316), 0.72f), lerp(base, Color.White, 0.7f))
    } else {
        Tint(lerp(base, Color.White, 0.84f), lerp(base, Color.Black, 0.55f))
    }
}

private fun lerp(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)
