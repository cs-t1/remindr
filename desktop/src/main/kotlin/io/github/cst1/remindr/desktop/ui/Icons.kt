package io.github.cst1.remindr.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object RemindrIcons {
    val Sun: ImageVector = ImageVector.Builder("Sun", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(16f, 12f)
            arcToRelative(4f, 4f, 0f, true, true, -8f, 0f)
            arcToRelative(4f, 4f, 0f, true, true, 8f, 0f)
            moveTo(12f, 2f); lineTo(12f, 4f)
            moveTo(12f, 20f); lineTo(12f, 22f)
            moveTo(2f, 12f); lineTo(4f, 12f)
            moveTo(20f, 12f); lineTo(22f, 12f)
            moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
            moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
            moveTo(4.93f, 19.07f); lineTo(6.34f, 17.66f)
            moveTo(17.66f, 6.34f); lineTo(19.07f, 4.93f)
        }
    }.build()

    val Sparkle: ImageVector = ImageVector.Builder("Sparkle", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(10f, 4f); lineTo(11.8f, 11.2f); lineTo(19f, 13f); lineTo(11.8f, 14.8f)
            lineTo(10f, 22f); lineTo(8.2f, 14.8f); lineTo(1f, 13f); lineTo(8.2f, 11.2f); close()
            moveTo(18f, 2f); lineTo(18.9f, 5.1f); lineTo(22f, 6f); lineTo(18.9f, 6.9f)
            lineTo(18f, 10f); lineTo(17.1f, 6.9f); lineTo(14f, 6f); lineTo(17.1f, 5.1f); close()
        }
    }.build()
}
