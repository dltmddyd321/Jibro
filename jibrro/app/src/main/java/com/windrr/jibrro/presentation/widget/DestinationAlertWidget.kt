package com.windrr.jibrro.presentation.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.windrr.jibrro.R
import com.windrr.jibrro.data.model.Destination
import com.windrr.jibrro.presentation.activity.LikeStationActivity
import com.windrr.jibrro.presentation.widget.di.WidgetEntryPoint
import dagger.hilt.EntryPoints

private val text = ColorProvider(day = Color(0xFF131B26), night = Color(0xFFE3E9F1))
private val subtle = ColorProvider(day = Color(0xFF4A5666), night = Color(0xFFB6C1CF))
private val accent = ColorProvider(day = Color(0xFF1D3557), night = Color(0xFFFFCD3C))

/** One-tap entry to destination alerts: shows the current destination and opens the alert screen. */
class DestinationAlertWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val destinations = EntryPoints.get(context, WidgetEntryPoint::class.java).getDestinationUseCase()()
        val open = Intent(context, LikeStationActivity::class.java)
            .putExtra("startMode", "destination")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        provideContent {
            val destination by destinations.collectAsState(initial = null)
            DestinationWidgetContent(destination, open)
        }
    }
}

class DestinationAlertWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = DestinationAlertWidget()
}

@Composable
private fun DestinationWidgetContent(destination: Destination?, open: Intent) {
    val compact = LocalSize.current.height < 90.dp
    Row(
        GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(ImageProvider(R.drawable.widget_panel)).cornerRadius(24.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable(actionStartActivity(open)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            ImageProvider(R.drawable.jibro_train_cat), null,
            GlanceModifier.size(if (compact) 36.dp else 48.dp)
        )
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(
                if (destination != null) "목적지 알림 켜짐" else "목적지 알림",
                style = TextStyle(color = if (destination != null) accent else subtle, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
            Text(
                destination?.name?.let(::stationLabel) ?: "내릴 역 설정",
                style = TextStyle(color = text, fontSize = if (compact) 15.sp else 17.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            if (!compact) {
                Text(
                    if (destination != null) "탭해서 변경하거나 끄기" else "탭해서 역 고르기",
                    style = TextStyle(color = subtle, fontSize = 11.sp),
                    maxLines = 1
                )
            }
        }
        Text("›", style = TextStyle(color = accent, fontSize = 18.sp))
    }
}

private fun stationLabel(name: String) = if (name.endsWith("역")) name else "${name}역"
