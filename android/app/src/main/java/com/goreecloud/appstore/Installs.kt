package com.goreecloud.appstore

import android.content.Context
import com.goreecloud.appstore.install.AppFiles
import com.goreecloud.appstore.install.Installer
import com.goreecloud.appstore.install.Room
import com.goreecloud.appstore.install.Step
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Getting apps, as the screens see it. The tests put a made-up one here. */
internal interface Installs {
    /** False when there is nowhere to get apps from, as in this preview. */
    val ready: Boolean
    val steps: StateFlow<Map<String, Step>>
    fun start(app: ShelfApp)
    fun cancel(id: String)
    fun asked(id: String)
    fun seen(id: String)
    fun room(app: ShelfApp): Room
}

/** [files] is null until the store's address is open and its keys are inside the app. */
internal class AndroidInstalls(context: Context, private val files: AppFiles?) : Installs {
    private val installer = Installer.of(context)
    override val ready = files != null
    override val steps = installer.steps
    override fun start(app: ShelfApp) { files?.let { installer.install(app.id, app.about, it) } }
    override fun cancel(id: String) = installer.cancel(id)
    override fun asked(id: String) = installer.asked(id)
    override fun seen(id: String) = installer.seen(id)
    override fun room(app: ShelfApp) = installer.room(app.about)
}

internal object NoInstalls : Installs {
    override val ready = false
    override val steps = MutableStateFlow<Map<String, Step>>(emptyMap())
    override fun start(app: ShelfApp) = Unit
    override fun cancel(id: String) = Unit
    override fun asked(id: String) = Unit
    override fun seen(id: String) = Unit
    override fun room(app: ShelfApp) = Room(0, 0)
}
