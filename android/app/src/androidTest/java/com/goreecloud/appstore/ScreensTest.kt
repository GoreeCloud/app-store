package com.goreecloud.appstore

import android.app.Application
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.goreecloud.appstore.trust.Refusal
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Drives the real screens with the signed catalog inside the app and a made-up phone, and keeps a
 * picture of each one to compare with the approved drawings.
 */
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val catalog by lazy { readCatalog(app) }
    private val asked = mutableListOf<String>()
    private val android = object : Android {
        override fun openApp(id: String) = asked.add("open $id")
        override fun openInfo(id: String) = asked.add("info $id")
        override fun openLink(address: String) = asked.add("link $address")
        override fun ask(question: android.content.Intent) = asked.add("ask")
        override fun openSpace() = asked.add("space")
        override fun openInstallSwitch() = asked.add("switch")
        override fun mayInstall() = true
        override fun report() = asked.add("report")
    }

    private fun id(name: String) = catalog.first.apps.single { it.name == name }.id

    /** Six apps on the phone: up to date, ready to update, waiting, and one signed by someone else. */
    private fun shelf(busy: Boolean = true): Shelf.Open {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val apps = catalog.first.apps
        val here = listOf("AI", "APK Installer", "Gallery", "Notify", "Spaces").associate { name ->
            val about = apps.single { it.name == name }.details!!
            val old = busy && name in setOf("Gallery", "Notify", "Spaces")
            id(name) to Installed(about.version, if (old) about.code - 1 else about.code, setOf(about.signer), now - 30 * day, now - (if (name == "AI") 3 else 1) * day, true)
        }
        val listed = apps.first().details!!.listed
        val all = shelve(apps, here, UpdatePlan.AfterThreeDays, listed.plusDays(1)).map {
            // Two of them have waited long enough.
            if (busy && it.name in setOf("Gallery", "Notify")) it.copy(standing = Standing.UpdateReady) else it
        }
        return Shelf.Open(all, catalog.first.featured, catalog.second)
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        val folder = File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return).apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Shows the same thing in light and in dark. */
    private fun both(name: String, content: @Composable () -> Unit) {
        var dark by mutableStateOf(false)
        rule.setContent { StoreTheme(dark) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() } } }
        picture("$name-light")
        dark = true
        picture("$name-dark")
    }

    private fun bringUp(text: String) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))

    @Test fun discover() = both("discover") { StoreApp(shelf(), android, {}) }
    @Test fun library() = both("library") { StoreApp(shelf(), android, {}, Place.Library) }
    @Test fun updates() = both("updates") { StoreApp(shelf(), android, {}, Place.Updates) }
    @Test fun nothingToUpdate() = both("up-to-date") { StoreApp(shelf(busy = false), android, {}, Place.Updates) }
    @Test fun refused() = both("refused") { StoreApp(Shelf.Closed(Refusal.NOT_SIGNED), android, {}) }

    /** The tests once passed with black titles on a black page. Only the pictures showed it. */
    @Test fun titlesCanBeReadInTheDark() {
        var place by mutableStateOf(Place.Discover)
        rule.setContent { StoreTheme(true) { key(place) { Box(Modifier.fillMaxSize().background(Color.Black)) { StoreApp(shelf(), android, {}, place) } } } }
        for ((next, titles) in mapOf(
            Place.Discover to listOf("Discover", "Ready for your phone"), Place.Library to listOf("Library"), Place.Updates to listOf("Updates", "Waiting on purpose", "Updated earlier"),
        )) {
            place = next
            for (title in titles) {
                val picture = rule.onNodeWithText(title).captureToImage().asAndroidBitmap()
                val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
                assertTrue("$title is too dark to read", pixels.count { Color(it).luminance() > 0.6f } > pixels.size / 50)
            }
        }
    }

    @Test fun appPages() {
        val shelf = shelf()
        var name by mutableStateOf("APK Installer")
        rule.setContent { StoreTheme(name == "Gallery") { shelf.apps.firstOrNull { it.name == name }?.let { AppPage(it, shelf.icons[it.id], NoAsks, {}, {}, {}, dark = name == "Gallery") } } }
        for ((next, file) in listOf("APK Installer" to "page-installed-light", "Gallery" to "page-update-dark", "Browser" to "page-new-light")) {
            name = next
            picture(file)
        }
    }

    @Test fun setupStepsAreWhatWasApproved() {
        var step by mutableStateOf(1)
        var plan by mutableStateOf(UpdatePlan.AfterThreeDays)
        var wifi by mutableStateOf(true)
        rule.setContent { StoreTheme(false) { Setup(step, plan, wifi, { step = it }, { plan = it }, { wifi = it }, { asked += "allow" }, { asked += "finish" }) } }
        picture("setup-1")
        rule.onNodeWithText("Set up the store").performScrollTo().performClick()
        picture("setup-2")
        rule.onNodeWithText("Open Android settings").performScrollTo().performClick()
        rule.onNodeWithText("Do this later").performScrollTo().performClick()
        picture("setup-3")
        rule.onNodeWithText("Only when I say so").performScrollTo().performClick()
        rule.onNodeWithText("Only on Wi-Fi").performScrollTo().performClick()
        rule.onNodeWithText("Open the store").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(UpdatePlan.WhenISaySo, plan)
            assertEquals(false, wifi)
            assertEquals(listOf("allow", "finish"), asked)
        }
    }

    @Test fun findsOpensAndExplainsAnApp() {
        rule.setContent { StoreTheme(false) { StoreApp(shelf(), android, {}) } }
        rule.onNodeWithContentDescription("Search apps").performTextInput("installer")
        rule.onNodeWithContentDescription("Open APK Installer").performClick()
        rule.onNodeWithText("APK Installer").performClick()
        rule.onNodeWithText("Passport").assertIsDisplayed()
        rule.onNodeWithText("The key matches: 6402 c6d7 … 3ae3 272f").performClick()
        rule.onNodeWithText("Android checked the copy on this phone", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("More").performScrollTo().performClick()
        rule.onNodeWithText("See the code").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Passport").assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf("open com.goreecloud.apkinstaller", "link https://github.com/GoreeCloud/apk-installer"), asked) }
    }

    @Test fun neverPretendsToDownload() {
        rule.setContent { StoreTheme(false) { StoreApp(shelf(), android, {}, Place.Updates) } }
        for (button in listOf("Update all", "Update Gallery")) {
            rule.onNode(hasContentDescription(button) or hasText(button)).performClick()
            rule.onNodeWithText(NO_DOWNLOADS).assertIsDisplayed()
        }
        rule.onNodeWithContentDescription("Library").performClick().assertIsSelected()
        bringUp("5 GoreeCloud apps, all properly signed")
        rule.onNodeWithContentDescription("Update Gallery").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(NO_DOWNLOADS).assertCountEquals(1)
        rule.onNodeWithContentDescription("Profile and settings").performClick()
        rule.onNodeWithText("GoreeCloud Labs").assertIsDisplayed()
        rule.runOnIdle { assertEquals(emptyList<String>(), asked) }
    }

    @Test fun theCatalogInsideTheAppIsComplete() {
        val (content, icons) = catalog
        assertEquals(18, content.apps.size)
        assertEquals("every app has its icon", content.apps.map { it.id }.toSet(), icons.keys)
        val top = content.apps.single { it.id == content.featured!!.id }.details!!
        assertEquals("what Discover says about it is true", false, "android.permission.INTERNET" in top.permissions)
        assertEquals(LocalDate.of(2026, 12, 26), top.listed)
    }

    private object NoAsks : Asks {
        override fun page(id: String) = Unit
        override fun openApp(id: String) = Unit
        override fun install(id: String?) = Unit
        override fun profile() = Unit
        override fun fromFile() = Unit
        override fun again() = Unit
        override fun discover() = Unit
        override fun report() = Unit
    }
}
