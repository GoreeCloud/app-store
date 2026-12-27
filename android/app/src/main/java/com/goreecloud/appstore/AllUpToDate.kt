package com.goreecloud.appstore

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.goreecloud.ui.material3.GoreeCloudTheme

private fun shape(data: String) = PathParser().parsePathString(data).toPath()

private class Drawn {
    val note = shape("M-8 9V-13L13 -17V5")
    val star = shape("M0 -10L2.9 -3.8L9.5 -3L4.6 1.6L5.9 8.3L0 5L-5.9 8.3L-4.6 1.6L-9.5 -3L-2.9 -3.8Z")
    val message = shape("M172 144Q172 134 182 134H208Q218 134 218 144V162Q218 172 208 172H194L181 183V172Q172 172 172 162Z")
    val bag = shape("M107 208H283Q295 208 294 221L288 300Q286 330 260 330H130Q104 330 102 300L96 221Q95 208 107 208Z")
    val handle = shape("M157 236V240A38 38 0 0 0 233 240V236")
}

/** Nothing to do: the apps in the bag look around twice, and then rest. They stay still when animations are off. */
@Composable
internal fun AllUpToDate(modifier: Modifier = Modifier) {
    val drawn = remember { Drawn() }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (ValueAnimator.areAnimatorsEnabled()) repeat(2) {
            time.snapTo(0f)
            time.animateTo(1f, tween(5000, easing = LinearEasing))
        }
    }
    val bag = MaterialTheme.colorScheme.primary
    val handle = MaterialTheme.colorScheme.onPrimary
    val canvas = GoreeCloudTheme.colors.canvas
    val floor = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.widthIn(max = 374.dp).fillMaxWidth().aspectRatio(390f / 270f).semantics { contentDescription = "A bag full of apps" }) {
        val unit = size.width / 390f
        withTransform({ scale(unit, unit, Offset.Zero); translate(0f, -95f) }) { draw(drawn, time.value, bag, handle, canvas, floor) }
    }
}

private fun DrawScope.draw(drawn: Drawn, time: Float, bag: Color, handle: Color, canvas: Color, floor: Color) {
    withTransform({ rotate(nod(time), Offset(150f, 250f)) }) {
        withTransform({ rotate(-14f, Offset(136f, 190f)) }) { tile(Color(0xFF7C61F2), 96f, 140f, 80f, 96f, 25f) }
        withTransform({ translate(121f, 180f); rotate(-14f, Offset.Zero); scale(0.88f, 0.88f, Offset.Zero) }) {
            drawPath(drawn.note, Color.White, style = Stroke(6f, join = StrokeJoin.Round))
            drawCircle(Color.White, 7.5f, Offset(-14f, 9f))
            drawCircle(Color.White, 7.5f, Offset(7f, 5f))
        }
    }
    withTransform({ rotate(nod(time - 0.07f), Offset(240f, 250f)) }) {
        withTransform({ rotate(14f, Offset(254f, 190f)) }) { tile(Color(0xFFFB9327), 214f, 140f, 80f, 96f, 25f) }
        withTransform({ translate(270f, 180f); rotate(14f, Offset.Zero); scale(1.7f, 1.7f, Offset.Zero) }) {
            drawPath(drawn.star, Color.White)
            drawPath(drawn.star, Color.White, style = Stroke(2f, join = StrokeJoin.Round))
        }
    }
    withTransform({ translate(0f, bob(time - 0.03f)) }) {
        tile(canvas, 144f, 103f, 102f, 130f, 33f)
        tile(Color(0xFF22BD75), 150f, 109f, 90f, 118f, 27f)
        drawPath(drawn.message, Color.White)
    }
    drawPath(drawn.bag, bag)
    drawPath(drawn.handle, handle, style = Stroke(17f, cap = StrokeCap.Round))
    drawOval(floor, Offset(99f, 345f), Size(192f, 14f))
}

private fun DrawScope.tile(color: Color, x: Float, y: Float, width: Float, height: Float, round: Float) =
    drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(round))

/** Still for most of the time, then a look to one side and the other. */
internal fun nod(time: Float) = between(time, 0.6f to 0f, 0.7f to -7f, 0.8f to 5f, 0.9f to 0f)

private fun bob(time: Float) = between(time, 0.6f to 0f, 0.72f to -14f, 0.86f to 0f)

private fun between(time: Float, vararg steps: Pair<Float, Float>): Float {
    if (time <= steps.first().first || time >= steps.last().first) return 0f
    val next = steps.indexOfFirst { it.first >= time }
    val (from, a) = steps[next - 1]
    val (to, b) = steps[next]
    val part = (time - from) / (to - from)
    // Slow at both ends of each move.
    return a + (b - a) * part * part * (3 - 2 * part)
}
