package com.goreecloud.appstore.trust

import dev.sigstore.common.json.JsonParseException
import dev.sigstore.tuf.MetaStore
import dev.sigstore.tuf.json.TufGsonSupplier.TUF_GSON
import dev.sigstore.tuf.model.Root
import dev.sigstore.tuf.model.SignedTufMeta
import dev.sigstore.tuf.model.Snapshot
import dev.sigstore.tuf.model.Targets
import dev.sigstore.tuf.model.Timestamp
import dev.sigstore.tuf.model.TufMeta
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Optional

/**
 * What this phone accepted last. It is how an older catalog is recognized.
 *
 * sigstore-tuf quietly ignores a damaged or missing record and starts over, which would let an old
 * catalog back in. This store refuses instead. Only new keys, signed by the old ones, clear it.
 */
internal class AcceptedRecord(private val folder: File) : MetaStore {
    private val complete = File(folder, "complete")

    override fun getIdentifier() = "accepted record"

    /** Reads the whole record before anything else, so damage is never mistaken for something else. */
    fun requireComplete() {
        if (!complete.exists()) return
        for ((role, type) in NEEDED) {
            if (!readMeta(role, type).isPresent) throw CatalogRefused(Refusal.DAMAGED_RECORD)
        }
    }

    fun markComplete() {
        if (!complete.exists()) write(complete, ByteArray(0))
    }

    override fun <T : SignedTufMeta<out TufMeta>> readMeta(roleName: String, tClass: Class<T>): Optional<T> {
        val file = file(roleName)
        if (!file.exists()) return Optional.empty()
        if (!file.isFile || file.length() > MAX_RECORD) throw CatalogRefused(Refusal.DAMAGED_RECORD)
        return try {
            Optional.of(TUF_GSON.get().fromJson(file.readText(), tClass) ?: throw CatalogRefused(Refusal.DAMAGED_RECORD))
        } catch (e: JsonParseException) {
            throw CatalogRefused(Refusal.DAMAGED_RECORD, e)
        }
    }

    override fun writeMeta(roleName: String, meta: SignedTufMeta<out TufMeta>) =
        write(file(roleName), TUF_GSON.get().toJson(meta).toByteArray())

    override fun clearMeta(role: String) {
        // The marker goes first. If the app is stopped here, the next check starts with the new keys.
        for (gone in listOf(complete, file(role))) {
            if (gone.exists() && !gone.delete()) throw CatalogRefused(Refusal.DAMAGED_RECORD)
        }
    }

    private fun file(role: String): File {
        require(role in NEEDED) { "unknown record" }
        return File(folder, "$role.json")
    }

    /** Writes a whole new file and then swaps it in, so a power cut never leaves half a record. */
    private fun write(target: File, bytes: ByteArray) {
        val fresh = File(folder, target.name + ".new")
        FileOutputStream(fresh).use {
            it.write(bytes)
            it.fd.sync()
        }
        if (!fresh.renameTo(target)) throw IOException("could not keep the record")
    }

    private companion object {
        val NEEDED: Map<String, Class<out SignedTufMeta<out TufMeta>>> = mapOf(
            "root" to Root::class.java,
            "timestamp" to Timestamp::class.java,
            "snapshot" to Snapshot::class.java,
            "targets" to Targets::class.java,
        )
        const val MAX_RECORD = 5_000_000L
    }
}
