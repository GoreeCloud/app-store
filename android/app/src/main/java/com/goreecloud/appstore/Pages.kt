package com.goreecloud.appstore

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goreecloud.appstore.install.Step
import com.goreecloud.appstore.trust.Featured
import com.goreecloud.appstore.trust.Refusal

/** What a tap on a page asks for. The store decides what happens. */
internal interface Asks {
    fun page(id: String)
    fun openApp(id: String)
    /** Getting or updating an app. */
    fun install(id: String?)
    fun profile()
    fun fromFile()
    fun again()
    fun discover()
    fun report()
}

private const val FIRST_LOOK = 6

@Composable
internal fun Discover(shelf: Shelf, asks: Asks, list: LazyListState, padding: PaddingValues, steps: Map<String, Step> = emptyMap()) {
    var typed by rememberSaveable { mutableStateOf("") }
    var all by rememberSaveable { mutableStateOf(false) }
    PageList(list, padding) {
        item("title") { Middle { PageHeader("Discover", asks::profile) } }
        if (shelf !is Shelf.Open) {
            notOpen(shelf, asks)
            return@PageList
        }
        item("search") { Middle { SearchField(typed) { typed = it } } }
        if (typed.isBlank()) {
            shelf.featured?.let { top -> item("top") { TopApp(top, shelf.find(top.id)?.name ?: top.title) { asks.page(top.id) } } }
            // What isn't here yet comes first.
            val apps = shelf.apps.sortedBy { it.here != null }
            item("heading") {
                Middle {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Ready for your phone", Modifier.weight(1f).semantics { heading() }, style = SectionTitle)
                        if (apps.size > FIRST_LOOK) Pill(if (all) "Fewer apps" else "All apps", Weight.Bare, { all = !all }, side = 4.dp)
                    }
                }
            }
            appList(if (all) apps else apps.take(FIRST_LOOK), shelf.icons, asks, steps) { it.about.summary }
        } else {
            val found = search(shelf.apps, typed)
            if (found.isEmpty()) item("none") { Middle { Text("No app matches “${typed.trim()}”.", Modifier.padding(top = 24.dp), style = Body) } }
            appList(found, shelf.icons, asks, steps) { it.about.summary }
        }
    }
}

