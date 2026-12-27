package com.goreecloud.appstore.trust

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.Security
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runs twice: on the computer that builds the app, and on Android itself. */
class CatalogTrustTest {
    @get:Rule val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "record") }
    private val root = text("trusted-root.json")

    private fun resource(path: String): ByteArray? =
        javaClass.classLoader!!.getResourceAsStream("catalogs/$path")?.use { from ->
            ByteArrayOutputStream().also { from.copyTo(it) }.toByteArray()
        }

    private fun text(path: String) = String(checkNotNull(resource(path)) { "make the test catalogs first" })

    private fun trust(catalog: String, clock: Clock = Clock.systemUTC(), root: String = this.root) =
        CatalogTrust(folder, root, { name, _ -> resource("$catalog/$name") }, clock)

    private fun names(catalog: String) = trust(catalog).refresh().apps.map { it.name }

    private fun refusal(catalog: String, clock: Clock = Clock.systemUTC(), root: String = this.root) =
        refusal { trust(catalog, clock, root).refresh() }

    private fun refusal(work: () -> Unit): Refusal =
        assertThrows(CatalogRefused::class.java) { work() }.refusal

    @Test fun acceptsASignedCatalog() {
        assertEquals(Catalog(listOf(CatalogApp("example.app", "Example", "android"))), trust("first").refresh())
        assertEquals("a second check gives the same answer", listOf("Example"), names("first"))
    }

    @Test fun refusesAnythingChangedAfterSigning() {
        assertEquals(Refusal.CHANGED, refusal("changed-catalog"))
        folder.deleteRecursively()
        assertEquals(Refusal.CHANGED, refusal("changed-list"))
        folder.deleteRecursively()
        assertEquals(Refusal.NOT_SIGNED, refusal("changed-timestamp"))
    }

    @Test fun refusesOtherPeoplesKeys() {
        assertEquals(Refusal.NOT_SIGNED, refusal("stranger"))
        assertEquals("keys can't vouch for themselves", Refusal.NOT_SIGNED, refusal("stranger-keys"))
        assertEquals("a refusal doesn't get in the way of the real one", listOf("Example"), names("first"))
        assertEquals(Refusal.NOT_SIGNED, refusal("stranger-keys"))
        assertEquals(listOf("Newer", "Newer"), names("newer"))
    }

    @Test fun refusesAnOlderCatalog() {
        assertEquals(listOf("Newer", "Newer"), names("newer"))
        assertEquals(Refusal.OLDER, refusal("first"))
        assertEquals(listOf("Newer", "Newer"), names("newer"))
    }

    @Test fun refusesACatalogPastItsLastDay() {
        assertEquals(Refusal.OUT_OF_DATE, refusal("expired"))
        assertEquals(listOf("Newer", "Newer"), names("newer"))
        val later = Clock.offset(Clock.systemUTC(), Duration.ofDays(31))
        assertEquals("an accepted one runs out too", Refusal.OUT_OF_DATE, refusal("newer", later))
    }

    @Test fun refusesWhatIsMissingOrTooBig() {
        assertEquals(Refusal.INCOMPLETE, refusal("no-timestamp"))
        assertEquals(Refusal.INCOMPLETE, refusal("no-catalog"))
        folder.deleteRecursively()
        assertEquals(Refusal.INCOMPLETE, refusal("not-listed"))
        folder.deleteRecursively()
        assertEquals(Refusal.UNREADABLE, refusal("huge-timestamp"))
        assertEquals(Refusal.UNREADABLE, refusal("nonsense-timestamp"))
    }

    @Test fun refusesASignedCatalogThatBreaksTheRules() {
        val bad = listOf(
            "two-alike", "extra-field", "platform", "id", "hidden-name", "schema", "schema-true",
            "repeated-key", "loose-json", "trailing", "bytes", "too-many", "featured-unknown",
        ) + listOf(
            "missing", "extra", "platform", "summary", "code", "code-text", "size", "hash", "signer", "test-key",
            "source", "day", "day-form", "permission", "permission-twice", "notes",
        ).map { "details-$it" }
        for (name in bad) {
            folder.deleteRecursively()
            assertEquals(name, Refusal.UNREADABLE, refusal("bad-$name"))
        }
    }

    @Test fun readsWhatASignedCatalogSaysAboutAnApp() {
        val catalog = trust("details").refresh()
        assertEquals(Featured("example.app", "A title", "And a line"), catalog.featured)
        val hash = "0123456789abcdef".repeat(4)
        assertEquals(
            AppDetails(
                "Does one thing", "1.2.0", 7, 1_500_000, hash, hash, true, "MIT", "https://github.com/GoreeCloud/example",
                LocalDate.of(2026, 12, 26), listOf("android.permission.INTERNET"), hash, "Fewer steps.",
            ),
            catalog.apps.single().details,
        )
    }

    @Test fun returnsASignedFileOnlyWhenItIsExactlyThatOne() {
        val hash = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        fun read(answer: ByteArray?, limit: Int = 10) =
            CatalogSource { name, _ -> answer.also { assertEquals("$hash.png", name) } }.signedFile(hash, "png", limit)
        assertEquals("hello", String(read("hello".toByteArray())))
        for (bad in listOf("Hello".toByteArray(), ByteArray(0), null)) assertThrows(FileRefused::class.java) { read(bad) }
        assertThrows("too long", FileRefused::class.java) { read("hello".toByteArray(), 4) }
        assertThrows(IllegalArgumentException::class.java) { CatalogSource { _, _ -> null }.signedFile("../$hash", "png", 9) }
    }

    @Test fun followsNewKeysThatTheOldOnesVouchFor() {
        assertEquals(listOf("Example"), names("first"))
        assertEquals(listOf("New timestamp key"), names("new-timestamp-key"))
        assertEquals(listOf("New root key"), names("new-root-key"))
        assertEquals("the old key no longer counts", Refusal.NOT_SIGNED, refusal("newer"))
    }

    @Test fun catchesUpFromTheKeysInTheApp() {
        assertEquals(listOf("New root key"), names("new-root-key"))
    }

    @Test fun refusesADamagedRecordInsteadOfStartingOver() {
        for (part in listOf("root", "timestamp", "snapshot", "targets")) {
            folder.deleteRecursively()
            assertEquals(listOf("Newer", "Newer"), names("newer"))
            File(folder, "$part.json").writeText("{")
            assertEquals("damaged $part", Refusal.DAMAGED_RECORD, refusal("newer"))
            assertEquals("old one after damaged $part", Refusal.DAMAGED_RECORD, refusal("first"))
            assertTrue(File(folder, "$part.json").delete())
            assertEquals("missing $part", Refusal.DAMAGED_RECORD, refusal("first"))
        }
    }

    @Test fun refusesAKindOfKeyThatThePhoneDoesNotCheck() {
        assertEquals(Refusal.NOT_SIGNED, refusal("ed25519", root = text("ed25519-root.json")))
    }

    @Test fun tellsWhenTheSourceDoesNotAnswer() {
        val offline = CatalogTrust(folder, root, { _, _ -> throw IOException("offline") })
        assertEquals(Refusal.UNREACHABLE, refusal { offline.refresh() })
    }

    @Test fun refusesAnAnswerLongerThanAskedFor() {
        val pushy = CatalogTrust(folder, root, { _, limit -> ByteArray(limit + 1) })
        assertEquals(Refusal.UNREADABLE, refusal { pushy.refresh() })
    }

    @Test fun runsOneCheckAtATime() {
        assertTrue(folder.mkdirs())
        RandomAccessFile(File(folder, "lock"), "rw").use { file ->
            file.channel.lock().use { assertEquals(Refusal.BUSY, refusal("first")) }
        }
        assertEquals(listOf("Example"), names("first"))
    }

    @Test fun leavesTheSystemsCryptographyAlone() {
        val before = Security.getProviders().map { it.name }
        assertEquals(listOf("Example"), names("first"))
        assertEquals(before, Security.getProviders().map { it.name })
    }
}
