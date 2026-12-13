package com.windrr.jibrro.presentation.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.windrr.jibrro.presentation.ui.theme.Signage
import com.windrr.jibrro.presentation.ui.theme.onLineColor

/** Yellow tactile-paving strip, like the edge of a subway platform. */
@Composable
internal fun PlatformEdge(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        drawRect(Signage.SafetyYellow)
        val dot = 3.dp.toPx()
        val gap = 9.dp.toPx()
        val bump = Signage.SafetyYellow.copy(red = 0.86f, green = 0.66f, blue = 0f)
        var x = gap / 2
        var row = 0
        while (x < size.width) {
            for (y in 0..1) {
                val offset = if ((row + y) % 2 == 0) 0f else gap / 2
                val cy = size.height * (0.3f + 0.42f * y)
                drawRect(bump, Offset(x + offset - dot / 2, cy - dot / 2), Size(dot, dot))
            }
            x += gap
            row++
        }
    }
}

/** Pixel-art colors for railway track. */
internal object TrackColors {
    val Ballast = Color(0xFF2E3644)
    val BallastLight = Color(0xFF4A5462)
    val BallastDark = Color(0xFF1C222C)
    val Sleeper = Color(0xFF6B4B33)
    val SleeperTop = Color(0xFF8C6446)
    val Rail = Color(0xFF8E9AA8)
    val RailHead = Color(0xFFD3DAE2)
    val RailShine = Color(0xFFF4F7FA)
}

/**
 * Railway track seen from the side, in the app's pixel style: gravel ballast, wooden
 * sleepers and a steel rail on top. The rail's top edge is [RAIL_TOP] below the strip's top,
 * so a train image placed on it should overlap the strip by that much.
 */
@Composable
internal fun RailTrack(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(TRACK_HEIGHT)) {
        val px = 2.dp.toPx()
        fun block(color: Color, x: Float, y: Float, w: Float, h: Float) =
            drawRect(color, Offset(x * px, y * px), Size(w * px, h * px))
        val columns = (size.width / px).toInt() + 1
        val rows = (size.height / px).toInt() + 1

        // Ballast: dark gravel with deterministic pixel speckles.
        block(TrackColors.Ballast, 0f, 4f, columns.toFloat(), rows - 4f)
        for (x in 0 until columns) for (y in 5 until rows) {
            when ((x * 73 + y * 151 + x * y * 7) % 11) {
                0, 5 -> block(TrackColors.BallastLight, x.toFloat(), y.toFloat(), 1f, 1f)
                3 -> block(TrackColors.BallastDark, x.toFloat(), y.toFloat(), 1f, 1f)
            }
        }
        // Sleepers (ties) every 8 px, partly buried in the ballast.
        var x = 2
        while (x < columns) {
            block(TrackColors.Sleeper, x.toFloat(), 3f, 4f, 3f)
            block(TrackColors.SleeperTop, x.toFloat(), 3f, 4f, 1f)
            x += 8
        }
        // Rail: shiny head over a darker web.
        block(TrackColors.Rail, 0f, 2f, columns.toFloat(), 1.5f)
        block(TrackColors.RailHead, 0f, 1f, columns.toFloat(), 1f)
        block(TrackColors.RailShine, 0f, 1f, columns.toFloat(), 0.5f)
    }
}

internal val TRACK_HEIGHT = 18.dp
internal val RAIL_TOP = 2.dp

/**
 * Pill-shaped label used for line, direction and last-train tags. Every badge shares this
 * height, shape and type so badges sitting side by side line up.
 */
@Composable
internal fun SignBadge(text: String, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(50), color = background, contentColor = foreground) {
        Box(Modifier.height(BADGE_HEIGHT).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

internal val BADGE_HEIGHT = 28.dp

/** Filled badge in the official line color, e.g. "2호선". */
@Composable
internal fun LineBadge(text: String, color: Color, modifier: Modifier = Modifier) =
    SignBadge(text, color, onLineColor(color), modifier)

/** "막차" tag. */
@Composable
internal fun LastTrainBadge(modifier: Modifier = Modifier) =
    SignBadge("막차", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, modifier)
