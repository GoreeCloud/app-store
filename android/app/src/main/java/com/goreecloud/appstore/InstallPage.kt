package com.goreecloud.appstore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goreecloud.ui.material3.GoreeCloudTheme

/** An app on its way to the phone, from the first byte to the end. */
@Composable
internal fun InstallPage(
    app: ShelfApp, icon: ImageBitmap?, telling: Telling, plan: UpdatePlan, onBack: () -> Unit, onSettings: () -> Unit, onAct: (Act) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize().background(GoreeCloudTheme.colors.canvas).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
    val colors = MaterialTheme.colorScheme
    val tall = maxHeight
    Column(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = tall),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BackButton(Modifier.align(Alignment.Start).padding(start = 8.dp, top = 4.dp), onBack)
            BagScene(telling.look, telling.says, icon = icon, fill = telling.fill)
            Text(telling.title, Modifier.fillMaxWidth().padding(horizontal = 28.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = words(28.sp, 700, 1.18, -0.02), color = colors.onSurface, textAlign = TextAlign.Center)
            Text(telling.line, Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 10.dp), style = words(16.sp, line = 1.5), color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            telling.room?.let { room ->
                Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 26.dp)) {
                    Bar((room.free.toFloat() / room.needed).coerceIn(0f, 1f), "Free space", 14.dp, GoreeCloudTheme.colors.warning)
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${sizeText(room.free)} free", style = RowLine, color = colors.onSurfaceVariant)
                        Text("${sizeText(room.needed)} needed", style = RowLine, color = colors.onSurfaceVariant)
                    }
                }
            }
            if (telling.stages.isNotEmpty()) Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
                telling.stages.forEachIndexed { index, stage ->
                    StageRow(stage)
                    if (index < telling.stages.lastIndex) Divider()
                }
            }
            if (telling.look == BagLook.Done) Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp)) {
                Divider()
                Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(planWords(plan), style = words(16.sp, 600, 1.3), color = colors.onSurface)
                        Text("Like your other apps. Its data always stays.", Modifier.padding(top = 3.dp), style = RowLine, color = colors.onSurfaceVariant)
                    }
                    Pill("Change", Weight.Bare, onSettings, says = "Change how apps update", side = 8.dp)
                }
                Divider()
            }
            telling.code?.let { Text("For a report: $it", Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 20.dp), style = RowLine, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
        }
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            telling.main?.let { (label, act) -> Pill(label, Weight.Main, { onAct(act) }, Modifier.fillMaxWidth(), style = words(17.sp, 650, 1.2), height = 56.dp) }
            telling.other?.let { (label, act) -> Pill(label, Weight.Bare, { onAct(act) }, Modifier.fillMaxWidth(), style = words(16.sp, 650, 1.2)) }
        }
    }
}

internal fun planWords(plan: UpdatePlan) = when (plan) {
    UpdatePlan.AfterThreeDays -> "Updates on its own, after 3 days"
    UpdatePlan.RightAway -> "Updates on its own, right away"
    UpdatePlan.WhenISaySo -> "Updates only when you say so"
}

@Composable
internal fun BackButton(modifier: Modifier = Modifier, onBack: () -> Unit) =
    IconButton(onBack, modifier.offset(x = 4.dp).size(48.dp).semantics { contentDescription = "Back" }) { Glyph(R.drawable.glyph_back, 22.dp, MaterialTheme.colorScheme.onSurface) }

@Composable
internal fun Bar(part: Float, says: String, height: Dp, color: Color) = Box(
    Modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.outlineVariant, CircleShape)
        .semantics { contentDescription = says; progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f) },
) { Box(Modifier.fillMaxWidth(part).height(height).background(color, CircleShape)) }

@Composable
private fun StageRow(stage: Stage) {
    val colors = MaterialTheme.colorScheme
    val says = when (stage.mark) { Mark3.Done -> "Done"; Mark3.Now -> "Now"; Mark3.Next -> "Next"; Mark3.Bad -> "Stopped here" }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StageMark(stage.mark, Modifier.size(26.dp).semantics { contentDescription = says })
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            val next = stage.mark == Mark3.Next
            Text(stage.title, style = words(16.sp, if (next) 400 else 600, 1.35), color = if (next) colors.onSurfaceVariant else colors.onSurface)
            if (stage.line.isNotEmpty()) Text(stage.line, Modifier.padding(top = 2.dp), style = RowLine, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun StageMark(mark: Mark3, modifier: Modifier) {
    val good = GoreeCloudTheme.colors.positive
    val onGood = GoreeCloudTheme.colors.onPositive
    val bad = GoreeCloudTheme.colors.negative
    val onBad = GoreeCloudTheme.colors.onNegative
    val now = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val u = size.width / 26f
        val middle = Offset(13 * u, 13 * u)
        val stroke = Stroke(2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (mark) {
            Mark3.Done -> {
                drawCircle(good, 11 * u, middle)
                drawPath(Path().apply { moveTo(8 * u, 13.5f * u); lineTo(11.5f * u, 17 * u); lineTo(18 * u, 9.5f * u) }, onGood, style = stroke)
            }
            Mark3.Now -> {
                drawCircle(now, 10 * u, middle, style = stroke)
                drawCircle(now, 5 * u, middle)
            }
            Mark3.Next -> drawCircle(quiet, 10 * u, middle, style = Stroke(2 * u))
            Mark3.Bad -> {
                drawCircle(bad, 11 * u, middle)
                drawLine(onBad, Offset(9 * u, 9 * u), Offset(17 * u, 17 * u), 2.4f * u, StrokeCap.Round)
                drawLine(onBad, Offset(17 * u, 9 * u), Offset(9 * u, 17 * u), 2.4f * u, StrokeCap.Round)
            }
        }
    }
}
