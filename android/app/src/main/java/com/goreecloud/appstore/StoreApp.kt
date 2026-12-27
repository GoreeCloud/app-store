package com.goreecloud.appstore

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.goreecloud.ui.material3.GoreeCloudTheme
import com.goreecloud.ui.material3.GoreeGlassDensity
import com.goreecloud.ui.material3.GoreeGlassSurface
import kotlinx.coroutines.launch

internal enum class Place(val label: String, val glyph: Int) {
    Discover("Discover", R.drawable.glyph_discover), Library("Library", R.drawable.glyph_library), Updates("Updates", R.drawable.glyph_updates),
}

/** What the store asks Android to do. Each one says whether it worked. */
internal interface Android {
    fun openApp(id: String): Boolean
    fun openInfo(id: String): Boolean
    fun openLink(address: String): Boolean
}

internal const val NO_DOWNLOADS = "Not available yet. This preview can’t download or update apps."
internal const val NO_PROFILE = "Profile and settings are coming soon."
internal const val NO_NEARBY = "Not available yet. For a file, use APK Installer."

@Composable
internal fun StoreApp(shelf: Shelf, android: Android, onAgain: () -> Unit, start: Place = Place.Discover) {
    var place by rememberSaveable { mutableStateOf(start) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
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
    val current by rememberUpdatedState(shelf)
    val asks = remember(android, onAgain) {
        object : Asks {
            override fun page(id: String) { page = id }
            override fun openApp(id: String) { if (!android.openApp(id)) say("Android couldn’t open this app.") }
            override fun install(id: String?) = say(NO_DOWNLOADS)
            override fun profile() = say(NO_PROFILE)
            override fun fromFile() {
                val installer = (current as? Shelf.Open)?.find("com.goreecloud.apkinstaller")
                if (installer?.here?.canOpen != true || !android.openApp(installer.id)) say(NO_NEARBY)
            }
            override fun again() = onAgain()
        }
    }
    val app = (shelf as? Shelf.Open)?.find(page)
    BackHandler(app != null || place != Place.Discover) { if (app != null) page = null else place = Place.Discover }
    val lists = Place.entries.map { rememberLazyListState() }
    Box(Modifier.fillMaxSize().background(GoreeCloudTheme.colors.canvas)) {
        Crossfade(app?.id, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "page") { id ->
            val shown = (shelf as? Shelf.Open)?.find(id)
            if (shown != null) {
                AppPage(
                    shown, shelf.icons[shown.id], asks, { page = null },
                    { if (!android.openLink(shown.about.source)) say("No app on this phone can open that link.") },
                    { if (!android.openInfo(shown.id)) say("Android couldn’t show this app’s settings.") },
                )
            } else {
                val bars = WindowInsets.systemBars.asPaddingValues()
                val padding = PaddingValues(top = bars.calculateTopPadding(), bottom = bars.calculateBottomPadding() + 112.dp)
                when (place) {
                    Place.Discover -> Discover(shelf, asks, lists[0], padding)
                    Place.Library -> Library(shelf, asks, lists[1], padding)
                    Place.Updates -> Updates(shelf, asks, lists[2], padding)
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SnackbarHost(notices) { Snackbar(it, shape = RoundedCornerShape(18.dp)) }
            if (app == null) StoreBar(place, (shelf as? Shelf.Open)?.ready?.size ?: 0) { place = it }
        }
    }
}

/** The approved bar: three places of equal width, and how many updates are ready. */
@Composable
private fun StoreBar(place: Place, updates: Int, go: (Place) -> Unit) = GoreeGlassSurface(
    Modifier.widthIn(max = 480.dp).fillMaxWidth(), RoundedCornerShape(34.dp), GoreeGlassDensity.Panel, shadowElevation = 10.dp,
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
