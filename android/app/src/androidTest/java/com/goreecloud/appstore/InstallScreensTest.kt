package com.goreecloud.appstore

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.goreecloud.appstore.install.Refused
import com.goreecloud.appstore.install.Room
import com.goreecloud.appstore.install.Step
import com.goreecloud.appstore.install.Stop
import com.goreecloud.appstore.trust.Refusal
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The way of an app to the phone, settings and problems, with a made-up installer. Keeps a picture of every drawing. */
class InstallScreensTest {
    @get:Rule val rule = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val asked = mutableListOf<String>()
    private val android = object : Android {
        override fun openApp(id: String) = asked.add("open $id")
        override fun openInfo(id: String) = asked.add("info $id")
        override fun openLink(address: String) = asked.add("link $address")
        override fun ask(question: Intent) = asked.add("ask ${question.action}")
        override fun openSpace() = asked.add("space")
        override fun openInstallSwitch() = asked.add("switch")
        override fun mayInstall() = true
        override fun report() = asked.add("report")
    }
    private val made = object : Installs {
        override val ready = true
        override val steps = MutableStateFlow<Map<String, Step>>(emptyMap())
        override fun start(app: ShelfApp) { asked += "start ${app.name}"; steps.update { it + (app.id to Step.InLine) } }
        override fun cancel(id: String) { asked += "cancel"; steps.update { it + (id to Step.Canceled) } }
        override fun asked(id: String) = steps.update { it + (id to (it[id] as Step.AndroidAsks).copy(shown = true)) }
        override fun seen(id: String) = steps.update { if (it[id]?.isOver == true) it - id else it }
        override fun room(app: ShelfApp) = Room(22_000_000, 60_000_000)
    }
    private val catalog by lazy { readCatalog(app) }
    private fun shelf(vararg here: String): Shelf.Open {
        val phone = here.associate { name ->
            val one = catalog.first.apps.single { it.name == name }
            one.id to Installed(one.details!!.version, one.details!!.code - 1, setOf(one.details!!.signer), 0, 0, true)
        }
        val apps = shelve(catalog.first.apps, phone, UpdatePlan.RightAway, catalog.first.apps.first().details!!.listed)
        return Shelf.Open(apps, catalog.first.featured, catalog.second)
    }
    private val gallery by lazy { shelf().apps.single { it.name == "Gallery" } }
    private fun now(step: Step) { rule.runOnIdle { made.steps.update { it + (gallery.id to step) } }; rule.waitForIdle() }

