package com.goreecloud.appstore

import android.animation.ValueAnimator
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goreecloud.appstore.trust.Refusal
import com.goreecloud.ui.material3.GoreeCloudTheme

/** While the list is being checked, when it can't be reached, and when it was refused. */
internal fun LazyListScope.notOpen(shelf: Shelf, asks: Asks, now: Long = System.currentTimeMillis()) {
    if (shelf !is Shelf.Closed) {
        item("checking") { Checking() }
        return
    }
    if (shelf.why == Refusal.UNREACHABLE) {
        val last = shelf.last
        item("offline") {
            MiddleWords(BagLook.Offline, "An empty bag below a crossed-out signal", "No connection",
                if (last == null) "The store’s list can’t be reached. Try again once you’re online."
                else "You can still look at the list from ${dayText(shelf.at, now).replaceFirstChar { it.lowercase() }}. Getting apps works again once you’re online.",
                "Try again", Weight.Soft, asks::again)
        }
        if (last != null) appList(last.apps, last.icons, asks, emptyMap(), actions = false) { it.about.summary }
        return
    }
    val (title, line) = refusalWords(shelf.why)
    item("refused") {
        MiddleWords(BagLook.Refused, "A closed bag below a shield with a cross", title, line, "Try again", Weight.Main, asks::again)
        if (shelf.why in DOUBTFUL) Middle {
            Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 28.dp)) {
                Divider()
                Text("What can cause this?", Modifier.padding(top = 16.dp).semantics { heading() }, style = words(16.sp, 600, 1.3), color = MaterialTheme.colorScheme.onSurface)
                Text("A network that changes what you download, such as public Wi-Fi with a sign-in page. Try another one. If it stays, report it.",
                    Modifier.padding(top = 6.dp), style = words(15.sp, line = 1.5), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Pill("Report it", Weight.Bare, asks::report, side = 0.dp)
            }
        }
    }
}

/** Refusals that somebody on the way could have caused. */
private val DOUBTFUL = setOf(Refusal.NOT_SIGNED, Refusal.CHANGED, Refusal.OLDER)

/** The bag, a few words and one button, in the middle of a page. */
@Composable
internal fun MiddleWords(look: BagLook, says: String, title: String, line: String, label: String, weight: Weight, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BagScene(look, says)
        Text(title, Modifier.padding(horizontal = 32.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = words(24.sp, 700, 1.2, -0.015), color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Text(line, Modifier.padding(start = 36.dp, end = 36.dp, top = 10.dp, bottom = 20.dp), style = words(16.sp, line = 1.5), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Pill(label, weight, onClick, style = words(16.sp, 650, 1.2), side = 26.dp)
    }

@Composable
private fun Checking() {
    val moves = remember { ValueAnimator.areAnimatorsEnabled() }
    val glow = if (!moves) 1f else {
        val wave by rememberInfiniteTransition(label = "checking").animateFloat(1f, 0.5f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow")
        wave
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Middle { Box(Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp).background(colors.surfaceVariant, CircleShape)) }
        Column(
            Modifier.fillMaxWidth().padding(top = 18.dp).height(214.dp).background(colors.primaryContainer),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            SmallBag(Modifier.size(96.dp, 62.dp).alpha(glow))
            Text("Checking the signatures…", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = words(16.sp, 600, 1.3), color = colors.onPrimaryContainer)
        }
        Middle {
            Column(Modifier.padding(top = 24.dp).alpha(glow)) {
                Ghost(180.dp, 20.dp)
                for (row in 0..2) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(52.dp).background(ghostColor(), RoundedCornerShape(16.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Ghost(132.dp + 22.dp * row, 15.dp)
                            Ghost(176.dp - 14.dp * row, 12.dp)
                        }
                        Box(Modifier.size(76.dp, 40.dp).background(colors.primaryContainer, CircleShape))
                    }
                    if (row < 2) Divider()
                }
            }
        }
    }
}

@Composable
private fun Ghost(width: Dp, height: Dp) = Box(Modifier.width(width).height(height).background(ghostColor(), CircleShape))

@Composable
private fun ghostColor() = if (GoreeCloudTheme.colors.canvas.luminance() < 0.5f) Color(0xFF2E3440) else Color(0xFFDDE3EE)
