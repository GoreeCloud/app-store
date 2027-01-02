package com.goreecloud.appstore.install

import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.goreecloud.appstore.trust.AppDetails
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.util.regex.Pattern
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runners.MethodSorters

/**
 * Installs made-up apps through Android's real question, on an emulator that is thrown away.
 * It stops at once on a real phone, because it installs and removes apps.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class InstallerTest {
    @get:org.junit.Rule val name = TestName()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val screen = UiDevice.getInstance(instrumentation)
    private val installer = Installer.of(context)
    private val made = JSONObject(asset("apps.json").decodeToString())
    private val sample = "com.goreecloud.appstore.sample"
    private val unseen = "$sample.unseen"
    private var opened = 0

    private fun asset(name: String) = instrumentation.context.assets.open(name).use { it.readBytes() }
    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).bufferedReader().use { it.readText() }.trim()

    /** What a signed list would say about a made-up app. */
    private fun listed(name: String) = made.getJSONObject(name).let { one ->
        AppDetails("Made up", "1.0", one.getLong("code"), one.getLong("size"), one.getString("sha256"), one.getString("signer"), false, "MIT",
            "https://github.com/GoreeCloud/app-store", LocalDate.of(2027, 1, 1), one.getJSONArray("permissions").let { all -> List(all.length()) { all.getString(it) } }, one.getString("sha256"))
    }

    private fun gives(name: String, change: (ByteArray) -> ByteArray = { it }) = AppFiles { _ ->
        opened++
        change(asset("$name.apk")).inputStream()
    }

    private fun await(what: String, id: String = sample, seconds: Int = 90, right: (Step?) -> Boolean): Step {
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        while (SystemClock.elapsedRealtime() < end) {
            installer.steps.value[id]?.let { if (right(it)) return it }
            SystemClock.sleep(50)
        }
        throw AssertionError("waited for $what, but it was ${installer.steps.value[id]}")
    }

    private fun end(id: String = sample) = await("an end", id) { it!!.isOver }
    private fun askAndEnd(name: String, about: AppDetails = listed(name), files: AppFiles = gives(name)): Step {
        assertTrue(installer.install(sample, about, files))
        return end()
    }

    /** Shows Android's own question and taps one of its two buttons. */
    private fun answer(yes: Boolean, id: String = sample) {
        val asks = await("Android's question", id) { it is Step.AndroidAsks || it!!.isOver } as Step.AndroidAsks
        context.startActivity(asks.question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        installer.asked(id)
        assertTrue((installer.steps.value[id] as Step.AndroidAsks).shown)
        val button = By.res("android", if (yes) "button1" else "button2").pkg(Pattern.compile(".*packageinstaller"))
        val found = screen.wait(Until.findObject(button.enabled(true)), 60_000)
        if (found == null) throw AssertionError("Android's question never came. In front: ${screen.currentPackageName}")
        found.click()
    }

    private fun put(name: String) {
        assertTrue(installer.install(sample, listed(name), gives(name)))
        answer(yes = true)
        assertEquals(Step.Installed, end())
    }

    private fun nothingHappened() {
        assertEquals("Android was given nothing", emptyList<Int>(), context.packageManager.packageInstaller.mySessions.map { it.sessionId })
        assertFalse("nothing is left behind", java.io.File(context.noBackupFilesDir, "downloads/app.apk").exists())
    }

    @Before fun begin() {
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "only for an emulator" }
        shell("settings put global hide_error_dialogs 1")
        // Android closes an app when this permission is taken back, and a test with it. So the test without it runs first.
        if (name.methodName != "aWaitsForThePermissionInAndroidsSettings") shell("appops set ${context.packageName} REQUEST_INSTALL_PACKAGES allow")
        clear()
    }

    @After fun clear() {
        for (id in listOf(sample, unseen)) {
            installer.cancel(id)
            SystemClock.sleep(300)
            installer.seen(id)
            shell("pm uninstall $id")
        }
        screen.pressHome()
    }

    @Test fun installsAndThenUpdatesWithItsDataKept() {
        put("first")
        assertEquals(Here(1, setOf(listed("first").signer)), readHere(context, sample))
        shell("run-as $sample mkdir -p files")
        shell("run-as $sample touch files/kept-by-the-update")
        assertEquals("the test itself works", "files/kept-by-the-update", shell("run-as $sample ls files/kept-by-the-update"))
        put("second")
        assertEquals(2L, readHere(context, sample)!!.code)
        assertEquals("files/kept-by-the-update", shell("run-as $sample ls files/kept-by-the-update"))
        nothingHappened()
    }

    @Test fun sayingNoToAndroidChangesNothing() {
        put("first")
        installer.seen(sample)
        assertTrue(installer.install(sample, listed("second"), gives("second")))
        answer(yes = false)
        assertEquals(Step.Canceled, end())
        assertEquals(1L, readHere(context, sample)!!.code)
        nothingHappened()
    }

    @Test fun sayingNoToTheStoreTakesTheQuestionBack() {
        assertTrue(installer.install(sample, listed("first"), gives("first")))
        await("Android's question") { it is Step.AndroidAsks }
        assertFalse("the same app can't start twice", installer.install(sample, listed("first"), gives("first")))
        assertEquals(1, context.packageManager.packageInstaller.mySessions.size)
        installer.cancel(sample)
        assertEquals(Step.Canceled, end())
        assertNull(readHere(context, sample))
        nothingHappened()
    }

    @Test fun refusesEveryFileThatIsNotTheListedOne() {
        val middle = { data: ByteArray -> data.clone().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() } }
        assertEquals(Step.StoreStopped(Stop.CHANGED), askAndEnd("first", files = gives("first", middle)))
        nothingHappened()
        assertEquals(Step.StoreStopped(Stop.CHANGED), askAndEnd("first", files = gives("first") { it + 0 }))
        assertEquals(Step.StoreStopped(Stop.CHANGED), askAndEnd("first", files = gives("second") { it.copyOf(listed("first").size.toInt()) }))
        assertEquals(Step.StoreStopped(Stop.UNREACHABLE), askAndEnd("first", files = gives("first") { it.copyOf(it.size - 100) }))
        assertEquals(Step.StoreStopped(Stop.MISSING), askAndEnd("first", files = { null }))
        assertEquals(Step.StoreStopped(Stop.UNREACHABLE), askAndEnd("first", files = { throw IOException("no network") }))
        nothingHappened()
        assertNull(readHere(context, sample))
    }

    /** The bytes are right each time. What is inside is not what the list says. */
    @Test fun refusesAFileThatIsNotWhatTheListSaysAboutIt() {
        val maker = listed("second")
        assertEquals("another maker", Step.StoreStopped(Stop.NOT_AS_LISTED), askAndEnd("second-by-a-stranger", listed("second-by-a-stranger").copy(signer = maker.signer)))
        assertEquals("another app", Step.StoreStopped(Stop.NOT_AS_LISTED), askAndEnd("another-app"))
        assertEquals("another version", Step.StoreStopped(Stop.NOT_AS_LISTED), askAndEnd("second", maker.copy(code = 5)))
        assertEquals("more than its passport", Step.StoreStopped(Stop.MORE_PERMISSIONS), askAndEnd("second", maker.copy(permissions = emptyList())))
        for (label in listOf("same-prefix-undeclared", "same-prefix-normal")) {
            // The signed bytes and signer are correct, but a bad/older passport omitted this request.
            assertEquals(label, Step.StoreStopped(Stop.MORE_PERMISSIONS), askAndEnd(label, listed(label).copy(permissions = emptyList())))
        }
        val later = askAndEnd("for-a-later-android")
        // Some Android versions can't read such a file at all. Both answers keep it off the phone.
        assertTrue("$later", later in setOf(Step.StoreStopped(Stop.NEEDS_NEWER_ANDROID), Step.StoreStopped(Stop.NOT_AS_LISTED)))
        nothingHappened()
        assertNull(readHere(context, sample))
    }

    @Test fun neverGetsAnUpdateThatCouldNotWork() {
        put("first")
        opened = 0
        assertEquals("a stranger's app of the same name", Step.StoreStopped(Stop.OTHER_KEY_HERE), askAndEnd("second-by-a-stranger"))
        assertEquals("already here", Step.StoreStopped(Stop.SAME_HERE), askAndEnd("first"))
        assertEquals("older", Step.StoreStopped(Stop.NEWER_HERE), askAndEnd("first", listed("first").copy(code = 0)))
        assertEquals("nothing was downloaded for it", 0, opened)
        assertEquals(1L, readHere(context, sample)!!.code)
    }

    /** Android hides an app without an icon. The store then says what it knows, and Android still keeps strangers out. */
    @Test fun saysWhenItCannotSeeAnAppAndAndroidRefusesAStranger() {
        assertTrue(installer.install(unseen, listed("unseen"), gives("unseen")))
        answer(yes = true, unseen)
        assertEquals(Step.InstalledUnseen, end(unseen))
        assertTrue(installer.install(unseen, listed("unseen-by-a-stranger"), gives("unseen-by-a-stranger")))
        if (await("Android's question or its refusal", unseen) { it is Step.AndroidAsks || it!!.isOver } is Step.AndroidAsks) answer(yes = true, unseen)
        val end = end(unseen)
        assertEquals("$end", Refused.OTHER_KEY, (end as Step.AndroidRefused).why)
        assertEquals("package:$unseen versionCode:1", shell("pm list packages --show-versioncode $unseen"))
    }

    @Test fun aWaitsForThePermissionInAndroidsSettings() {
        assertFalse("the test itself works", context.packageManager.canRequestPackageInstalls())
        assertEquals(Step.StoreStopped(Stop.NOT_ALLOWED), askAndEnd("first"))
        assertEquals(0, opened)
    }

    @Test fun believesOnlyAndroidsOwnAnswer() {
        assertTrue(installer.install(sample, listed("first"), gives("first")))
        await("Android's question") { it is Step.AndroidAsks }
        val session = context.packageManager.packageInstaller.mySessions.single().sessionId
        for (data in listOf(null, Installer.address(session, "guessed"), Installer.address(session + 1, "guessed"))) {
            context.sendBroadcast(Intent(context, InstallAnswer::class.java).setData(data)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, session).putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS))
        }
        SystemClock.sleep(2000)
        assertTrue("${installer.steps.value[sample]}", installer.steps.value[sample] is Step.AndroidAsks)
    }

    @Test fun oneAppAtATimeAndTheNextOneFollows() {
        val other = "$sample.other"
        val slow = AppFiles { _ ->
            object : InputStream() {
                private val data = asset("first.apk").inputStream()
                override fun read() = data.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int { SystemClock.sleep(200); return data.read(b, off, minOf(len, 300)) }
            }
        }
        assertTrue(installer.install(sample, listed("first"), slow))
        val part = await("a part of the download") { it is Step.Getting && it.done in 1 until it.size } as Step.Getting
        assertEquals(listed("first").size, part.size)
        // Its list is wrong on purpose, so it ends by itself when its turn comes.
        assertTrue(installer.install(other, listed("another-app").copy(code = 9), gives("another-app")))
        SystemClock.sleep(500)
        assertEquals(Step.InLine, installer.steps.value[other])
        installer.cancel(sample)
        assertEquals(Step.Canceled, end())
        assertEquals(Step.StoreStopped(Stop.NOT_AS_LISTED), end(other))
        installer.seen(other)
        assertNull(installer.steps.value[other])
        nothingHappened()
    }
}
