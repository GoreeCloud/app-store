package com.goreecloud.appstore

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the person chose. It stays on this phone. */
internal class Choices(context: Context) {
    private val saved = context.getSharedPreferences("choices", Context.MODE_PRIVATE)

    var setupDone by mutableStateOf(saved.getBoolean(SETUP, false))
        private set
    var plan by mutableStateOf(UpdatePlan.entries.firstOrNull { it.name == saved.getString(PLAN, null) } ?: UpdatePlan.AfterThreeDays)
        private set
    var onlyWifi by mutableStateOf(saved.getBoolean(WIFI, true))
        private set

    fun finishSetup() {
        setupDone = true
        saved.edit().putBoolean(SETUP, true).apply()
    }

    fun choose(plan: UpdatePlan) {
        this.plan = plan
        saved.edit().putString(PLAN, plan.name).apply()
    }

    fun chooseOnlyWifi(on: Boolean) {
        onlyWifi = on
        saved.edit().putBoolean(WIFI, on).apply()
    }

    private companion object {
        const val SETUP = "setup_done"
        const val PLAN = "update_plan"
        const val WIFI = "only_wifi"
    }
}
