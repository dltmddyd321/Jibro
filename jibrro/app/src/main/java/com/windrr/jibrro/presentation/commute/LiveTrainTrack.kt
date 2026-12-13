package com.windrr.jibrro.presentation.commute

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.windrr.jibrro.data.commute.LiveTrack
import com.windrr.jibrro.data.commute.TRACK_STOPS
import com.windrr.jibrro.data.commute.TrackTrain
import com.windrr.jibrro.presentation.component.TrackColors
import com.windrr.jibrro.presentation.ui.theme.Signage
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Default pace between stations when the API gives no arrival time. */
private const val SECONDS_PER_STOP = 120f

/** A train may coast at most this far past its last reported spot before the next refresh. */
private const val MAX_COAST = 0.85f

/**
 * Live view of the last [TRACK_STOPS] stations before the boarding station, with the trains
 * that are coming. Between refreshes trains coast toward the station at their reported pace;
 * when a refresh arrives they glide to the reported spot.
 *
 * @param boardingOnRight up trains arrive at the right edge, down trains at the left.
 * @param receivedAt when [track] was fetched, used to coast trains forward.
 */
@Composable
internal fun LiveTrainTrack(
    track: LiveTrack,
    receivedAt: Long,
    lineColor: Color,
    boardingOnRight: Boolean,
    followedTrain: String?,
    modifier: Modifier = Modifier
) {
    // Each train's displayed base position, animated toward each newly reported one.
    val bases = remember { mutableMapOf<String, Animatable<Float, *>>() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) withFrameMillis { now = System.currentTimeMillis() }
    }
    LaunchedEffect(track) {
        val current = track.trains.map { it.trainNo }.toSet()
        bases.keys.retainAll(current)
        track.trains.forEach { train ->
            val base = bases.getOrPut(train.trainNo) { Animatable(min(train.position + 0.4f, TRACK_STOPS + 0.4f)) }
            launch { base.animateTo(train.position, tween(1_100)) }
        }
    }

    val measurer = rememberTextMeasurer()
    val nameStyle = MaterialTheme.typography.labelSmall
    val onSurface = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(modifier.fillMaxWidth().height(92.dp)) {
        val edge = 26.dp.toPx()
        val gap = (size.width - edge * 2) / TRACK_STOPS
        fun xAt(stops: Float) = if (boardingOnRight) size.width - edge - stops * gap else edge + stops * gap
        val railY = 36.dp.toPx()

        drawSideTrack(railY)

        // Stations: platforms on the track, names underneath.
        for (stop in 0..TRACK_STOPS) {
            val x = xAt(stop.toFloat())
            val boarding = stop == 0
            val radius = if (boarding) 8.dp.toPx() else 5.5.dp.toPx()
            drawCircle(Color.White, radius + 2.5.dp.toPx(), Offset(x, railY + 4.dp.toPx()))
            drawCircle(lineColor, radius, Offset(x, railY + 4.dp.toPx()))
            if (boarding) drawCircle(Color.White, radius * 0.45f, Offset(x, railY + 4.dp.toPx()))

            val name = track.stations.getOrNull(stop) ?: "·"
            val label = measurer.measure(
                name,
                style = nameStyle.copy(
                    color = if (boarding) onSurface else muted,
                    fontWeight = if (boarding) FontWeight.Bold else FontWeight.Normal
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = (gap * 0.96f).roundToInt().coerceAtLeast(1))
            )
            val left = (x - label.size.width / 2f).coerceIn(0f, size.width - label.size.width)
            drawText(label, topLeft = Offset(left, railY + 18.dp.toPx()))
            if (boarding) {
                val tag = measurer.measure(
                    "탑승", style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = lineColor)
                )
                val tagLeft = (x - tag.size.width / 2f).coerceIn(0f, size.width - tag.size.width)
                drawText(tag, topLeft = Offset(tagLeft, railY + 18.dp.toPx() + label.size.height))
            }
        }

        // Trains, farthest first so the nearest one is drawn on top.
        val elapsed = ((now - receivedAt).coerceAtLeast(0)) / 1000f
        track.trains.sortedByDescending { it.position }.forEach { train ->
            val base = bases[train.trainNo]?.value ?: train.position
            val position = coasted(train, base, elapsed)
            if (position > TRACK_STOPS + 0.45f) return@forEach
            val followed = followedTrain == null || train.trainNo == followedTrain
            drawSideTrain(
                center = Offset(xAt(position), railY),
                facingRight = boardingOnRight,
                body = if (followed) lineColor else lineColor.copy(alpha = 0.45f)
            )
        }
    }
}

/** Where [train] should be drawn [elapsedSeconds] after its report, starting from [base]. */
private fun coasted(train: TrackTrain, base: Float, elapsedSeconds: Float): Float {
    if (train.position <= 0f) return base
    val pace = train.etaSeconds?.let { train.position / it } ?: (1f / SECONDS_PER_STOP)
    val coast = min(elapsedSeconds * pace, MAX_COAST)
    return max(base - coast, max(train.position - MAX_COAST, 0f))
}

/** Side view of a rail in the app's pixel style. */
private fun DrawScope.drawSideTrack(railY: Float) {
    val px = 2.dp.toPx()
    drawRect(TrackColors.Ballast, Offset(0f, railY + px), Size(size.width, px * 5))
    var x = px
    while (x < size.width) {
        drawRect(TrackColors.Sleeper, Offset(x, railY + px), Size(px * 3, px * 3))
        x += px * 7
    }
    drawRect(TrackColors.Rail, Offset(0f, railY - px * 0.5f), Size(size.width, px * 1.5f))
    drawRect(TrackColors.RailHead, Offset(0f, railY - px), Size(size.width, px))
}

/** Pixel train car seen from the side, wheels on the rail at [center]. */
private fun DrawScope.drawSideTrain(center: Offset, facingRight: Boolean, body: Color) {
    val px = 2.dp.toPx()
    val width = px * 24
    val height = px * 11
    val left = center.x - width / 2
    val top = center.y - height - px * 1.5f
    fun block(color: Color, x: Float, y: Float, w: Float, h: Float) {
        // Columns are counted from the rear, mirrored when the train faces left.
        val drawX = if (facingRight) left + x * px else left + width - (x + w) * px
        drawRect(color, Offset(drawX, top + y * px), Size(w * px, h * px))
    }
    val dark = Signage.NavyDeep
    block(dark, 0f, 0f, 22f, 11f)
    block(dark, 22f, 2f, 2f, 9f)
    block(body, 1f, 1f, 21f, 9f)
    block(body, 22f, 3f, 1f, 7f)
    // Windows and a bright windshield at the nose.
    for (window in 0..2) block(Color(0xFFDCEBFA), 3f + window * 5f, 2.5f, 3.5f, 3f)
    block(Color(0xFFFFF4C2), 19f, 2.5f, 3f, 3.5f)
    // Headlight and a white stripe.
    block(Color.White, 1f, 7f, 22f, 1f)
    block(Signage.SafetyYellow, 22f, 7.5f, 1.5f, 1.5f)
    // Wheels resting on the rail.
    for (wheel in listOf(3f, 8f, 14f, 19f)) block(dark, wheel, 10f, 2.5f, 2f)
}

/** Small legend row: "실시간 · 20초마다 갱신" and the followed train's destination. */
@Composable
internal fun LiveTrackCaption(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(7.dp).background(Color(0xFF3DDC84), CircleShape))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
