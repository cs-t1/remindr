package io.github.cst1.remindr.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils

enum class Blob { COOKIE, SUNNY, CLOVER, BURST, FLOWER, SCALLOP }

@Composable
fun Blob.shape(): Shape = when (this) {
    Blob.COOKIE -> MaterialShapes.Cookie9Sided
    Blob.SUNNY -> MaterialShapes.Sunny
    Blob.CLOVER -> MaterialShapes.Clover4Leaf
    Blob.BURST -> MaterialShapes.SoftBurst
    Blob.FLOWER -> MaterialShapes.Flower
    Blob.SCALLOP -> MaterialShapes.Cookie12Sided
}.toShape()

@Composable
fun ShapeBadge(icon: ImageVector, tint: PillTint, blob: Blob, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(modifier.size(size).clip(blob.shape()).background(tint.content()), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint.container(), modifier = Modifier.size(size / 2))
    }
}

@Composable
fun BoxScope.Decor(color: Color, top: Blob = Blob.SUNNY, bottom: Blob = Blob.COOKIE) {
    Box(Modifier.align(Alignment.TopEnd).offset(x = 44.dp, y = (-52).dp).size(180.dp).clip(top.shape()).background(color.copy(alpha = 0.13f)))
    Box(Modifier.align(Alignment.BottomEnd).offset(x = (-64).dp, y = 70.dp).size(132.dp).clip(bottom.shape()).background(color.copy(alpha = 0.09f)))
}

@Composable
fun BoxScope.SmallDecor(color: Color, blob: Blob) {
    Box(Modifier.align(Alignment.TopEnd).offset(x = 30.dp, y = (-30).dp).size(104.dp).clip(blob.shape()).background(color.copy(alpha = 0.08f)))
}

data class Vivid(val brush: Brush, val deep: Color)

@Composable
fun vivid(color: Int?): Vivid {
    val dark = isSystemInDarkTheme()
    if (color == null) {
        val from = if (dark) Color(0xFF4530C9) else Color(0xFF5A3FF0)
        val to = if (dark) Color(0xFF006B5B) else Color(0xFF00A28A)
        return Vivid(Brush.linearGradient(listOf(from, to)), from)
    }
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color or 0xFF000000.toInt(), hsl)
    val saturation = if (hsl[1] < 0.12f) hsl[1] else hsl[1].coerceIn(0.5f, 0.85f)
    var lightness = if (dark) 0.36f else 0.46f
    fun tone(hueShift: Float, lift: Float) =
        ColorUtils.HSLToColor(floatArrayOf((hsl[0] + hueShift + 360f) % 360f, saturation, (lightness + lift).coerceIn(0f, 1f)))
    while (lightness > 0.2f && ColorUtils.calculateLuminance(tone(28f, 0.06f)) > 0.2) lightness -= 0.03f
    val from = Color(tone(0f, 0f))
    return Vivid(Brush.linearGradient(listOf(from, Color(tone(28f, 0.06f)))), from)
}
