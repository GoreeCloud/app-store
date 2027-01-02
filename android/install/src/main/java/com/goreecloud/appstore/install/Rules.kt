package com.goreecloud.appstore.install

import com.goreecloud.appstore.trust.AppDetails
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Why the store stopped by itself. Android was not asked to install anything. */
enum class Stop {
    /** The person hasn't allowed the store to install apps, in Android's own settings. */
    NOT_ALLOWED,
    /** The app on this phone is signed with another key than the signed list names. */
    OTHER_KEY_HERE,
    /** The app on this phone is newer than the one in the list. */
    NEWER_HERE,
    /** This version is already here. */
    SAME_HERE,
    /** This Android version is too old for the app. */
    NEEDS_NEWER_ANDROID,
    NO_ROOM,
    /** The source didn't answer, or stopped in the middle. */
    UNREACHABLE,
    /** The source doesn't have the file. */
    MISSING,
    /** The file isn't the one in the signed list. */
    CHANGED,
    /** The file is the listed one, but what is inside doesn't match what the list says about it. */
    NOT_AS_LISTED,
    /** The file asks for more than its passport shows. */
    MORE_PERMISSIONS,
    /** The phone couldn't store or read the file. */
    PHONE_ERROR,
}

class Stopped(val why: Stop, cause: Throwable? = null) : Exception(why.name, cause)

/** An app on this phone, as far as an update is concerned. */
data class Here(val code: Long, val signers: Set<String>)

/** What Android reads in a downloaded file. */
data class FileFacts(
    val id: String, val code: Long, val signers: Set<String>, val permissions: Set<String>, val oldestAndroid: Int,
    // Permissions actually declared by this APK with plain signature protection, not names inferred from requests.
    val ownSignaturePermissions: Set<String> = emptySet(),
)

/** A reason not to begin, or null. It is asked before the download and again before Android gets the file. */
fun reasonNotToBegin(about: AppDetails, here: Here?): Stop? = when {
    here == null -> null
    here.signers != setOf(about.signer) -> Stop.OTHER_KEY_HERE
    here.code > about.code -> Stop.NEWER_HERE
    here.code == about.code -> Stop.SAME_HERE
    else -> null
}

/**
 * Compares what is inside a file with what the signed list says about it. Null when everything matches.
 */
fun reasonToRefuse(id: String, about: AppDetails, file: FileFacts, android: Int): Stop? = when {
    file.id != id || file.code != about.code || file.signers != setOf(about.signer) -> Stop.NOT_AS_LISTED
    // Older signed lists omitted the app's own permissions. Accept only actual signature-only declarations
    // from this APK in its namespace. A prefix alone cannot establish who declared a permission.
    (file.permissions - about.permissions.toSet() - addedByAndroid(about.permissions) -
        file.ownSignaturePermissions.filter { it.startsWith("$id.") }.toSet()).isNotEmpty() -> Stop.MORE_PERMISSIONS
    file.oldestAndroid > android -> Stop.NEEDS_NEWER_ANDROID
    else -> null
}

private const val ANDROIDS = "android.permission."

/**
 * Permissions that Android adds by itself to what an app asks for. Android adds more to apps made for versions
 * before 13. This list leaves those out on purpose, so such an app is refused instead of waved through.
 */
fun addedByAndroid(listed: List<String>): Set<String> = buildSet {
    if (ANDROIDS + "READ_MEDIA_IMAGES" in listed || ANDROIDS + "READ_MEDIA_VIDEO" in listed) add(ANDROIDS + "READ_MEDIA_VISUAL_USER_SELECTED")
    if (ANDROIDS + "WRITE_EXTERNAL_STORAGE" in listed) add(ANDROIDS + "READ_EXTERNAL_STORAGE")
}

/**
 * Copies exactly [size] bytes and nothing more, and only accepts them when they are the listed file.
 * What was written before a refusal is not the app, so the caller deletes it.
 */
fun copyListed(from: InputStream, to: OutputStream, size: Long, sha256: String, onPart: (Long) -> Unit = {}) {
    val digest = MessageDigest.getInstance("SHA-256")
    val part = ByteArray(65_536)
    var done = 0L
    while (true) {
        // One byte more than listed is enough to know that it's another file.
        val count = try {
            from.read(part, 0, minOf(part.size.toLong(), size + 1 - done).toInt())
        } catch (e: IOException) {
            throw Stopped(Stop.UNREACHABLE, e)
        }
        if (count < 0) break
        done += count
        if (done > size) throw Stopped(Stop.CHANGED)
        digest.update(part, 0, count)
        to.write(part, 0, count)
        onPart(done)
    }
    // A download that ends early looks the same as a shorter file. Trying again is right for both.
    if (done < size) throw Stopped(Stop.UNREACHABLE)
    if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw Stopped(Stop.CHANGED)
}

/** Why Android didn't install the app. Nothing on the phone changed. */
enum class Refused {
    OTHER_KEY, NEWER_HERE, NO_ROOM,
    /** Android, Play Protect or the person who manages the phone said no. */
    BLOCKED,
    CLASH, WRONG_PHONE, DAMAGED, TOO_SLOW,
    /** Android said that it worked, but the app on the phone isn't the listed one. */
    NOT_CONFIRMED,
    UNKNOWN,
}

private val REASON = Regex("INSTALL_(?:PARSE_)?FAILED_[A-Z_]+")

/** Android's own name for the reason, for a bug report. Nothing else from its text is kept. */
fun androidReason(detail: String?): String? = detail?.take(2000)?.let { REASON.find(it)?.value }

/** From APK Installer's InstallDoctor.kt. [status] uses the fixed PackageInstaller.STATUS_ numbers. */
fun whyAndroidRefused(status: Int, detail: String?): Refused = when (androidReason(detail)) {
    "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "INSTALL_FAILED_SHARED_USER_INCOMPATIBLE" -> Refused.OTHER_KEY
    "INSTALL_FAILED_VERSION_DOWNGRADE" -> Refused.NEWER_HERE
    "INSTALL_FAILED_INSUFFICIENT_STORAGE" -> Refused.NO_ROOM
    "INSTALL_FAILED_VERIFICATION_FAILURE", "INSTALL_FAILED_VERIFICATION_TIMEOUT", "INSTALL_FAILED_USER_RESTRICTED" -> Refused.BLOCKED
    "INSTALL_FAILED_CONFLICTING_PROVIDER", "INSTALL_FAILED_DUPLICATE_PERMISSION" -> Refused.CLASH
    "INSTALL_FAILED_NO_MATCHING_ABIS", "INSTALL_FAILED_CPU_ABI_INCOMPATIBLE", "INSTALL_FAILED_OLDER_SDK",
    "INSTALL_FAILED_DEPRECATED_SDK_VERSION", "INSTALL_FAILED_MISSING_SPLIT" -> Refused.WRONG_PHONE
    "INSTALL_PARSE_FAILED_NO_CERTIFICATES", "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES", "INSTALL_FAILED_INVALID_APK",
    "INSTALL_PARSE_FAILED_NOT_APK", "INSTALL_PARSE_FAILED_BAD_MANIFEST" -> Refused.DAMAGED
    else -> when (status) {
        2 -> Refused.BLOCKED
        4 -> Refused.DAMAGED
        5 -> Refused.CLASH
        6 -> Refused.NO_ROOM
        7 -> Refused.WRONG_PHONE
        8 -> Refused.TOO_SLOW
        else -> Refused.UNKNOWN
    }
}
