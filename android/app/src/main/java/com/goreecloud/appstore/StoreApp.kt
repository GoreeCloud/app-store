package com.goreecloud.appstore

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goreecloud.appstore.install.Step
import com.goreecloud.ui.material3.GoreeCloudTheme
import kotlinx.coroutines.launch

internal enum class Place(val label: String, val glyph: Int) {
    Discover("Discover", R.drawable.glyph_discover), Library("Library", R.drawable.glyph_library), Updates("Updates", R.drawable.glyph_updates),
}

/** What the store asks Android to do. Each one says whether it worked. */
internal interface Android {
    fun openApp(id: String): Boolean
    fun openInfo(id: String): Boolean
    fun openLink(address: String): Boolean
    /** Shows Android's own question about an install. */
    fun ask(question: Intent): Boolean
    fun openSpace(): Boolean
    /** Android's "allow from this source" switch for the store. */
    fun openInstallSwitch(): Boolean
    fun mayInstall(): Boolean
    /** The private form for security problems. A file or list that was changed is one. */
    fun report(): Boolean
}

internal const val NO_DOWNLOADS = "Not available yet. This preview can’t download or update apps."
internal const val NO_NEARBY = "Not available yet. For a file, use APK Installer."

/** The pages above the three places. Install and app pages also carry the app's ID. */
private const val SETTINGS = "settings"
private const val AI = "ai"
private const val WAY = "way "
private const val PAGE = "page "

