package com.windrr.jibrro.presentation.commute

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.windrr.jibrro.R
import com.windrr.jibrro.presentation.ui.theme.JibroDisplay
import com.windrr.jibrro.presentation.ui.theme.Signage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val SirenRed = Color(0xFFFF4D4D)
private val PanicRed = Color(0xFF3B0F1A)
private val FlagRed = Color(0xFFFF916F)
private val FlagYellow = Color(0xFFFFD84D)
private val Sweat = Color(0xFF8FD3FF)
private val confettiColors = listOf(Signage.SafetyYellow, Color(0xFFFF7A90), Color(0xFF7CF0C1), Signage.SoftSky, Color.White)

/**
 * The alarm screen's conductor in full panic: the train-cat jumps and shakes, waves two flags
 * like mad, shouts in a speech bubble, sweats, and sends pixel confetti flying under flashing
 * sirens. Everything runs faster once the train has [arrived].
 */
@Composable
internal fun AlarmConductor(arrived: Boolean, modifier: Modifier = Modifier) {
    val train = ImageBitmap.imageResource(R.drawable.jibro_train_cat)
    val measurer = rememberTextMeasurer()
    val tempo = if (arrived) 0.7f else 1f
    fun ms(base: Int) = (base * tempo).roundToInt()
    val motion = rememberInfiniteTransition(label = "Panic")
    val hop by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(ms(440), easing = LinearEasing)), label = "Hop")
    val shake by motion.animateFloat(-7f, 7f, infiniteRepeatable(tween(ms(110)), RepeatMode.Reverse), label = "Shake")
    val flag by motion.animateFloat(0f, 40f, infiniteRepeatable(tween(ms(170)), RepeatMode.Reverse), label = "Flag")
    val siren by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(ms(700), easing = LinearEasing)), label = "Siren")
    val burst by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(ms(1_100), easing = LinearEasing)), label = "Confetti")
    val shout by motion.animateFloat(0.9f, 1.12f, infiniteRepeatable(tween(ms(260)), RepeatMode.Reverse), label = "Shout")
    val shoutText = if (arrived) "지금 내려!!" else "다음 역!!"

    Canvas(modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(22.dp))) {
        // Red-alert flashing between the tunnel color and a dark red.
        val flash = if (siren < 0.5f) 1f else 0f
        drawRect(lerpColor(Signage.Tunnel, PanicRed, 0.35f + 0.65f * flash))
        drawSirens(siren)

        val floor = size.height * 0.94f
        drawRect(Signage.NavyDeep, Offset(0f, floor), Size(size.width, size.height - floor))

        // Jump: up fast, down fast, squash on landing.
        val lift = sin(hop * PI).toFloat()
        val height = size.height * 0.58f
        val width = height * train.width / train.height
        val squash = if (lift < 0.18f) 1f - (0.18f - lift) * 0.5f else 1f
        val center = Offset(size.width / 2, floor - height / 2 - lift * size.height * 0.09f)

        drawConfetti(center, burst, height)

        withTransform({
            rotate(shake, pivot = Offset(center.x, center.y + height / 2))
            scale(1f + (1f - squash) * 0.6f, squash, pivot = Offset(center.x, center.y + height / 2))
        }) {
            val left = (center.x - width / 2).roundToInt()
            val top = (center.y - height / 2).roundToInt()
            drawImage(
                train, dstOffset = IntOffset(left, top),
                dstSize = IntSize(width.roundToInt(), height.roundToInt()),
                filterQuality = FilterQuality.None
            )
            // Flags a bit smaller than the art's own, so they don't hide the face.
            val pixel = height / 62f
            // Right paw's flag (the paw already raised in the art) and a second one on the left.
            drawFlag(Offset(left + width * 0.66f, top + height * 0.5f), flag, pixel, FlagRed)
            drawFlag(Offset(left + width * 0.34f, top + height * 0.62f), -flag, pixel, FlagYellow, mirrored = true)
            drawSweat(Offset(left + width * 0.36f, top + height * 0.36f), burst, pixel)
        }

        // "!" marks popping in and out around the cat.
        val px = 3.dp.toPx()
        listOf(0.16f to 0.22f, 0.84f to 0.18f, 0.1f to 0.62f, 0.9f to 0.58f).forEachIndexed { index, (x, y) ->
            if (((siren * 4).toInt() + index) % 2 == 0) drawBang(Offset(size.width * x, size.height * y), px)
        }

        // Speech bubble, pulsing.
        val label = measurer.measure(
            shoutText,
            style = TextStyle(
                fontFamily = JibroDisplay, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Signage.OnSafetyYellow
            )
        )
        val padX = 12.dp.toPx()
        val padY = 7.dp.toPx()
        val bubble = Size(label.size.width + padX * 2, label.size.height + padY * 2)
        val anchor = Offset(size.width * 0.5f - bubble.width / 2, 12.dp.toPx())
        withTransform({ scale(shout, shout, pivot = anchor + Offset(bubble.width / 2, bubble.height / 2)) }) {
            drawRoundRect(Signage.OnSafetyYellow, anchor - Offset(px, px), Size(bubble.width + px * 2, bubble.height + px * 2), CornerRadius(px * 3))
            drawRoundRect(Signage.SafetyYellow, anchor, bubble, CornerRadius(px * 2))
            drawText(label, topLeft = anchor + Offset(padX, padY))
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t
)

/** Two rotating beacons in the top corners, glowing red and yellow in turn. */
private fun DrawScope.drawSirens(phase: Float) {
    val radius = size.width * 0.3f
    val inset = 30.dp.toPx()
    val lamp = 9.dp.toPx()
    listOf(inset to SirenRed, size.width - inset to Signage.SafetyYellow).forEachIndexed { index, (x, color) ->
        val on = ((phase + index * 0.5f) % 1f) < 0.5f
        val center = Offset(x, inset)
        if (on) drawCircle(
            Brush.radialGradient(listOf(color.copy(alpha = 0.6f), Color.Transparent), center, radius),
            radius, center
        )
        // Pixel beacon: dark base, lamp dome.
        drawRect(Signage.NavyDeep, Offset(x - lamp * 1.4f, inset + lamp * 0.6f), Size(lamp * 2.8f, lamp * 0.8f))
        drawRect(if (on) color else color.copy(alpha = 0.4f), Offset(x - lamp, inset - lamp * 0.6f), Size(lamp * 2, lamp * 1.2f))
        if (on) drawRect(Color.White.copy(alpha = 0.8f), Offset(x - lamp * 0.6f, inset - lamp * 0.4f), Size(lamp * 0.5f, lamp * 0.5f))
    }
}

/** Pixel squares bursting out from the cat in a ring, fading as they fly. */
private fun DrawScope.drawConfetti(center: Offset, phase: Float, reach: Float) {
    val count = 16
    val dot = 5.dp.toPx()
    for (i in 0 until count) {
        val t = (phase + i.toFloat() / count) % 1f
        val angle = i * 2 * PI / count + i * 0.37
        val distance = reach * (0.35f + 0.55f * t)
        val position = center + Offset((cos(angle) * distance).toFloat(), (sin(angle) * distance * 0.7f).toFloat())
        drawRect(confettiColors[i % confettiColors.size].copy(alpha = 1f - t * 0.7f), position, Size(dot, dot))
    }
}

/** A flag on a pole held at [grip], swung by [angle] degrees. */
private fun DrawScope.drawFlag(grip: Offset, angle: Float, pixel: Float, color: Color, mirrored: Boolean = false) {
    rotate(angle, pivot = grip) {
        val pole = Offset(grip.x + pixel, grip.y - 14 * pixel)
        drawRect(Signage.NavyDeep, pole - Offset(pixel, pixel), Size(4 * pixel, 15 * pixel))
        drawRect(Color(0xFFFFE7AB), pole, Size(pixel * 1.4f, pixel * 13f))
        val cloth = if (mirrored) pole + Offset(-11 * pixel, -pixel) else pole + Offset(pixel, -pixel)
        drawRect(Color(0xFF642F30), cloth, Size(12 * pixel, 8 * pixel))
        drawRect(color, cloth + Offset(pixel, pixel), Size(10 * pixel, 6 * pixel))
    }
}

/** Sweat drops flying off the cat's head. */
private fun DrawScope.drawSweat(head: Offset, phase: Float, pixel: Float) {
    for (side in listOf(-1f, 1f)) {
        val t = (phase * 2 + if (side > 0) 0.5f else 0f) % 1f
        val drop = head + Offset(side * (6 + 14 * t) * pixel, (-4 + 10 * t * t) * pixel) +
            Offset(if (side > 0) 12 * pixel else 0f, 0f)
        drawRect(Sweat.copy(alpha = 1f - t), drop, Size(2 * pixel, 3 * pixel))
        drawRect(Sweat.copy(alpha = 1f - t), drop + Offset(pixel * 0.5f, -pixel), Size(pixel, pixel))
    }
}

/** A chunky pixel "!" with a dark outline. */
private fun DrawScope.drawBang(at: Offset, px: Float) {
    drawRect(Signage.OnSafetyYellow, at - Offset(px, px), Size(4 * px, 9 * px))
    drawRect(Signage.OnSafetyYellow, at + Offset(-px, 8 * px), Size(4 * px, 4 * px))
    drawRect(Signage.SafetyYellow, at, Size(2 * px, 6 * px))
    drawRect(Signage.SafetyYellow, at + Offset(0f, 9 * px), Size(2 * px, 2 * px))
}
