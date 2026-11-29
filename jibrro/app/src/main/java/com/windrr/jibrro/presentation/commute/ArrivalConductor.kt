package com.windrr.jibrro.presentation.commute

import com.windrr.jibrro.presentation.component.TrackColors
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Path
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.windrr.jibrro.R
import com.windrr.jibrro.presentation.ui.theme.Signage
import kotlin.math.roundToInt

@Composable
internal fun ArrivalConductor() {
    val train = ImageBitmap.imageResource(R.drawable.jibro_train_cat)
    var hasEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { hasEntered = true }
    val approach = animateFloatAsState(if (hasEntered) 1f else 0.48f, tween(1350), label = "Train approach")
    val wave = rememberInfiniteTransition(label = "Conductor wave").animateFloat(
        initialValue = -11f,
        targetValue = 15f,
        animationSpec = infiniteRepeatable(tween(460), RepeatMode.Reverse),
        label = "Flag swing"
    )

    Canvas(
        Modifier.fillMaxWidth().height(164.dp)
            .clip(RoundedCornerShape(22.dp)).background(Signage.Tunnel)
    ) {
        val center = size.width / 2
        val horizon = size.height * 0.54f
        val mint = Signage.SoftSky
        drawRect(Signage.NavyDeep, Offset(0f, horizon), Size(size.width, size.height - horizon))
        drawPerspectiveTrack(center, horizon)
        listOf(0.12f to 0.31f, 0.24f to 0.19f, 0.78f to 0.28f, 0.87f to 0.45f).forEach { (x, y) ->
            drawRect(mint.copy(alpha = 0.5f), Offset(size.width * x, size.height * y), Size(3.dp.toPx(), 3.dp.toPx()))
        }

        val height = (size.height * 0.94f * approach.value).roundToInt().coerceAtLeast(1)
        val width = (height.toFloat() * train.width / train.height).roundToInt().coerceAtLeast(1)
        val left = (center - width / 2f).roundToInt()
        val top = (horizon + size.height * 0.43f * approach.value - height).roundToInt()
        drawImage(train, dstOffset = IntOffset(left, top), dstSize = IntSize(width, height), filterQuality = FilterQuality.None)

        val grip = Offset(left + width * 0.645f, top + height * 0.53f)
        val pixel = height / 47f
        rotate(wave.value, pivot = grip) {
            val pole = Offset(grip.x + pixel, grip.y - 14 * pixel)
            drawRect(Signage.NavyDeep, pole - Offset(pixel, pixel), Size(4 * pixel, 15 * pixel))
            drawRect(Color(0xFFFFE7AB), pole, Size(pixel * 1.4f, pixel * 13f))
            drawRect(Color(0xFF642F30), pole + Offset(pixel, -pixel), Size(12 * pixel, 8 * pixel))
            drawRect(Color(0xFFFF916F), pole + Offset(2 * pixel, 0f), Size(10 * pixel, 6 * pixel))
            drawRect(Color(0xFFFFC395), pole + Offset(2 * pixel, pixel), Size(8 * pixel, pixel))
        }
    }
}

/**
 * Track running from the horizon toward the viewer: a gravel bed, wooden sleepers that grow
 * wider and thicker as they come closer, and two steel rails.
 */
private fun DrawScope.drawPerspectiveTrack(center: Float, horizon: Float) {
    val depthSpan = size.height - horizon
    // Rail half-gauge at the horizon and at the bottom edge.
    val farGauge = size.height * 0.11f
    val nearGauge = size.height * 0.62f
    fun gauge(t: Float) = farGauge + (nearGauge - farGauge) * t
    fun yAt(t: Float) = horizon + depthSpan * t

    fun quad(color: Color, t0: Float, t1: Float, inner0: Float, outer0: Float, inner1: Float, outer1: Float) {
        drawPath(Path().apply {
            moveTo(center + inner0, yAt(t0)); lineTo(center + outer0, yAt(t0))
            lineTo(center + outer1, yAt(t1)); lineTo(center + inner1, yAt(t1)); close()
        }, color)
    }

    // Ballast bed, a bit wider than the sleepers.
    quad(TrackColors.Ballast, 0f, 1f, -gauge(0f) * 1.7f, gauge(0f) * 1.7f, -gauge(1f) * 1.7f, gauge(1f) * 1.7f)
    // Gravel speckles, denser and bigger up close.
    for (i in 0 until 70) {
        val t = ((i * 37) % 100) / 100f
        val side = (((i * 53) % 100) / 100f) * 2f - 1f
        val x = center + side * gauge(t) * 1.6f
        val dot = (1.dp.toPx() + 2.dp.toPx() * t)
        drawRect(if (i % 3 == 0) TrackColors.BallastDark else TrackColors.BallastLight, Offset(x, yAt(t)), Size(dot, dot))
    }
    // Sleepers, spaced by perspective (closer together near the horizon).
    for (index in 1..9) {
        val t = (index / 9f).let { it * it }
        val thickness = (0.025f + 0.07f * t)
        val t1 = (t + thickness).coerceAtMost(1f)
        val reach = 1.35f
        quad(TrackColors.Sleeper, t, t1, -gauge(t) * reach, gauge(t) * reach, -gauge(t1) * reach, gauge(t1) * reach)
        quad(TrackColors.SleeperTop, t, t + (t1 - t) * 0.35f, -gauge(t) * reach, gauge(t) * reach, -gauge(t) * reach, gauge(t) * reach)
    }
    // Rails: a steel body with a bright head, widening toward the viewer.
    for (side in listOf(-1f, 1f)) {
        val farWidth = 1.5.dp.toPx()
        val nearWidth = 7.dp.toPx()
        quad(
            TrackColors.Rail, 0f, 1f,
            side * gauge(0f) - farWidth, side * gauge(0f) + farWidth,
            side * gauge(1f) - nearWidth, side * gauge(1f) + nearWidth
        )
        quad(
            TrackColors.RailHead, 0f, 1f,
            side * gauge(0f) - farWidth * 0.5f, side * gauge(0f) + farWidth * 0.5f,
            side * gauge(1f) - nearWidth * 0.5f, side * gauge(1f) + nearWidth * 0.5f
        )
    }
}
