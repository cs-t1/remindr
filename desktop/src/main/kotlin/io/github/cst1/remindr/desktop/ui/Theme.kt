package io.github.cst1.remindr.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.domain.Energy

private val Light = lightColorScheme(
    primary = Color(0xFF5B4FC4),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E1FF),
    onPrimaryContainer = Color(0xFF1C1563),
    secondaryContainer = Color(0xFFE4F3EE),
    onSecondaryContainer = Color(0xFF0B4A3A),
    tertiaryContainer = Color(0xFFFFE9CC),
    onTertiaryContainer = Color(0xFF5A3500),
    background = Color(0xFFF7F6F3),
    surface = Color(0xFFF7F6F3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F1EE),
    surfaceContainer = Color(0xFFEDECE8),
    surfaceContainerHigh = Color(0xFFE7E6E2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC7BFFF),
    onPrimary = Color(0xFF2B2377),
    primaryContainer = Color(0xFF423A9E),
    onPrimaryContainer = Color(0xFFE6E1FF),
    secondaryContainer = Color(0xFF15463A),
    onSecondaryContainer = Color(0xFFBDEBDC),
    tertiaryContainer = Color(0xFF5A3A0C),
    onTertiaryContainer = Color(0xFFFFDDB0),
    background = Color(0xFF131316),
    surface = Color(0xFF131316),
    surfaceContainerLowest = Color(0xFF0E0E11),
    surfaceContainerLow = Color(0xFF1B1B1F),
    surfaceContainer = Color(0xFF1F1F23),
    surfaceContainerHigh = Color(0xFF29292E),
)

private val RemindrShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun RemindrTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, shapes = RemindrShapes, content = content)
}

data class Tint(val container: Color, val content: Color)

@Composable
fun energyTint(energy: Energy?): Tint {
    val dark = isSystemInDarkTheme()
    return when (energy) {
        Energy.HIGH -> if (dark) Tint(Color(0xFF4A3A10), Color(0xFFFFE08A)) else Tint(Color(0xFFFFF0C2), Color(0xFF6B4D00))
        Energy.MEDIUM -> if (dark) Tint(Color(0xFF173A4A), Color(0xFFB8E3F5)) else Tint(Color(0xFFDDF1FA), Color(0xFF0B4560))
        Energy.LOW -> if (dark) Tint(Color(0xFF2E2E36), Color(0xFFD3D3E0)) else Tint(Color(0xFFEDEDF3), Color(0xFF3F3F4F))
        null -> if (dark) Tint(Color(0xFF26262B), Color(0xFFE4E4E8)) else Tint(Color(0xFFEFEEEA), Color(0xFF2A2A2E))
    }
}

@Composable
fun calendarTint(color: Int): Tint {
    val base = Color(color or 0xFF000000.toInt())
    return if (isSystemInDarkTheme()) {
        Tint(lerp(base, Color(0xFF131316), 0.72f), lerp(base, Color.White, 0.7f))
    } else {
        Tint(lerp(base, Color.White, 0.84f), lerp(base, Color.Black, 0.55f))
    }
}

fun solid(color: Int) = Color(color or 0xFF000000.toInt())