@Composable
internal fun Library(shelf: Shelf, asks: Asks, list: LazyListState, padding: PaddingValues, steps: Map<String, Step> = emptyMap()) {
    var everywhere by rememberSaveable { mutableStateOf(false) }
    PageList(list, padding) {
        item("title") { Middle { PageHeader("Library", asks::profile) } }
        if (shelf !is Shelf.Open) {
            notOpen(shelf, asks)
            return@PageList
        }
        item("which") { Middle { WhichApps(everywhere) { everywhere = it } } }
        if (everywhere) {
            item("soon") {
                Middle {
                    Text("Apps from your other devices can’t be shown yet. That needs Open Sync, which the store doesn’t use yet.",
                        Modifier.padding(top = 20.dp), style = Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (shelf.here.isEmpty()) {
            item("empty") {
                MiddleWords(BagLook.Empty, "An open, empty bag with three places for apps", "Your bag is empty",
                    "No GoreeCloud apps are on this phone yet. What you get from the store shows up here.", "Find your first app", Weight.Main, asks::discover)
            }
        } else {
            item("count") {
                Middle { Text(librarySummary(shelf.here), Modifier.padding(top = 20.dp, bottom = 4.dp), style = Body, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            appList(shelf.here, shelf.icons, asks, steps) { standingLine(it) }
            item("file") { Middle { Pill("Install from a file or a nearby device", Weight.Bare, asks::fromFile, Modifier.padding(top = 8.dp), side = 0.dp, style = words(16.sp, 600, 1.3)) } }
        }
    }
}

@Composable
internal fun Updates(shelf: Shelf, asks: Asks, list: LazyListState, padding: PaddingValues, steps: Map<String, Step> = emptyMap(), now: Long = System.currentTimeMillis()) {
    PageList(list, padding) {
        item("title") { Middle { PageHeader("Updates", asks::profile) } }
        if (shelf !is Shelf.Open) {
            notOpen(shelf, asks)
            return@PageList
        }
        val soft = @Composable { MaterialTheme.colorScheme.onSurfaceVariant }
        if (shelf.ready.isNotEmpty()) {
            item("count") {
                Middle {
                    Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (shelf.ready.size == 1) "1 update today" else "${shelf.ready.size} updates today", Modifier.weight(1f), style = words(16.sp), color = soft())
                        Pill("Update all", Weight.Main, { asks.install(null) })
                    }
                }
            }
            rows(shelf.ready, "ready") { app, last ->
                val step = steps[app.id]
                if (step != null) StepRow(app, shelf.icons[app.id], step) { asks.page(app.id) } else AppRow(app, shelf.icons[app.id], app.about.notes ?: "Version ${app.about.version}", { asks.page(app.id) }, lines = 3) {
                    Pill("Update", Weight.Outline, { asks.install(app.id) }, says = "Update ${app.name}", side = 16.dp)
                }
                if (!last) Divider()
            }
        } else if (shelf.waiting.isEmpty()) {
            item("quiet") {
                Middle {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        AllUpToDate()
                        Text("All up to date", Modifier.padding(top = 4.dp).semantics { heading() }, style = words(26.sp, 700, 1.2, -0.015))
                        Text("Nothing newer is in the store’s list.", Modifier.padding(top = 8.dp), style = words(17.sp, line = 1.5), color = soft(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        if (shelf.waiting.isNotEmpty()) {
            item("waiting") {
                Middle {
                    Text("Waiting on purpose", Modifier.padding(top = 16.dp).semantics { heading() }, style = SectionTitle)
                    Text("New versions wait $WAIT_DAYS days, so a bad one is caught before it reaches you.", Modifier.padding(top = 6.dp), style = Body, color = soft())
                }
            }
            rows(shelf.waiting, "waiting") { app, last ->
                val step = steps[app.id]
                if (step != null) StepRow(app, shelf.icons[app.id], step) { asks.page(app.id) } else AppRow(app, shelf.icons[app.id], days((app.standing as Standing.Waiting).days) + " left", { asks.page(app.id) },
                    lineColor = com.goreecloud.ui.material3.GoreeCloudTheme.colors.warning) {
                    Pill("Get it now", Weight.Bare, { asks.install(app.id) }, says = "Update ${app.name} now", side = 8.dp)
                }
                if (!last) Divider()
            }
        }
        val earlier = shelf.here.filter { it.here!!.lastUpdated > it.here.firstInstalled }.sortedByDescending { it.here!!.lastUpdated }.take(5)
        if (earlier.isNotEmpty()) {
            item("earlier") { Middle { Text("Updated earlier", Modifier.padding(top = 16.dp).semantics { heading() }, style = SectionTitle) } }
            rows(earlier, "earlier") { app, last ->
                AppRow(app, shelf.icons[app.id], dayText(app.here!!.lastUpdated, now), { asks.page(app.id) }) {}
                if (!last) Divider()
            }
        }
    }
}

@Composable
private fun PageList(state: LazyListState, padding: PaddingValues, content: LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize(), state, padding, horizontalAlignment = Alignment.CenterHorizontally, content = content)

/** The words of a page keep to the middle. Artwork may use the whole width. */
@Composable
internal fun Middle(content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = PageWidth).fillMaxWidth().padding(horizontal = 20.dp)) { content() }
}

@Composable
internal fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

private fun LazyListScope.rows(apps: List<ShelfApp>, part: String, row: @Composable LazyItemScope.(ShelfApp, Boolean) -> Unit) =
    items(apps.size, { "$part ${apps[it].id}" }) { index -> Middle { row(apps[index], index == apps.lastIndex) } }

internal fun LazyListScope.appList(apps: List<ShelfApp>, icons: Map<String, ImageBitmap>, asks: Asks, steps: Map<String, Step>, actions: Boolean = true, line: (ShelfApp) -> String) =
    rows(apps, "app") { app, last ->
        val ready = app.standing == Standing.UpdateReady
        val colors = MaterialTheme.colorScheme
        val step = steps[app.id]
        val words = if (step == null) line(app) else stepLine(app, step)
        val news = ready && words == standingLine(app)
        AppRow(app, icons[app.id], words, { asks.page(app.id) }, lineColor = if (news) colors.primary else colors.onSurfaceVariant, lineWeight = if (news) 600 else 400) {
            when {
                step is Step.Getting -> Text(percent(step), style = ButtonWords, color = colors.onPrimaryContainer)
                step != null || !actions -> Unit
                app.here == null -> Pill("Get", Weight.Soft, { asks.install(app.id) }, says = "Get ${app.name}")
                ready -> Pill("Update", Weight.Main, { asks.install(app.id) }, says = "Update ${app.name}", side = 16.dp)
                app.here.canOpen -> Pill("Open", Weight.Outline, { asks.openApp(app.id) }, says = "Open ${app.name}")
            }
        }
        if (!last) Divider()
    }

private fun percent(step: Step) = "${((stepPart(step) ?: 0f) * 100).toInt()}%"

/** An update on its way: how far it is, and a bar below. The words open its page. */
@Composable
private fun StepRow(app: ShelfApp, icon: ImageBitmap?, step: Step, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = "See how it’s going", onClick = onOpen).heightIn(min = 72.dp).padding(vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val colors = MaterialTheme.colorScheme
    AppIcon(icon, 52.dp)
    Column(Modifier.weight(1f)) {
        Row(Modifier.fillMaxWidth()) {
            Text(app.name, Modifier.weight(1f), style = RowTitle, color = colors.onSurface)
            if (step is Step.Getting) Text(percent(step), style = RowLine, color = colors.onSurfaceVariant)
        }
        Text(stepLine(app, step), style = RowLine, color = colors.onSurfaceVariant)
        stepPart(step)?.let { part -> Box(Modifier.padding(top = 8.dp)) { Bar(part, "${app.name}: ${stepLine(app, step)}", 8.dp, colors.primary) } }
    }
}

internal fun refusalWords(why: Refusal): Pair<String, String> = when (why) {
    Refusal.NOT_SIGNED -> "The app list isn’t genuine" to "It isn’t signed by the store’s keys, so nothing from it is shown. The apps on your phone are not affected."
    Refusal.CHANGED -> "The app list was changed" to "It isn’t what was signed, so nothing from it is shown."
    Refusal.OLDER -> "The app list is an old one" to "This phone has already seen a newer list, so nothing from this one is shown."
    Refusal.OUT_OF_DATE -> "The app list has run out" to "It is past its last day. Install a newer version of the store, and check that the phone’s date is right."
    Refusal.DAMAGED_RECORD -> "The store’s own record is damaged" to "It can’t tell whether this list is the newest, so nothing from it is shown."
    Refusal.BUSY -> "The store is still checking" to "Another check hasn’t finished. Try again in a moment."
    Refusal.UNREACHABLE -> "The app list can’t be reached" to "Try again in a moment."
    Refusal.INCOMPLETE, Refusal.UNREADABLE -> "The app list can’t be read" to "A part of it is missing or damaged, so nothing from it is shown."
}

@Composable
private fun SearchField(typed: String, onType: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        typed, onType,
        Modifier.fillMaxWidth().padding(top = 14.dp).semantics { contentDescription = "Search apps" },
        textStyle = words(16.sp).copy(color = colors.onSurface), singleLine = true, cursorBrush = SolidColor(colors.primary),
        decorationBox = { field ->
            Row(
                Modifier.heightIn(min = 48.dp).background(colors.surfaceVariant, RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Glyph(R.drawable.glyph_search, 20.dp, colors.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (typed.isEmpty()) Text("Search apps", style = words(16.sp), color = colors.onSurfaceVariant)
                    field()
                }
            }
        },
    )
}

/** The one app at the top. Its artwork is a night landscape, so its colors stay the same in light and dark. */
@Composable
private fun TopApp(top: Featured, name: String, onOpen: () -> Unit) = Box(Modifier.fillMaxWidth().padding(top = 18.dp).background(Night)) {
    Image(painterResource(R.drawable.scene_gallery), contentDescription = null, Modifier.matchParentSize(), alignment = Alignment.BottomEnd, contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = PageWidth).fillMaxWidth().heightIn(min = 214.dp).padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.padding(bottom = 16.dp)) {
                Text(top.title, Modifier.widthIn(max = 220.dp).semantics { heading() }, color = Color.White, style = words(26.sp, 700, 1.15, -0.015))
                Text(top.text, Modifier.widthIn(max = 200.dp).padding(top = 6.dp), color = Color.White, style = words(15.sp))
            }
            PillSurface("See $name", onOpen, Modifier, "See $name", ButtonWords, 48.dp, 22.dp, fill = Color.White, ink = Night)
        }
    }
}

private val Night = Color(0xFF2A2163)

@Composable
private fun WhichApps(everywhere: Boolean, onChoose: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).background(colors.surfaceVariant, RoundedCornerShape(26.dp)).selectableGroup().padding(4.dp)) {
        for ((value, label) in listOf(false to "This phone", true to "All my apps")) {
            val chosen = value == everywhere
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(if (chosen) colors.surface else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { onChoose(value) }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = ButtonWords.copy(fontWeight = FontWeight(if (chosen) 650 else 600)), color = if (chosen) colors.onSurface else colors.onSurfaceVariant) }
        }
    }
}
