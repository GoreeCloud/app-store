package com.goreecloud.appstore

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Starts the app the way a person does, with nothing made up. */
@OptIn(ExperimentalTestApi::class)
class FirstStartTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun forget() {
        context.getSharedPreferences("choices", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun setsUpOnceAndShowsTheSignedCatalog() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("Look around first").performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasText("Ready for your phone"), 20_000)
            rule.onNodeWithContentDescription("Library").performClick()
            rule.onNodeWithText("No GoreeCloud apps are on this phone yet.").assertIsDisplayed()
            rule.onNodeWithContentDescription("Updates").performClick()
            rule.onNodeWithText("All up to date").assertIsDisplayed()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntilAtLeastOneExists(hasText("Ready for your phone"), 20_000)
        }
    }

    @Test fun hasTheRightNameForTheLauncher() {
        assertEquals("App Store", context.applicationInfo.loadLabel(context.packageManager).toString())
    }
}
