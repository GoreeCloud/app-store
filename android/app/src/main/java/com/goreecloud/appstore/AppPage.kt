package com.goreecloud.appstore

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goreecloud.appstore.install.Step
import com.goreecloud.ui.material3.GoreeCloudTheme
import com.goreecloud.ui.material3.GoreeExpressiveMenu
import com.goreecloud.ui.material3.GoreeMenuAction

/** Everything about one app, before and after it is installed. */
@Composable
internal fun AppPage(
    app: ShelfApp, icon: ImageBitmap?, asks: Asks, onBack: () -> Unit, onSource: () -> Unit, onAndroidInfo: () -> Unit,
    dark: Boolean = isSystemInDarkTheme(), step: Step? = null, ready: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val tint = remember(icon, dark) { softTint(icon, dark) } ?: colors.surfaceVariant
    Column(Modifier.fillMaxSize().background(GoreeCloudTheme.colors.canvas).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().background(tint).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Middle {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    RoundGlyph(R.drawable.glyph_back, "Back", Modifier.offset(x = (-13).dp), onBack)
                    Box {
                        var open by remember { mutableStateOf(false) }
                        RoundGlyph(R.drawable.glyph_more, "More", Modifier.offset(x = 13.dp)) { open = true }
                        GoreeExpressiveMenu(
                            open, listOfNotNull(GoreeMenuAction("code", "See the code"), GoreeMenuAction("info", "App info in Android").takeIf { app.here != null }),
                            { open = false }, { if (it == "code") onSource() else onAndroidInfo() },
                        )
                    }
                }
                Row(Modifier.padding(top = 14.dp, bottom = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    AppIcon(icon, 92.dp)
                    Column(Modifier.weight(1f)) {
                        Text(app.name, Modifier.semantics { heading() }, style = words(27.sp, 700, 1.12, -0.02), color = colors.onSurface)
                        Text(app.about.summary, Modifier.padding(top = 6.dp), style = words(15.sp), color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        Middle {
            MainAction(app, asks, step, ready)
            Text("Passport", Modifier.padding(top = 22.dp).semantics { heading() }, style = SectionTitle, color = colors.onSurface)
            val facts = remember(app) { passport(app) }
            facts.forEachIndexed { index, fact ->
                FactRow(fact)
                if (index < facts.lastIndex) Divider()
            }
        }
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars).padding(bottom = 24.dp))
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun RoundGlyph(id: Int, says: String, modifier: Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier.size(48.dp).semantics { contentDescription = says }) { Glyph(id, 22.dp, MaterialTheme.colorScheme.onSurface) }

@Composable
private fun MainAction(app: ShelfApp, asks: Asks, step: Step?, ready: Boolean) = Column(Modifier.fillMaxWidth().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val size = "About ${sizeText(app.about.size)}. " + if (ready) "Android will ask you to confirm." else "Downloads are coming soon."
    val (label, line) = if (step != null) "See how it’s going" to stepLine(app, step) else when (app.standing) {
        Standing.NotHere -> "Install" to size
        Standing.UpdateReady -> "Update" to size
        else -> "Open" to standingLine(app)
    }
    if (label != "Open" || app.here?.canOpen == true) {
        Pill(label, Weight.Main, { if (label == "Open") asks.openApp(app.id) else asks.install(app.id) },
            Modifier.fillMaxWidth(), says = "$label ${app.name}", style = words(17.sp, 650, 1.2), height = 56.dp)
    }
    Text(line, Modifier.fillMaxWidth(), style = RowLine, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun FactRow(fact: Fact) {
    val colors = MaterialTheme.colorScheme
    var open by rememberSaveable(fact.title) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Show less" else "Learn more") { open = !open }
            .semantics { stateDescription = if (open) "Open" else "Closed" }.padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FactMark(fact.mark)
        Column(Modifier.weight(1f)) {
            Text(fact.title, style = words(16.sp, 600, 1.3), color = colors.onSurface)
            Text(fact.line, Modifier.padding(top = 3.dp), style = RowLine, color = colors.onSurfaceVariant)
            AnimatedVisibility(open) { Text(fact.more, Modifier.padding(top = 8.dp), style = RowLine, color = colors.onSurface) }
        }
    }
}

@Composable
private fun FactMark(mark: Mark) = Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
    val good = GoreeCloudTheme.colors.positive
    when (mark) {
        Mark.Good -> {
            Glyph(R.drawable.glyph_disc, 26.dp, good)
            Glyph(R.drawable.glyph_check, 26.dp, GoreeCloudTheme.colors.onPositive)
        }
        Mark.Code -> Glyph(R.drawable.glyph_code, 26.dp, good)
        Mark.Caution -> Glyph(R.drawable.glyph_caution, 26.dp, GoreeCloudTheme.colors.warning)
        Mark.Offline -> Glyph(R.drawable.glyph_offline, 26.dp, good)
        Mark.Online -> Glyph(R.drawable.glyph_online, 26.dp, MaterialTheme.colorScheme.onSurfaceVariant)
        Mark.Unknown -> Glyph(R.drawable.glyph_unknown, 26.dp, MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
