package com.goreecloud.appstore.trust

import dev.sigstore.common.json.JsonParseException
import dev.sigstore.tuf.DuplicateKeyIdsException
import dev.sigstore.tuf.Fetcher
import dev.sigstore.tuf.FileExceedsMaxLengthException
import dev.sigstore.tuf.InvalidHashesException
import dev.sigstore.tuf.MetaFetcher
import dev.sigstore.tuf.RoleExpiredException
import dev.sigstore.tuf.RollbackVersionException
import dev.sigstore.tuf.RootProvider
import dev.sigstore.tuf.SignatureVerificationException
import dev.sigstore.tuf.SnapshotTargetMissingException
import dev.sigstore.tuf.SnapshotTargetVersionException
import dev.sigstore.tuf.SnapshotVersionMismatchException
import dev.sigstore.tuf.TargetMetadataMissingException
import dev.sigstore.tuf.TargetStore
import dev.sigstore.tuf.TrustedMetaStore
import dev.sigstore.tuf.TufException
import dev.sigstore.tuf.Updater
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import java.time.Clock

/** Where the catalog's files come from: a server, a folder or a test. */
fun interface CatalogSource {
    /**
     * Returns the file, or null when the source doesn't have it.
     * It should stop reading after [limit] bytes. A longer answer is refused.
     */
    @Throws(IOException::class)
    fun read(name: String, limit: Int): ByteArray?
}

/** Why a catalog was not accepted. Each one needs different words on screen. */
enum class Refusal {
    /** Not signed by the keys this app trusts. */
    NOT_SIGNED,
    /** The signature is fine, but the catalog is past its last day. */
    OUT_OF_DATE,
    /** Older than a catalog this phone has already accepted. */
    OLDER,
    /** A file doesn't match what the signed list says. */
    CHANGED,
    /** The source is missing a file that it needs. */
    INCOMPLETE,
    /** Too big, or not in a form this app understands. */
    UNREADABLE,
    /** This phone's own record of the last catalog is damaged or partly gone. */
    DAMAGED_RECORD,
    /** Another check is running. */
    BUSY,
    /** The source didn't answer. */
    UNREACHABLE,
}

class CatalogRefused(val refusal: Refusal, cause: Throwable? = null) :
    Exception(refusal.name, cause)

/**
 * Accepts a catalog only when it is signed by the right keys, up to date, unchanged and not older
 * than the last one. The rules are those of The Update Framework, applied by sigstore-tuf.
 *
 * @param folder a folder that only this app can use. It keeps what was accepted last.
 * @param root the list of trusted keys. It comes inside the signed app, never from the source.
 */
class CatalogTrust(
    private val folder: File,
    private val root: String,
    private val source: CatalogSource,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Checks everything again and returns the apps. Nothing from a refused catalog is returned. */
    @Throws(CatalogRefused::class)
    fun refresh(): List<CatalogApp> = locked {
        val record = AcceptedRecord(folder)
        val trusted = TrustedMetaStore.newTrustedMetaStore(record)
        val target = OneTarget()
        val reader = LimitedFetcher(source)
        val updater = Updater.builder()
            .setClock(clock)
            .setVerifiers(::phoneVerifier)
            .setTrustedRootPath(RootProvider.fromString(root))
            .setTrustedMetaStore(trusted)
            .setMetaFetcher(MetaFetcher.newFetcher(reader))
            .setTargetFetcher(reader)
            .setTargetStore(target)
            .build()
        try {
            record.requireComplete()
            updater.updateMeta()
            record.markComplete()
            val listed = trusted.targets.signedMeta.targets[CATALOG]
                ?: throw CatalogRefused(Refusal.INCOMPLETE)
            if (listed.length > MAX_CATALOG) throw CatalogRefused(Refusal.UNREADABLE)
            updater.downloadTarget(CATALOG)
            val bytes = target.bytes ?: throw CatalogRefused(Refusal.INCOMPLETE)
            if (bytes.size != listed.length) throw CatalogRefused(Refusal.CHANGED)
            parseCatalog(bytes)
        } catch (e: CatalogRefused) {
            throw e
        } catch (e: Exception) {
            throw CatalogRefused(refusalFor(e), e)
        } catch (e: LinkageError) {
            // The library called something this Android version does not have. Refuse, never crash.
            throw CatalogRefused(Refusal.UNREADABLE, e)
        }
    }

    private fun <T> locked(work: () -> T): T {
        if (!folder.isDirectory && !folder.mkdirs()) throw CatalogRefused(Refusal.DAMAGED_RECORD)
        RandomAccessFile(File(folder, "lock"), "rw").use { file ->
            val lock = try {
                file.channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            } ?: throw CatalogRefused(Refusal.BUSY)
            return lock.use { work() }
        }
    }

    companion object {
        const val CATALOG = "catalog.json"
        const val MAX_CATALOG = 1_048_576
    }
}

internal fun refusalFor(e: Exception): Refusal = when (e) {
    is SignatureVerificationException, is DuplicateKeyIdsException -> Refusal.NOT_SIGNED
    is RoleExpiredException -> Refusal.OUT_OF_DATE
    is RollbackVersionException, is SnapshotTargetVersionException -> Refusal.OLDER
    is InvalidHashesException, is SnapshotVersionMismatchException -> Refusal.CHANGED
    is dev.sigstore.tuf.FileNotFoundException, is TargetMetadataMissingException,
    is SnapshotTargetMissingException -> Refusal.INCOMPLETE
    is FileExceedsMaxLengthException, is JsonParseException -> Refusal.UNREADABLE
    is IOException -> Refusal.UNREACHABLE
    // Anything the library or a hostile file can still cause ends in a refusal, never in a crash.
    is TufException -> Refusal.UNREADABLE
    else -> Refusal.UNREADABLE
}

/** Only plain names reach the source, and nothing longer than asked for gets through. */
private class LimitedFetcher(private val source: CatalogSource) : Fetcher {
    override fun getSource() = "catalog source"

    override fun fetchResource(filename: String, maxLength: Int): ByteArray? {
        if (!NAME.matches(filename)) throw CatalogRefused(Refusal.UNREADABLE)
        val limit = maxLength.coerceIn(0, CatalogTrust.MAX_CATALOG)
        val bytes = source.read(filename, limit) ?: return null
        if (bytes.size > limit) throw FileExceedsMaxLengthException(filename, limit)
        return bytes
    }

    private companion object {
        val NAME = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,200}\\.json")
    }
}

/** Keeps the catalog in memory. It is written nowhere before it has been checked. */
private class OneTarget : TargetStore {
    var bytes: ByteArray? = null
        private set

    override fun getIdentifier() = "memory"
    override fun hasTarget(targetName: String) = false
    override fun readTarget(targetName: String): ByteArray = bytes ?: throw IOException("nothing kept")
    override fun getTargetInputSteam(targetName: String): InputStream = ByteArrayInputStream(readTarget(targetName))
    override fun writeTarget(targetName: String, targetContents: ByteArray) {
        bytes = targetContents
    }
}
