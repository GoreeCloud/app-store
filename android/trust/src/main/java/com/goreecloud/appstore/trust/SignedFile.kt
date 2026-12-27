package com.goreecloud.appstore.trust

import java.io.IOException
import java.security.MessageDigest

/** A file from the source that isn't what the signed catalog promised. */
class FileRefused(message: String) : IOException(message)

/**
 * Reads a file that the signed catalog names by its SHA-256, such as an icon.
 * The answer is returned only when it is exactly that file.
 */
@Throws(IOException::class)
fun CatalogSource.signedFile(sha256: String, ending: String, limit: Int): ByteArray {
    require(Regex("[0-9a-f]{64}").matches(sha256) && Regex("[a-z]{1,5}").matches(ending) && limit > 0)
    val bytes = read("$sha256.$ending", limit) ?: throw FileRefused("missing")
    if (bytes.size > limit) throw FileRefused("too big")
    val found = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    if (found != sha256) throw FileRefused("changed")
    return bytes
}
