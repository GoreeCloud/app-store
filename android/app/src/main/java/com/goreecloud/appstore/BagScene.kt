package com.goreecloud.appstore

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.goreecloud.ui.material3.GoreeCloudTheme

/** What happens around the store's bag. Each one is an approved drawing. */
internal enum class BagLook { Getting, Asking, Done, DoneUnseen, Stopped, NoRoom, Offline, Refused, Empty }

private fun line(data: String) = PathParser().parsePathString(data).toPath()

private class BagShapes {
    val bag = line("M107 208H283Q295 208 294 221L288 300Q286 330 260 330H130Q104 330 102 300L96 221Q95 208 107 208Z")
    val handle = line("M157 236V240A38 38 0 0 0 233 240V236")
    val bubble = line("M236 88H330Q352 88 352 110V136Q352 158 330 158H282L262 176V158H236Q214 158 214 136V110Q214 88 236 88Z")
    val question = line("M274 113A9.5 9.5 0 1 1 284 124V129")
    val waves = line("M150 128Q195 88 240 128M168 150Q195 127 222 150")
    val shield = line("M195 92L236 107V138Q236 170 195 188Q154 170 154 138V107Z")
    private val measure = PathMeasure().apply { setPath(handle, false) }
    fun handlePart(part: Float) = Path().also { measure.getSegment(0f, measure.length * part.coerceIn(0.001f, 1f), it, true) }
}

private class BagColors(val bag: Color, val handle: Color, val rest: Color, val floor: Color, val canvas: Color, val ink: Color, val bad: Color, val onBad: Color, val dark: Boolean)

@Composable
private fun bagColors(): BagColors {
    val canvas = GoreeCloudTheme.colors.canvas
    val dark = canvas.luminance() < 0.5f
    return BagColors(
        MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
        if (dark) Color(0xFF5B83C4) else Color(0xFF5E90EE), if (dark) Color(0xFF2A2A2A) else Color(0xFFDADFE8), canvas,
        MaterialTheme.colorScheme.onSurface, GoreeCloudTheme.colors.negative, GoreeCloudTheme.colors.onNegative, dark,
    )
}

/**
 * The bag, with the app that it is about. [fill] is how much of the download is here, and the handle shows it.
 * A new app drops in, and a finished one pops out. When animations are off, everything is where it ends up.
 */
@Composable
internal fun BagScene(look: BagLook, says: String, modifier: Modifier = Modifier, icon: ImageBitmap? = null, fill: Float? = null) {
    val shapes = remember { BagShapes() }
    val colors = bagColors()
    val still = remember { !ValueAnimator.areAnimatorsEnabled() }
    val time = remember(look) { Animatable(if (still || (look != BagLook.Getting && look != BagLook.Done)) 1f else 0f) }
    LaunchedEffect(look) { if (time.value < 1f) time.animateTo(1f, tween(900, easing = LinearEasing)) }
    val part by animateFloatAsState(fill ?: 1f, if (still) snap() else tween(250), label = "handle")
    Canvas(modifier.widthIn(max = 390.dp).fillMaxWidth().aspectRatio(390f / 292f).semantics { contentDescription = says; role = Role.Image }) {
        val unit = size.width / 390f
        withTransform({ scale(unit, unit, Offset.Zero); translate(0f, -70f) }) {
            drawOval(colors.floor, Offset(99f, 345f), Size(192f, 14f))
            behind(look, shapes, colors)
            app(look, icon, time.value, colors)
            withTransform({ if (look == BagLook.Getting) landing(time.value).let { scale(1 + it * 0.05f, 1 - it * 0.07f, Offset(195f, 330f)) } }) {
                drawPath(shapes.bag, colors.bag)
                val stroke = Stroke(17f, cap = StrokeCap.Round)
                drawPath(shapes.handle, if (fill == null) colors.handle else colors.rest, style = stroke)
                if (fill != null) drawPath(shapes.handlePart(part), colors.handle, style = stroke)
            }
            before(look, shapes, colors, time.value)
        }
    }
}

/** A small bag for the page that waits for the list. */
@Composable
internal fun SmallBag(modifier: Modifier = Modifier) {
    val shapes = remember { BagShapes() }
    val colors = bagColors()
    Canvas(modifier) {
        val unit = size.width / 214f
        withTransform({ scale(unit, unit, Offset.Zero); translate(-88f, -200f) }) {
            drawPath(shapes.bag, colors.bag)
            drawPath(shapes.handle, colors.rest, style = Stroke(17f, cap = StrokeCap.Round))
            drawPath(shapes.handlePart(0.4f), colors.handle, style = Stroke(17f, cap = StrokeCap.Round))
        }
    }
}

private class Place4(val x: Float, val y: Float, val size: Float, val tilt: Float = 0f)

