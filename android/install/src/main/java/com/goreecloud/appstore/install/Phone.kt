package com.goreecloud.appstore.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.pm.Signature
import java.io.File
import java.security.MessageDigest

/** Both are needed: for a file, older Android versions fill in only the older list. */
@Suppress("DEPRECATION")
private const val WITH_SIGNERS = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES

/** The app on this phone, or null. Android can hide an app, so null is not a proof that it isn't there. */
internal fun readHere(context: Context, id: String): Here? = try {
    context.packageManager.getPackageInfo(id, PackageManager.GET_SIGNING_CERTIFICATES).let { Here(it.longVersionCode, signers(it)) }
} catch (_: PackageManager.NameNotFoundException) {
    null
}

/** Lets Android read a downloaded file. Nothing in it runs. */
internal fun readFile(context: Context, file: File): FileFacts {
    val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, WITH_SIGNERS or PackageManager.GET_PERMISSIONS)
        ?: throw Stopped(Stop.NOT_AS_LISTED)
    return FileFacts(
        info.packageName, info.longVersionCode, signers(info), info.requestedPermissions.orEmpty().toSet(),
        info.applicationInfo?.minSdkVersion ?: throw Stopped(Stop.NOT_AS_LISTED),
        info.permissions.orEmpty().filter {
            it.packageName == info.packageName && it.protection == PermissionInfo.PROTECTION_SIGNATURE && it.protectionFlags == 0
        }.map { it.name }.toSet(),
    )
}

@Suppress("DEPRECATION")
private fun signers(info: PackageInfo): Set<String> {
    val found: Array<Signature>? = info.signingInfo?.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: info.signatures
    return found.orEmpty().map { signer ->
        MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
    }.toSet()
}
