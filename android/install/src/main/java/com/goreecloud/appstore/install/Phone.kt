package com.goreecloud.appstore.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.permission.PermissionManager
import com.goreecloud.appstore.trust.AppDetails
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
    )
}

/** Permissions that Android adds by itself, because the app asks for an older or wider one that is in the list. */
internal fun addedByAndroid(context: Context, about: AppDetails): Set<String> {
    val asked = about.permissions.toSet()
    val split = context.getSystemService(PermissionManager::class.java).splitPermissions
        .filter { it.splitPermission in asked }.flatMap { it.newPermissions }
    val somePhotos = if (Build.VERSION.SDK_INT >= 34 && asked.any { it in PHOTOS }) listOf("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") else emptyList()
    return (split + somePhotos).toSet()
}

private val PHOTOS = setOf("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO")

@Suppress("DEPRECATION")
private fun signers(info: PackageInfo): Set<String> {
    val found: Array<Signature>? = info.signingInfo?.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: info.signatures
    return found.orEmpty().map { signer ->
        MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
    }.toSet()
}