private fun DrawScope.app(look: BagLook, icon: ImageBitmap?, time: Float, colors: BagColors) {
    val at = when (look) {
        BagLook.Getting, BagLook.Asking -> Place4(147f, 124f, 96f)
        BagLook.Done, BagLook.DoneUnseen -> Place4(139f, 82f, 112f)
        BagLook.Stopped -> Place4(147f, 100f, 96f, -9f)
        BagLook.NoRoom -> Place4(147f, 92f, 96f, 7f)
        else -> return
    }
    val middle = Offset(at.x + at.size / 2, at.y + at.size / 2)
    withTransform({
        if (look == BagLook.Getting) translate(0f, -150f * (1 - easeIn(time / 0.6f)))
        if (look == BagLook.Done) easeOut(time / 0.7f).let { translate(0f, 70f * (1 - it)); scale(0.8f + 0.2f * it, 0.8f + 0.2f * it, middle) }
        rotate(at.tilt, middle)
    }) {
        if (icon != null) drawImage(icon, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(at.size.toInt(), at.size.toInt()))
        else drawRoundRect(colors.floor, Offset(at.x, at.y), Size(at.size, at.size), CornerRadius(at.size * 0.234f))
    }
}

private fun DrawScope.behind(look: BagLook, shapes: BagShapes, colors: BagColors) {
    when (look) {
        BagLook.NoRoom -> {
            withTransform({ rotate(-13f, Offset(126f, 190f)) }) { drawRoundRect(Color(0xFF7C61F2), Offset(92f, 140f), Size(76f, 92f), CornerRadius(24f)) }
            withTransform({ rotate(13f, Offset(264f, 190f)) }) { drawRoundRect(Color(0xFF22BD75), Offset(222f, 140f), Size(76f, 92f), CornerRadius(24f)) }
        }
        BagLook.Offline -> {
            drawPath(shapes.waves, colors.rest, style = Stroke(11f, cap = StrokeCap.Round))
            drawCircle(colors.rest, 8f, Offset(195f, 173f))
            drawLine(colors.canvas, Offset(148f, 184f), Offset(242f, 96f), 22f, StrokeCap.Round)
            drawLine(colors.ink, Offset(150f, 182f), Offset(240f, 98f), 8f, StrokeCap.Round)
        }
        BagLook.Refused -> {
            drawPath(shapes.shield, colors.bad)
            cross(colors.onBad, Offset(195f, 138f), 13f, 8f)
        }
        BagLook.Empty -> {
            val dashes = Stroke(5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(11f, 10f)))
            val edge = if (colors.dark) Color(0xFF6F8FC4) else Color(0xFF8DA9DD)
            withTransform({ rotate(-13f, Offset(136f, 190f)) }) { drawRoundRect(edge, Offset(98f, 142f), Size(76f, 92f), CornerRadius(24f), style = dashes) }
            withTransform({ rotate(13f, Offset(254f, 190f)) }) { drawRoundRect(edge, Offset(216f, 142f), Size(76f, 92f), CornerRadius(24f), style = dashes) }
            drawRoundRect(colors.canvas, Offset(149f, 112f), Size(92f, 112f), CornerRadius(28f))
            drawRoundRect(edge, Offset(149f, 112f), Size(92f, 112f), CornerRadius(28f), style = dashes)
        }
        else -> Unit
    }
}

private fun DrawScope.before(look: BagLook, shapes: BagShapes, colors: BagColors, time: Float) {
    when (look) {
        BagLook.Asking -> {
            drawPath(shapes.bubble, Color(0xFFFFC857))
            drawPath(shapes.question, Color(0xFF3A2600), style = Stroke(5f, cap = StrokeCap.Round))
            drawCircle(Color(0xFF3A2600), 3.4f, Offset(284f, 141f))
        }
        BagLook.Done -> easeOut((time - 0.5f) / 0.5f).let { shown ->
            if (shown > 0f) withTransform({ scale(shown, shown, Offset(246f, 98f)) }) {
                badge(Color(0xFF0FA062), colors.canvas, Offset(246f, 98f))
                val tick = Path().apply { moveTo(236.5f, 98.5f); lineTo(243f, 105f); lineTo(255.5f, 92f) }
                drawPath(tick, Color.White, style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        BagLook.Stopped -> {
            badge(colors.bad, colors.canvas, Offset(250f, 122f))
            cross(colors.onBad, Offset(250f, 122f), 8f, 5f)
        }
        else -> Unit
    }
}

private fun DrawScope.badge(color: Color, edge: Color, at: Offset) {
    drawCircle(edge, 24.5f, at)
    drawCircle(color, 19.5f, at)
}

private fun DrawScope.cross(color: Color, at: Offset, reach: Float, width: Float) {
    drawLine(color, Offset(at.x - reach, at.y - reach), Offset(at.x + reach, at.y + reach), width, StrokeCap.Round)
    drawLine(color, Offset(at.x + reach, at.y - reach), Offset(at.x - reach, at.y + reach), width, StrokeCap.Round)
}

private fun easeIn(time: Float) = time.coerceIn(0f, 1f).let { it * it }
private fun easeOut(time: Float) = time.coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) * (1 - it) }

/** The bag gives way a little when the app lands in it, and is itself again at the end. */
internal fun landing(time: Float): Float {
    val part = ((time - 0.6f) / 0.4f).coerceIn(0f, 1f)
    return 4 * part * (1 - part)
}
