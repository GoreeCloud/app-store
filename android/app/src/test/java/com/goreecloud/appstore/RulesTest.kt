package com.goreecloud.appstore

import com.goreecloud.appstore.trust.AppDetails
import com.goreecloud.appstore.trust.CatalogApp
import com.goreecloud.appstore.trust.Refusal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val key = "ab".repeat(32)
    private val about = AppDetails(
        "Reads documents", "2.0", 7, 1_500_000, "cd".repeat(32), key, false, "MIT", "https://github.com/GoreeCloud/viewer",
        today, emptyList(), "ef".repeat(32),
    )

    private fun here(code: Long = 7, signers: Set<String> = setOf(key), version: String = "2.0") = Installed(version, code, signers, 0, 0, true)
    private fun app(about: AppDetails = this.about, here: Installed? = here(), name: String = "Viewer") =
        ShelfApp("viewer", name, about, here, standing(about, here, UpdatePlan.AfterThreeDays, today))

    @Test fun knowsWhereAnAppStands() {
        val plan = UpdatePlan.AfterThreeDays
        assertEquals(Standing.NotHere, standing(about, null, plan, today))
        assertEquals(Standing.UpToDate, standing(about, here(), plan, today))
        assertEquals("a newer build than the list", Standing.UpToDate, standing(about, here(8), plan, today))
        assertEquals(Standing.Waiting(3), standing(about, here(6), plan, today))
        assertEquals(Standing.Waiting(1), standing(about, here(6), plan, today.plusDays(2)))
        assertEquals(Standing.UpdateReady, standing(about, here(6), plan, today.plusDays(3)))
        assertEquals("a wrong clock can't stretch the wait", Standing.Waiting(3), standing(about, here(6), plan, today.minusYears(5)))
        for (now in listOf(UpdatePlan.RightAway, UpdatePlan.WhenISaySo)) assertEquals(Standing.UpdateReady, standing(about, here(6), now, today))
    }

    @Test fun neverOffersAnUpdateOverSomeoneElsesApp() {
        for (signers in listOf(setOf("00".repeat(32)), emptySet(), setOf(key, "00".repeat(32)))) {
            val other = app(here = here(1, signers))
            assertEquals(Standing.OtherKey, other.standing)
            assertEquals(Mark.Caution, passport(other).first().mark)
        }
    }

    @Test fun showsOnlyAndroidAppsThatAreDescribed() {
        val apps = shelve(
            listOf(CatalogApp("b", "beta", "android", about), CatalogApp("a", "Alpha", "android", about), CatalogApp("c", "Bare", "android"), CatalogApp("a", "Alpha", "linux")),
            mapOf("b" to here()), UpdatePlan.AfterThreeDays, today,
        )
        assertEquals(listOf("Alpha", "beta"), apps.map { it.name })
        assertEquals(listOf(Standing.NotHere, Standing.UpToDate), apps.map { it.standing })
    }

    @Test fun findsAppsByNameAndPurpose() {
        val apps = listOf(app(), app(name = "Gallery"))
        assertEquals(listOf("Gallery"), search(apps, " gall ").map { it.name })
        assertEquals(2, search(apps, "DOCUMENTS reads").size)
        assertEquals(2, search(apps, "  ").size)
        assertTrue(search(apps, "music").isEmpty())
    }

    @Test fun saysWhatAnAppCanDo() {
        val titles = { permissions: List<String> -> passport(app(about.copy(permissions = permissions))).map { it.title } }
        assertTrue("No internet access" in titles(emptyList()))
        assertFalse(titles(emptyList()).any { "permission" in it })
        val many = titles(listOf("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.CAMERA", "android.permission.NFC"))
        assertTrue(many.containsAll(listOf("Uses the internet", "Can install other apps", "Can use the camera", "4 permissions in all")))
        assertFalse("No internet access" in many)
        assertTrue("a permission without words of its own is still named", passport(app(about.copy(permissions = listOf("android.permission.NFC")))).any { it.more == "NFC" })
    }

    @Test fun tellsATestKeyFromAnAppsOwnKey() {
        assertEquals("Signed by GoreeCloud", passport(app()).first().title)
        assertEquals("Signed by GoreeCloud, with a test key", passport(app(about.copy(testKey = true))).first().title)
        assertEquals("nothing on this phone was compared", "Key: abab abab … abab abab", passport(app(here = null)).first().line)
    }

    @Test fun usesPlainWords() {
        assertEquals("2.0, up to date", standingLine(app()))
        assertEquals("Build 7, up to date", standingLine(app(here = here(version = "0.1.26-dev-connected-candidate"))))
        assertEquals("New version in 3 days", standingLine(app(here = here(6))))
        assertEquals("1 day", days(1))
        assertEquals("1.5 MB", sizeText(1_500_000))
        assertEquals("0.1 MB", sizeText(900))
        assertEquals("204 MB", sizeText(204_112_980))
        assertEquals("1 GoreeCloud app, properly signed", librarySummary(listOf(app())))
        assertEquals("2 GoreeCloud apps. 1 has a different key", librarySummary(listOf(app(), app(here = here(signers = emptySet())))))
        assertEquals("6402 c6d7 … 3ae3 272f", shortKey("6402c6d742628f7681ff5654611eaa6eefc1621254689b8e26794c2a3ae3272f"))
    }

    @Test fun namesDaysTheWayPeopleDo() {
        val now = Instant.parse("2026-12-26T09:00:00Z").toEpochMilli()
        fun day(time: String) = dayText(Instant.parse(time).toEpochMilli(), now, ZoneOffset.UTC)
        assertEquals("Today", day("2026-12-26T00:00:00Z"))
        assertEquals("Yesterday", day("2026-12-25T23:59:00Z"))
        assertEquals("December 5", day("2026-12-05T12:00:00Z"))
        assertEquals("July 4, 2025", day("2025-07-04T12:00:00Z"))
    }

    @Test fun takesAPagesTintFromStrongColorsOnly() {
        assertNull(hueOf(IntArray(576) { 0xFF808080.toInt() }))
        assertNull("see-through corners don't count", hueOf(IntArray(576) { 0x0000FF00 }))
        assertEquals(127.5f, hueOf(IntArray(576) { if (it % 2 == 0) 0xFF00FF00.toInt() else 0xFFFFFFFF.toInt() }))
    }

    @Test fun hasWordsForEveryRefusal() {
        val said = Refusal.entries.map { refusalWords(it) }
        assertTrue(said.all { it.first.isNotBlank() && it.second.isNotBlank() })
    }

    @Test fun theBagRestsBetweenLooks() {
        for (time in listOf(-0.1f, 0f, 0.6f, 0.9f, 1f)) assertEquals(0f, nod(time))
        assertEquals(-7f, nod(0.7f), 0.001f)
        assertEquals(5f, nod(0.8f), 0.001f)
    }
}
