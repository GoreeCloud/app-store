package com.goreecloud.appstore

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.core.view.WindowCompat

internal class MainActivity : ComponentActivity(), Android {
    private val store: Store by viewModels()
    /** Counts each time the store comes back to the front. */
    private var returns by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            StoreTheme {
                val choices = store.choices
                val dark = isSystemInDarkTheme()
                LaunchedEffect(choices.setupDone, dark) {
                    // The setup screens are blue in light and dark, so the clock above them is always white.
                    WindowCompat.getInsetsController(window, window.decorView).run {
                        isAppearanceLightStatusBars = choices.setupDone && !dark
                        isAppearanceLightNavigationBars = choices.setupDone && !dark
                    }
                }
                if (choices.setupDone) StoreApp(store.shelf, this, store::open) else {
                    var step by rememberSaveable { mutableIntStateOf(1) }
                    var asked by rememberSaveable { mutableIntStateOf(-1) }
                    LaunchedEffect(returns) {
                        // Only after a visit to Android's settings that turned the switch on.
                        if (step == 2 && asked in 0 until returns && packageManager.canRequestPackageInstalls()) step = 3
                    }
                    Setup(
                        step, choices.plan, choices.onlyWifi, { step = it }, choices::choose, choices::chooseOnlyWifi,
                        onAllow = {
                            asked = returns
                            if (packageManager.canRequestPackageInstalls() || !start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageAddress(packageName)))) step = 3
                        },
                        onFinish = {
                            choices.finishSetup()
                            store.lookAgain()
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        returns++
        store.lookAgain()
    }

    override fun openApp(id: String) = packageManager.getLaunchIntentForPackage(id)?.let(::start) ?: false
    override fun openInfo(id: String) = start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageAddress(id)))
    override fun openLink(address: String) = start(Intent(Intent.ACTION_VIEW, address.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))

    private fun packageAddress(id: String): Uri = Uri.fromParts("package", id, null)

    private fun start(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
