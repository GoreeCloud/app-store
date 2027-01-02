package com.goreecloud.appstore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goreecloud.ui.material3.GoreeCloudTheme

internal const val STILL_MADE = "This page is still being made."

/** What a tap in the settings asks for. */
internal interface SettingsAsks {
    fun back()
    fun ai()
    fun onlyWifi(on: Boolean)
    fun allowInstalling()
    fun say(words: String)
}

@Composable
private fun SettingsFrame(title: String, onBack: () -> Unit, foot: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(GoreeCloudTheme.colors.canvas).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val tall = maxHeight
        Column(Modifier.widthIn(max = PageWidth).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = tall), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                BackButton(Modifier.padding(start = 8.dp, top = 4.dp), onBack)
                Text(title, Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = PageTitle, color = MaterialTheme.colorScheme.onSurface)
                content()
            }
            foot()
        }
    }

@Composable
internal fun SettingsPage(plan: UpdatePlan, onlyWifi: Boolean, mayInstall: Boolean, asks: SettingsAsks) = SettingsFrame("Settings", asks::back) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
        SettingRow("Profile", "The store works without an account") { asks.say("Nothing to set up. The store works without an account.") }
        Group("Apps")
        SettingRow("How apps update", plan.title) { asks.say(STILL_MADE) }
        Divider()
        Row(
            Modifier.fillMaxWidth().toggleable(onlyWifi, role = Role.Switch, onValueChange = asks::onlyWifi).heightIn(min = 56.dp).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowWords("Only on Wi-Fi", "For app files. The list itself is small", Modifier.weight(1f))
            Switch(onlyWifi)
        }
        Divider()
        SettingRow("Installing apps", if (mayInstall) "Allowed in Android’s settings" else "Not allowed yet. Tap to open Android’s settings") { asks.allowInstalling() }
        Group("Extras")
        SettingRow("AI", "Off. Connect your own server or OpenRouter", asks::ai)
        Divider()
        SettingRow("GoreeCloud Labs", "Nothing to try right now") { asks.say("Nothing to try right now. Experiments will be off until you turn them on.") }
        Group("This app")
        SettingRow("Screenshots", "Always allowed") { asks.say(STILL_MADE) }
        Divider()
        SettingRow("Support", "Report a problem, get help") { asks.say(STILL_MADE) }
        Divider()
        SettingRow("About", "Version, licenses and what’s new") { asks.say(STILL_MADE) }
    }
}

@Composable
private fun Group(title: String) = Text(title, Modifier.padding(top = 16.dp).semantics { heading() }, style = words(15.sp, 650, 1.3), color = MaterialTheme.colorScheme.primary)

@Composable
private fun RowWords(title: String, line: String, modifier: Modifier) = Column(modifier) {
    Text(title, style = words(16.sp, 600, 1.3), color = MaterialTheme.colorScheme.onSurface)
    Text(line, Modifier.padding(top = 2.dp), style = words(14.sp, line = 1.35), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SettingRow(title: String, line: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    RowWords(title, line, Modifier.weight(1f))
    Glyph(R.drawable.glyph_forward, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Switch(on: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.width(56.dp).height(32.dp).background(if (on) colors.primary else colors.onSurfaceVariant, CircleShape).padding(4.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(24.dp).background(if (on) colors.onPrimary else GoreeCloudTheme.colors.canvas, CircleShape)) }
}

internal const val NO_AI = "Not available yet. Nothing was saved, and this preview can’t go online."

/** Nothing that is typed here leaves this page. The preview has no AI feature and no way to keep a key yet. */
@Composable
internal fun AiPage(onBack: () -> Unit, onSave: () -> Unit) {
    var own by remember { mutableStateOf(true) }
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    SettingsFrame("AI", onBack, foot = {
        Pill("Test and save", Weight.Main, onSave, Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 16.dp), style = words(17.sp, 650, 1.2), height = 56.dp)
    }) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("AI is off, and the store has no AI features yet. When one comes, it uses only what you connect and choose here.", Modifier.padding(top = 8.dp), style = words(15.sp, line = 1.5), color = soft)
            Column(Modifier.padding(top = 8.dp).selectableGroup()) {
                Choice("My GoreeCloud AI server", "Questions stay on a server you run.", own) { own = true }
                if (own) Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Field("Address", "https://", address) { address = it }
                    Field("Access token", "Hidden after saving", token, secret = true) { token = it }
                }
                Divider()
                Choice("OpenRouter", "With your own key. Questions leave your phone, and each one can cost money.", !own) { own = false }
                if (!own) Column(Modifier.padding(bottom = 18.dp)) { Field("API key", "Hidden after saving", key, secret = true) { key = it } }
            }
            Text("Keys stay in Android’s protected storage. They are never in logs, backups or sync.", Modifier.padding(top = 6.dp), style = words(14.sp, line = 1.5), color = soft)
        }
    }
}

@Composable
private fun Choice(title: String, line: String, chosen: Boolean, onChoose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onChoose).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(26.dp).border(if (chosen) 8.dp else 2.dp, if (chosen) colors.primary else colors.onSurfaceVariant, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, style = words(17.sp, 650, 1.3), color = colors.onSurface)
            Text(line, Modifier.padding(top = 3.dp), style = RowLine, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Field(label: String, hint: String, value: String, secret: Boolean = false, onValue: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column {
        Text(label, style = words(14.sp, 600, 1.3), color = colors.onSurface)
        BasicTextField(
            value, onValue, Modifier.fillMaxWidth().padding(top = 6.dp).semantics { contentDescription = label },
            textStyle = words(16.sp).copy(color = colors.onSurface), singleLine = true, cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { field ->
                Box(
                    Modifier.heightIn(min = 48.dp).background(colors.surfaceVariant, RoundedCornerShape(16.dp)).border(1.5.dp, Color(0xFF8A8A8A), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) Text(hint, style = words(16.sp), color = colors.onSurfaceVariant)
                    field()
                }
            },
        )
    }
}