    private fun getGallery() {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("All apps"))
        rule.onNodeWithText("All apps").performClick()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Get Gallery"))
        rule.onNodeWithContentDescription("Get Gallery").performClick()
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        val folder = File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return).apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun show(dark: Boolean = false, content: @Composable () -> Unit) =
        rule.setContent { StoreTheme(dark) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() } } }
    private fun store(shelf: Shelf = shelf(), start: Place = Place.Discover, installs: Installs = made) = show { StoreApp(shelf, android, {}, start, installs) }

    @Test fun everyStepLooksLikeItsDrawing() {
        var step by mutableStateOf<Step>(Step.InLine)
        var dark by mutableStateOf(false)
        rule.setContent { StoreTheme(dark) { InstallPage(gallery, catalog.second[gallery.id], tell(gallery, step, made.room(gallery))!!, UpdatePlan.AfterThreeDays, {}, {}, {}) } }
        val size = gallery.about.size
        for ((name, next) in listOf(
            "12-getting" to Step.Getting(size * 64 / 100, size), "13-asking" to Step.AndroidAsks(Intent(), true), "14-done" to Step.Installed,
            "14b-unseen" to Step.InstalledUnseen, "15-stopped" to Step.StoreStopped(Stop.CHANGED), "16-no-room" to Step.StoreStopped(Stop.NO_ROOM),
            "16b-android-refused" to Step.AndroidRefused(Refused.BLOCKED, "Status 2"),
        )) for (night in listOf(false, true)) {
            step = next
            dark = night
            picture("$name-${if (night) "dark" else "light"}")
        }
    }

    @Test fun settingsAndProblemsLookLikeTheirDrawings() {
        var what by mutableStateOf("")
        var dark by mutableStateOf(false)
        val quiet = object : SettingsAsks {
            override fun back() = Unit
            override fun ai() = Unit
            override fun onlyWifi(on: Boolean) = Unit
            override fun allowInstalling() = Unit
            override fun say(words: String) = Unit
        }
        rule.setContent {
            StoreTheme(dark) {
                key(what) {
                    when (what) {
                        "17-settings" -> SettingsPage(UpdatePlan.AfterThreeDays, true, true, quiet)
                        "18-ai" -> AiPage({}, {})
                        "19-checking" -> StoreApp(Shelf.Opening, android, {})
                        "20-offline" -> StoreApp(Shelf.Closed(Refusal.UNREACHABLE, shelf(), System.currentTimeMillis()), android, {})
                        "20b-offline-first-time" -> StoreApp(Shelf.Closed(Refusal.UNREACHABLE), android, {})
                        "21-refused" -> StoreApp(Shelf.Closed(Refusal.NOT_SIGNED), android, {})
                        "22-empty" -> StoreApp(shelf(), android, {}, Place.Library)
                    }
                }
            }
        }
        for (name in listOf("17-settings", "18-ai", "19-checking", "20-offline", "20b-offline-first-time", "21-refused", "22-empty")) for (night in listOf(false, true)) {
            what = name
            dark = night
            // The page for checking glows on and on, so the test moves its clock by hand.
            rule.mainClock.autoAdvance = name != "19-checking"
            if (name == "19-checking") rule.mainClock.advanceTimeBy(1000)
            picture("$name-${if (night) "dark" else "light"}")
        }
    }

    @Test fun walksAnAppToThePhone() {
        store()
        getGallery()
        rule.onNodeWithText("Gallery is next").assertIsDisplayed()
        now(Step.Getting(gallery.about.size / 2, gallery.about.size))
        rule.onNodeWithText("Getting Gallery").assertIsDisplayed()
        now(Step.Checking)
        rule.onNodeWithText("Checking Gallery").assertIsDisplayed()
        now(Step.AndroidAsks(Intent("question")))
        rule.onNodeWithText("Show the question").performScrollTo().performClick()
        now(Step.Installing)
        rule.onNodeWithText("Cancel").assertDoesNotExist()
        now(Step.Installed)
        rule.onNodeWithText("Gallery is on your phone").assertIsDisplayed()
        rule.onNodeWithText("Open Gallery").performScrollTo().performClick()
        rule.onNodeWithText("Back to the store").performScrollTo().performClick()
        rule.onNodeWithText("Ready for your phone").assertExists()
        rule.runOnIdle {
            // Once by itself, and once more because the person asked for it.
            assertEquals(listOf("start Gallery", "ask question", "ask question", "open ${gallery.id}"), asked)
            assertEquals("it is forgotten after it was seen", emptyMap<String, Step>(), made.steps.value)
        }
    }

    @Test fun cancelingGoesBackAndSaysSo() {
        store()
        getGallery()
        rule.onNodeWithText("Cancel").performScrollTo().performClick()
        rule.onNodeWithText("Canceled. Nothing was changed.").assertIsDisplayed()
        rule.onNodeWithText("Gallery is next").assertDoesNotExist()
    }

    @Test fun refusalsSayWhatToDoNext() {
        store()
        getGallery()
        now(Step.StoreStopped(Stop.CHANGED))
        rule.onNodeWithText("Report this").performScrollTo().performClick()
        now(Step.StoreStopped(Stop.NO_ROOM))
        rule.onNodeWithText("60 MB needed").assertExists()
        rule.onNodeWithText("Free up space").performScrollTo().performClick()
        now(Step.StoreStopped(Stop.NOT_ALLOWED))
        rule.onNodeWithText("Open Android settings").performScrollTo().performClick()
        rule.onNodeWithText("Try again").performScrollTo().performClick()
        rule.onNodeWithText("Gallery is next").assertIsDisplayed()
        rule.runOnIdle { assertEquals(listOf("start Gallery", "report", "space", "switch", "start Gallery"), asked) }
    }

    @Test fun updatesShowHowFarTheyAre() {
        store(shelf("Gallery", "Notify"), Place.Updates)
        rule.onNodeWithText("Update all").performClick()
        now(Step.Getting((gallery.about.size * 64 + 99) / 100, gallery.about.size))
        rule.onNodeWithText("64%").assertIsDisplayed()
        picture("6-updates-on-the-way")
        rule.runOnIdle { assertEquals(listOf("start Gallery", "start Notify"), asked) }
        rule.onNodeWithText("Gallery").performClick()
        rule.onNodeWithText("Getting Gallery").assertIsDisplayed()
    }

    @Test fun settingsWorkOrSayThatTheyDoNot() {
        var wifi by mutableStateOf(true)
        show { StoreApp(shelf(), android, {}, installs = made, onlyWifi = wifi, onWifi = { wifi = it }) }
        rule.onNodeWithContentDescription("Profile and settings").performClick()
        rule.onNode(isToggleable()).performScrollTo().assertIsOn().performClick().assertIsOff()
        rule.onNodeWithText("Installing apps").performScrollTo().performClick()
        rule.onNodeWithText("Support").performScrollTo().performClick()
        rule.onNodeWithText(STILL_MADE).assertIsDisplayed()
        rule.onNodeWithText("AI").performScrollTo().performClick()
        rule.onNodeWithText("Test and save").performScrollTo().performClick()
        rule.onNodeWithText(NO_AI).assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("GoreeCloud Labs").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Ready for your phone").assertExists()
        rule.runOnIdle { assertFalse(wifi); assertEquals(listOf("switch"), asked) }
    }

    /** Android writes saved state to disk. A token must never be in it. */
    @Test fun aTypedTokenIsNotKept() {
        val restart = StateRestorationTester(rule)
        restart.setContent { StoreTheme(false) { AiPage({}, {}) } }
        rule.onNodeWithContentDescription("Access token").performTextInput("made-up-token")
        rule.onNodeWithContentDescription("Access token").fetchSemanticsNode().config.let {
            assertTrue("screen readers treat it as a secret", SemanticsProperties.Password in it)
            assertEquals("only dots are drawn", "•".repeat(13), it[SemanticsProperties.EditableText].text)
        }
        restart.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Hidden after saving").assertExists()
    }
}
