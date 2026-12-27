package com.goreecloud.appstore

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

/** Asks Android about the apps in the catalog, and about no others. */
internal fun readPhone(context: Context, ids: List<String>): Map<String, Installed> =
    ids.mapNotNull { id -> readApp(context, id)?.let { id to it } }.toMap()

private fun readApp(context: Context, id: String): Installed? {
    val android = context.packageManager
    val info = try {
        @Suppress("DEPRECATION")
        android.getPackageInfo(id, PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (_: PackageManager.NameNotFoundException) {
        return null
    }
    val signers = info.signingInfo?.apkContentsSigners.orEmpty().map { signer ->
        MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
    }
    return Installed(
        version = info.versionName.orEmpty().filter { !it.isISOControl() }.take(60),
        code = info.longVersionCode,
        signers = signers.toSet(),
        firstInstalled = info.firstInstallTime,
        lastUpdated = info.lastUpdateTime,
        canOpen = android.getLaunchIntentForPackage(id) != null,
    )
}
