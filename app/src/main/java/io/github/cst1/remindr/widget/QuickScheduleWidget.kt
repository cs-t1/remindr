package io.github.cst1.remindr.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.cst1.remindr.MainActivity
import io.github.cst1.remindr.container
import io.github.cst1.remindr.domain.QuickSchedule
import io.github.cst1.remindr.ui.common.PillTint
import io.github.cst1.remindr.ui.common.emojiFor

class QuickScheduleWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val schedules = context.container.settings.current().quickSchedules
        provideContent { GlanceTheme { Content(context, schedules) } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { GlanceTheme { Content(context, QuickSchedule.DEFAULTS) } }
    }

    companion object {
        suspend fun refresh(context: Context) {
            runCatching { QuickScheduleWidget().updateAll(context) }
        }
    }
}

@Composable
private fun Content(context: Context, schedules: List<QuickSchedule>) {
    val size = LocalSize.current
    val columns = if (size.width >= 300.dp) 3 else 2
    val rows = (((size.height.value - 44) / 52).toInt()).coerceIn(1, 4)
    val shown = schedules.take(columns * rows)
    Column(GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(12.dp)) {
        Text(
            "Schedule today",
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            modifier = GlanceModifier.padding(start = 4.dp, bottom = 8.dp),
        )
        if (shown.isEmpty()) {
            Text("Add quick schedules in remindr's settings", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
        }
        shown.chunked(columns).forEachIndexed { r, row ->
            if (r > 0) Spacer(GlanceModifier.height(6.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                row.forEachIndexed { i, q ->
                    if (i > 0) Spacer(GlanceModifier.width(6.dp))
                    Pill(context, q, PillTint.entries[schedules.indexOf(q) % PillTint.entries.size], GlanceModifier.defaultWeight())
                }
                repeat(columns - row.size) {
                    Spacer(GlanceModifier.width(6.dp))
                    Spacer(GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

@Composable
private fun Pill(context: Context, q: QuickSchedule, tint: PillTint, modifier: GlanceModifier) {
    val open = Intent(context, MainActivity::class.java)
        .setData(Uri.parse("remindr://quick/${Uri.encode(q.name)}"))
        .putExtra(MainActivity.EXTRA_QUICK_SCHEDULE, q.name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val fg = ColorProvider(Color(tint.onLight), Color(tint.onDark))
    Row(
        modifier = modifier.height(46.dp).background(ColorProvider(Color(tint.light), Color(tint.dark))).cornerRadius(20.dp)
            .padding(horizontal = 10.dp).clickable(actionStartActivity(open)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(emojiFor(q.name), style = TextStyle(fontSize = 15.sp))
        Spacer(GlanceModifier.width(6.dp))
        Column {
            Text(q.name, style = TextStyle(color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            Text(if (q.flexible) "≥ ${q.minutes} min" else "${q.minutes} min", style = TextStyle(color = fg, fontSize = 10.sp), maxLines = 1)
        }
    }
}

class QuickScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickScheduleWidget()
}