@Composable
internal fun StoreApp(
    shelf: Shelf, android: Android, onAgain: () -> Unit, start: Place = Place.Discover, installs: Installs = NoInstalls,
    plan: UpdatePlan = UpdatePlan.AfterThreeDays, onlyWifi: Boolean = true, onWifi: (Boolean) -> Unit = {}, onChanged: () -> Unit = {}, returns: Int = 0,
) {
    var place by rememberSaveable { mutableStateOf(start) }
    // What is on top of the places. The last one is on screen.
    var above by rememberSaveable { mutableStateOf(listOf<String>()) }
    val steps by installs.steps.collectAsState()
    val notices = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val say = { words: String ->
        scope.launch {
            // The newest answer counts. Old ones don't line up behind each other.
            notices.currentSnackbarData?.dismiss()
            notices.showSnackbar(words)
        }
        Unit
    }
    val notice = say
    val go = { to: String ->
        // A message about the page before could cover a button on the next one.
        notices.currentSnackbarData?.dismiss()
        above = above - to + to
    }
    val goBack = {
        above.lastOrNull()?.takeIf { it.startsWith(WAY) }?.let { installs.seen(it.removePrefix(WAY)) }
        above = above.dropLast(1)
    }
    val current by rememberUpdatedState(shelf)
    val openReport = { if (!android.report()) say("No app on this phone can open the report form.") }
    val asks = remember(android, onAgain, installs) {
        object : Asks {
            override fun page(id: String) = go(if (id in installs.steps.value) WAY + id else PAGE + id)
            override fun openApp(id: String) { if (!android.openApp(id)) say("Android couldn’t open this app.") }
            override fun install(id: String?) {
                if (!installs.ready) return say(NO_DOWNLOADS)
                val open = current as? Shelf.Open ?: return say("Getting apps works again once you’re online.")
                val under = installs.steps.value
                if (id == null) return open.ready.filter { it.id !in under }.forEach(installs::start)
                if (id !in under) installs.start(open.find(id) ?: return)
                go(WAY + id)
            }
            override fun profile() = go(SETTINGS)
            override fun fromFile() {
                val installer = (current as? Shelf.Open)?.find("com.goreecloud.apkinstaller")
                if (installer?.here?.canOpen != true || !android.openApp(installer.id)) say(NO_NEARBY)
            }
            override fun again() = onAgain()
            override fun discover() { place = Place.Discover }
            override fun report() = openReport()
        }
    }
    val settings = remember(android, onWifi) {
        object : SettingsAsks {
            override fun back() = goBack()
            override fun ai() = go(AI)
            override fun onlyWifi(on: Boolean) = onWifi(on)
            override fun allowInstalling() { if (!android.openInstallSwitch()) say("Android couldn’t open its settings.") }
            override fun say(words: String) = notice(words)
        }
    }
    for ((id, step) in steps) key(id) {
        if (step is Step.AndroidAsks && !step.shown) LaunchedEffect(step.question) {
            installs.asked(id)
            if (!android.ask(step.question)) say("Android’s question can’t be shown right now.")
        }
        if (step == Step.Canceled) LaunchedEffect(Unit) {
            above = above - (WAY + id)
            installs.seen(id)
            say("Canceled. Nothing was changed.")
        }
        // The lists show what is on the phone now, also while the end is still on screen.
        if (step.isOver) LaunchedEffect(step) { onChanged() }
    }
    BackHandler(above.isNotEmpty() || place != Place.Discover) { if (above.isNotEmpty()) goBack() else place = Place.Discover }
    val lists = Place.entries.map { rememberLazyListState() }
    // An app's page waits while the list is being checked, and the places show meanwhile.
    val top = above.lastOrNull()?.takeIf { it == SETTINGS || it == AI || shelf.list?.find(it.substringAfter(' ')) != null }
    Box(Modifier.fillMaxSize().background(GoreeCloudTheme.colors.canvas)) {
        Crossfade(top, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "page") { shown ->
            val app = shown?.takeIf { it.startsWith(WAY) || it.startsWith(PAGE) }?.let { shelf.list?.find(it.substringAfter(' ')) }
            when {
                shown == SETTINGS -> SettingsPage(plan, onlyWifi, remember(returns) { android.mayInstall() }, settings)
                shown == AI -> AiPage(goBack) { say(NO_AI) }
                app != null && shown?.startsWith(WAY) == true -> {
                    val last = remember { arrayOfNulls<Telling>(1) }
                    steps[app.id]?.let { step -> tell(app, step, remember(step::class, returns) { installs.room(app) })?.let { last[0] = it } }
                    last[0]?.let { telling ->
                        InstallPage(app, shelf.list?.icons?.get(app.id), telling, plan, goBack, { go(SETTINGS) }) { act ->
                            when (act) {
                                Act.Cancel -> installs.cancel(app.id)
                                Act.Ask -> (steps[app.id] as? Step.AndroidAsks)?.let { if (!android.ask(it.question)) say("Android’s question can’t be shown right now.") }
                                Act.Open -> asks.openApp(app.id)
                                Act.Leave -> {
                                    installs.seen(app.id)
                                    above = emptyList()
                                }
                                Act.Again -> installs.start(app)
                                Act.Report -> openReport()
                                Act.Space -> if (!android.openSpace()) say("Android couldn’t open its storage settings.")
                                Act.Allow -> settings.allowInstalling()
                            }
                        }
                    }
                }
                app != null -> AppPage(
                    app, shelf.list?.icons?.get(app.id), asks, goBack,
                    { if (!android.openLink(app.about.source)) say("No app on this phone can open that link.") },
                    { if (!android.openInfo(app.id)) say("Android couldn’t show this app’s settings.") },
                    step = steps[app.id], ready = installs.ready,
                )
                else -> {
                    val bars = WindowInsets.systemBars.asPaddingValues()
                    val padding = PaddingValues(top = bars.calculateTopPadding(), bottom = bars.calculateBottomPadding() + 112.dp)
                    when (place) {
                        Place.Discover -> Discover(shelf, asks, lists[0], padding, steps)
                        Place.Library -> Library(shelf, asks, lists[1], padding, steps)
                        Place.Updates -> Updates(shelf, asks, lists[2], padding, steps)
                    }
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SnackbarHost(notices) { Snackbar(it, shape = RoundedCornerShape(18.dp)) }
            if (top == null) StoreBar(place, (shelf as? Shelf.Open)?.ready?.size ?: 0) { place = it }
        }
    }
}

/** The approved bar: three places of equal width, and how many updates are ready. */
@Composable
private fun StoreBar(place: Place, updates: Int, go: (Place) -> Unit) = Surface(
    Modifier.widthIn(max = 480.dp).fillMaxWidth(), RoundedCornerShape(34.dp), GoreeCloudTheme.colors.lensSolid,
    contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 10.dp,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.selectableGroup().padding(6.dp)) {
        for (one in Place.entries) {
            val chosen = one == place
            val ink = if (chosen) colors.onPrimaryContainer else colors.onSurfaceVariant
            val count = updates.takeIf { one == Place.Updates && it > 0 }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).background(if (chosen) colors.primaryContainer else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { go(one) }
                    .semantics { contentDescription = one.label + when (count) { null -> ""; 1 -> ", 1 update"; else -> ", $count updates" } }
                    .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Glyph(one.glyph, 22.dp, ink)
                Text(one.label + (count?.let { ", $it" } ?: ""), Modifier.clearAndSetSemantics { }, style = words(13.sp, 600, 1.2), color = ink, textAlign = TextAlign.Center)
            }
        }
    }
}
