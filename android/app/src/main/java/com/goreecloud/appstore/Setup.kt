package com.goreecloud.appstore

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The first three screens. They look the same in light and dark, as approved. */
private val Sky = Brush.verticalGradient(listOf(Color(0xFF2F8BFF), Color(0xFF0A3FC4)))
private val DeepBlue = Color(0xFF07307F)
private val PaleBlue = Color(0xFFA9C8FF)
private val Line = Color(0xFF6FA6FF)

@Composable
internal fun Setup(
    step: Int, plan: UpdatePlan, onlyWifi: Boolean, onStep: (Int) -> Unit, onPlan: (UpdatePlan) -> Unit,
    onWifi: (Boolean) -> Unit, onAllow: () -> Unit, onFinish: () -> Unit,
) {
    BackHandler(step > 1) { onStep(step - 1) }
    when (step) {
        1 -> SetupPage(
            1, "Apps dropping into a white bag", R.drawable.scene_welcome, 390f / 410f,
            top = {},
            below = {
                Text("Your apps.\nYour devices.\nYour control.", Modifier.semantics { heading() }, style = words(38.sp, 700, 1.08, -0.025))
                Text("Every app here comes from GoreeCloud, and you can see what it does before you install it.",
                    Modifier.padding(bottom = 12.dp), style = words(17.sp, line = 1.5))
                WhiteButton("Set up the store") { onStep(2) }
                PlainButton("Look around first", onFinish)
            },
        )
        2 -> SetupPage(
            2, "A phone whose switch for the App Store is turned on", R.drawable.scene_allow, 390f / 400f,
            top = {},
            below = {
                Text("Let the store\ninstall apps", Modifier.semantics { heading() }, style = words(34.sp, 700, 1.12, -0.025))
                Text("Android asks for this once. You’ll still say yes to every new app, and you can turn it off at any time.",
                    Modifier.padding(bottom = 12.dp), style = words(17.sp, line = 1.5))
                WhiteButton("Open Android settings", onAllow)
                PlainButton("Do this later") { onStep(3) }
            },
        )
        else -> SetupPage(
            3, "A new version waits three days before it goes into the bag", R.drawable.scene_wait, 390f / 206f,
            top = { PlanChoice(plan, onlyWifi, onPlan, onWifi) },
            below = { WhiteButton("Open the store", onFinish) },
        )
    }
}

@Composable
private fun SetupPage(
    step: Int, picture: String, @DrawableRes scene: Int, shape: Float,
    top: @Composable () -> Unit, below: @Composable () -> Unit,
) = CompositionLocalProvider(LocalContentColor provides Color.White) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Sky).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        // The picture gives way first, so the words and buttons fit on a small screen or with large text.
        val room = maxHeight
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = room),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Step $step of 3", Modifier.weight(1f), style = words(15.sp))
                    Steps(step)
                }
                Picture(scene, picture, shape, room)
                top()
            }
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { below() }
        }
    }
}

@Composable
private fun Picture(@DrawableRes scene: Int, says: String, shape: Float, room: Dp) {
    val most = if (shape > 1.5f) 206.dp else (room * 0.5f).coerceIn(140.dp, 410.dp)
    Image(
        painterResource(scene), contentDescription = says, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(most),
    )
}

@Composable
private fun Steps(now: Int) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for (step in 1..3) Box(
        Modifier.size(width = if (step == now) 26.dp else 6.dp, height = 6.dp).background(if (step <= now) Color.White else PaleBlue, CircleShape)
    )
}

@Composable
private fun WhiteButton(label: String, onClick: () -> Unit) = PillSurface(
    label, onClick, Modifier.fillMaxWidth(), label, words(17.sp, 650, 1.2), 56.dp, 20.dp, fill = Color.White, ink = DeepBlue,
)

@Composable
private fun PlainButton(label: String, onClick: () -> Unit) = PillSurface(
    label, onClick, Modifier.fillMaxWidth(), label, words(16.sp, 600, 1.2), 48.dp, 20.dp, fill = Color.Transparent, ink = Color.White,
)

@Composable
private fun PlanChoice(plan: UpdatePlan, onlyWifi: Boolean, onPlan: (UpdatePlan) -> Unit, onWifi: (Boolean) -> Unit) =
    Column(Modifier.padding(horizontal = 24.dp)) {
        Text("How should apps update?", Modifier.padding(bottom = 14.dp).semantics { heading() }, style = words(34.sp, 700, 1.12, -0.025))
        Column(Modifier.selectableGroup()) {
            UpdatePlan.entries.forEachIndexed { index, choice ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = choice == plan, role = Role.RadioButton) { onPlan(choice) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(Modifier.size(26.dp).border(if (choice == plan) 8.dp else 2.dp, Color.White, CircleShape))
                    Column(Modifier.weight(1f)) {
                        Text(choice.title, style = words(17.sp, 650, 1.3))
                        Text(choice.line, Modifier.padding(top = 3.dp), style = RowLine)
                    }
                }
                if (index < UpdatePlan.entries.lastIndex) HorizontalDivider(color = Line)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 52.dp).toggleable(onlyWifi, role = Role.Switch, onValueChange = onWifi),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Only on Wi-Fi", Modifier.weight(1f), style = RowTitle)
            Box(
                Modifier.width(56.dp).height(32.dp).background(if (onlyWifi) Color.White else Color.Transparent, CircleShape)
                    .border(2.dp, Color.White, CircleShape).padding(4.dp),
                contentAlignment = if (onlyWifi) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.size(24.dp).background(if (onlyWifi) Color(0xFF0A4FD6) else Color.White, CircleShape)) }
        }
    }
