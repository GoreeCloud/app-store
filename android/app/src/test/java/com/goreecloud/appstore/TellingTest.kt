package com.goreecloud.appstore

import com.goreecloud.appstore.install.Refused
import com.goreecloud.appstore.install.Room
import com.goreecloud.appstore.install.Step
import com.goreecloud.appstore.install.Stop
import com.goreecloud.appstore.trust.AppDetails
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TellingTest {
    private val about = AppDetails("Shows pictures", "0.3.0", 9, 4_800_000, "a".repeat(64), "b".repeat(64), false, "MIT", "https://github.com/GoreeCloud/gallery", LocalDate.of(2027, 1, 1), emptyList(), "c".repeat(64))
    private val app = ShelfApp("gallery", "Gallery", about, null, Standing.NotHere)
    private val tight = Room(22_000_000, 60_000_000)

    @Test fun everyStopHasItsOwnWordsAndAWayOn() {
        val said = Stop.entries.map { it to tell(app, Step.StoreStopped(it), tight)!! }
        assertEquals("two stops look the same", said.size, said.map { it.second.title }.toSet().size)
        for ((why, page) in said) {
            assertTrue("$why has no button", page.main != null)
            assertTrue("$why: ${page.title}", page.title.length <= 34)
        }
        // What the store refuses by itself can be reported. What is normal on a phone can't.
        assertEquals(setOf(Stop.CHANGED, Stop.NOT_AS_LISTED, Stop.MORE_PERMISSIONS, Stop.MISSING), said.filter { it.second.other?.second == Act.Report }.map { it.first }.toSet())
    }

    @Test fun androidsReasonsAreNamedAndNeverCalledTheStores() {
        val said = (Refused.entries - Refused.NO_ROOM).map { tell(app, Step.AndroidRefused(it, "Status 1"), tight)!! }
        assertEquals(said.size, said.map { it.line }.toSet().size)
        for (page in said) assertEquals("Android didn’t install it" to "Status 1", page.title to page.code)
    }

    @Test fun spaceIsSaidInNumbersThatAreTrueNow() {
        for (step in listOf(Step.StoreStopped(Stop.NO_ROOM), Step.AndroidRefused(Refused.NO_ROOM, "Status 6"))) {
            assertEquals("Gallery needs 60 MB while it installs, and 22 MB is free. Nothing on your phone changed.", tell(app, step, tight)!!.line)
            val later = tell(app, step, Room(90_000_000, 60_000_000))!!
            assertEquals("Try again" to Act.Again, later.main)
            assertNull(later.room)
        }
    }

    @Test fun theWayIsToldStepByStep() {
        val getting = tell(app, Step.Getting(3_100_000, 4_800_000), tight)!!
        assertEquals("3.1 of 4.8 MB", getting.stages.single { it.mark == Mark3.Now }.line)
        assertEquals(0.646f, getting.fill!!, 0.001f)
        assertEquals("31 of 48 MB", partText(31_000_000, 48_000_000))
        assertNull("the person said no, so there is nothing to tell", tell(app, Step.Canceled, tight))
        assertNull("Android has it now", tell(app, Step.Installing, tight)!!.other)
        // The store never says that it looked when it couldn't.
        assertNotEquals(BagLook.Done, tell(app, Step.InstalledUnseen, tight)!!.look)
        assertTrue("couldn’t look" in tell(app, Step.InstalledUnseen, tight)!!.line)
    }

    @Test fun listsShowOnlyWhatCanBeMeasured() {
        assertEquals("Getting 0.3.0", stepLine(app, Step.Getting(1, 2)))
        assertEquals(0.5f, stepPart(Step.Getting(1, 2))!!, 0f)
        assertEquals("never 100 before all of it is here", 99L, percentOf(Step.Getting(999_999, 1_000_000)))
        assertNull(stepPart(Step.StoreStopped(Stop.CHANGED)))
    }

    @Test fun theBagIsItselfAgainAfterTheLanding() {
        for (time in listOf(0f, 0.3f, 0.6f, 1f)) assertEquals(0f, landing(time), 0.0001f)
        assertTrue(landing(0.8f) > 0.9f)
    }
}
