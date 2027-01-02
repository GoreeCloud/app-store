package com.goreecloud.appstore.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import com.goreecloud.appstore.trust.AppDetails
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where app files come from: a server, or a test. */
fun interface AppFiles {
    /** Opens the file with this SHA-256, or returns null when the source doesn't have it. The caller closes it. */
    @Throws(IOException::class)
    fun open(sha256: String): InputStream?
}

/** Bytes that are free for an app, and how many it needs while it is installed. */
data class Room(val free: Long, val needed: Long)

/** Where one app is on its way to the phone. */
sealed interface Step {
    /** Behind another app. Only one is installed at a time. */
    data object InLine : Step
    data class Getting(val done: Long, val size: Long) : Step
    data object Checking : Step
    /** Android wants to ask the person. Start [question], then call [Installer.asked]. It may be started again. */
    data class AndroidAsks(val question: Intent, val shown: Boolean = false) : Step
    /** Android has the file and is working. */
    data object Installing : Step
    /** The store looked: the listed version with the listed key is on the phone. */
    data object Installed : Step
    /** Android says that it's installed, but hides the app, so the store couldn't look. Apps without an icon are like this. */
    data object InstalledUnseen : Step
    /** The person said no, to the store or to Android. Nothing changed. */
    data object Canceled : Step
    data class StoreStopped(val why: Stop) : Step
    data class AndroidRefused(val why: Refused, val code: String) : Step

    val isOver get() = this is Installed || this is InstalledUnseen || this is Canceled || this is StoreStopped || this is AndroidRefused
}

/**
 * Gets an app, checks it against the signed list, and hands it to Android.
 *
 * Android always asks the person and always does its own checks. An update goes over the old version, so Android
 * keeps the app's data. Nothing is ever removed first. The way of working comes from APK Installer's
 * InstallController.kt, without its file picker, its app parts and its own question before Android's.
 */
class Installer private constructor(private val context: Context, io: CoroutineDispatcher = Dispatchers.IO) {
    private class Ticket(val token: String, val answers: Channel<Intent>)

    private val scope = CoroutineScope(SupervisorJob() + io)
    private val turn = Mutex()
    private val jobs = HashMap<String, Job>()
    private val tickets = ConcurrentHashMap<Int, Ticket>()
    private val now = MutableStateFlow<Map<String, Step>>(emptyMap())
    private val folder = File(context.noBackupFilesDir, "downloads")

    /** Every app that is on its way, or was since the store was opened. */
    val steps = now.asStateFlow()

    init {
        // Nothing can be in use yet, so these are leftovers from a store that was stopped in the middle.
        folder.deleteRecursively()
    }

    /** Starts one app. False when it is already on its way. */
    fun install(id: String, about: AppDetails, files: AppFiles): Boolean = synchronized(jobs) {
        if (now.value[id]?.isOver == false) return false
        show(id, Step.InLine)
        val job = scope.launch {
            val end = try {
                turn.withLock { work(id, about, files) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Stopped) {
                Step.StoreStopped(e.why)
            } catch (e: IOException) {
                Step.StoreStopped(if (e.isFull()) Stop.NO_ROOM else Stop.PHONE_ERROR)
            } catch (_: SecurityException) {
                // The permission was taken back while the store was working.
                Step.StoreStopped(if (context.packageManager.canRequestPackageInstalls()) Stop.PHONE_ERROR else Stop.NOT_ALLOWED)
            } catch (_: RuntimeException) {
                // Android refused a request in a way that it doesn't explain. Say so, never crash.
                Step.StoreStopped(Stop.PHONE_ERROR)
            }
            show(id, end)
        }
        jobs[id] = job
        // Also when it is canceled before its turn. Everything is cleaned up by then.
        job.invokeOnCompletion { if (it is CancellationException) show(id, Step.Canceled) }
        true
    }

    fun cancel(id: String) = synchronized(jobs) { jobs[id]?.cancel() ?: Unit }

    /** Android's question is on the screen now. */
    fun asked(id: String) = now.update { all ->
        (all[id] as? Step.AndroidAsks)?.let { all + (id to it.copy(shown = true)) } ?: all
    }

    /** Forgets how it ended, once the person has seen it. */
    fun seen(id: String) = now.update { all -> if (all[id]?.isOver == true) all - id else all }

    private fun show(id: String, step: Step) = now.update { it + (id to step) }

    private suspend fun work(id: String, about: AppDetails, files: AppFiles): Step {
        mayBegin(id, about)
        if (room(about).let { it.free < it.needed }) throw Stopped(Stop.NO_ROOM)
        val file = File(folder, "app.apk")
        try {
            get(id, about, files, file)
            show(id, Step.Checking)
            reasonToRefuse(id, about, readFile(context, file), Build.VERSION.SDK_INT)?.let { throw Stopped(it) }
            // The phone may have changed during a long download.
            mayBegin(id, about)
            return handOver(id, about, file)
        } finally {
            file.delete()
        }
    }

    /** The app is here once, and once more where Android keeps it. What Android can clear by itself counts as free. */
    fun room(about: AppDetails): Room {
        folder.mkdirs()
        val storage = context.getSystemService(StorageManager::class.java)
        val free = try { storage.getAllocatableBytes(storage.getUuidForPath(folder)) } catch (_: IOException) { folder.usableSpace }
        return Room(free, about.size * 2 + SPARE_ROOM)
    }

    private fun mayBegin(id: String, about: AppDetails) {
        if (!context.packageManager.canRequestPackageInstalls()) throw Stopped(Stop.NOT_ALLOWED)
        reasonNotToBegin(about, readHere(context, id))?.let { throw Stopped(it) }
    }

    private suspend fun get(id: String, about: AppDetails, files: AppFiles, file: File) {
        val job = kotlin.coroutines.coroutineContext
        show(id, Step.Getting(0, about.size))
        val source = try {
            files.open(about.sha256)
        } catch (e: IOException) {
            throw Stopped(Stop.UNREACHABLE, e)
        } ?: throw Stopped(Stop.MISSING)
        source.use {
            FileOutputStream(file).use { out ->
                copyListed(source, out, about.size, about.sha256) { done ->
                    job.ensureActive()
                    show(id, Step.Getting(done, about.size))
                }
            }
        }
    }

    private suspend fun handOver(id: String, about: AppDetails, file: File): Step {
        val android = context.packageManager.packageInstaller
        // An earlier try that Android still holds, for example because the store was closed during its question.
        android.mySessions.filter { it.appPackageName == id }.forEach { runCatching { android.abandonSession(it.sessionId) } }
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(id)
            setSize(about.size)
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            setRequireUserAction(SessionParams.USER_ACTION_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
        }
        val session = android.createSession(params)
        val ticket = Ticket(UUID.randomUUID().toString(), Channel(Channel.UNLIMITED))
        tickets[session] = ticket
        var over = false
        try {
            android.openSession(session).use { open ->
                open.openWrite("base.apk", 0, about.size).use { out ->
                    // Checked again on the way, so Android gets the same bytes that were checked before.
                    file.inputStream().use { copyListed(it, out, about.size, about.sha256) }
                    open.fsync(out)
                }
                show(id, Step.Installing)
                open.commit(answerAddress(session, ticket.token).intentSender)
            }
            file.delete()
            for (answer in ticket.answers) {
                val status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    show(id, Step.AndroidAsks(question(answer) ?: throw Stopped(Stop.PHONE_ERROR)))
                    continue
                }
                over = true
                return ending(id, about, status, answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            }
            throw Stopped(Stop.PHONE_ERROR)
        } finally {
            tickets.remove(session)
            if (!over) runCatching { android.abandonSession(session) }
        }
    }

    /** Android's word is not repeated as it is. The store looks at the phone before it says "installed". */
    private fun ending(id: String, about: AppDetails, status: Int, detail: String?): Step = when (status) {
        PackageInstaller.STATUS_SUCCESS -> when (readHere(context, id)) {
            Here(about.code, setOf(about.signer)) -> Step.Installed
            null -> Step.InstalledUnseen
            else -> Step.AndroidRefused(Refused.NOT_CONFIRMED, "Status 0")
        }
        PackageInstaller.STATUS_FAILURE_ABORTED -> Step.Canceled
        else -> Step.AndroidRefused(whyAndroidRefused(status, detail), listOfNotNull("Status $status", androidReason(detail)).joinToString(" · "))
    }

    private fun question(answer: Intent): Intent? = if (Build.VERSION.SDK_INT >= 33) {
        answer.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        answer.getParcelableExtra(Intent.EXTRA_INTENT)
    }

    /** Android adds its answer to this, so it has to be changeable. It names our own closed receiver and nobody else's. */
    private fun answerAddress(session: Int, token: String): PendingIntent = PendingIntent.getBroadcast(
        context, session, Intent(context, InstallAnswer::class.java).setData(address(session, token)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    internal fun onAnswer(answer: Intent) {
        val session = answer.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        // No ticket: the store was closed in between. The phone itself shows how it ended.
        val ticket = tickets[session] ?: return
        if (answer.data == address(session, ticket.token) && answer.hasExtra(PackageInstaller.EXTRA_STATUS)) ticket.answers.trySend(answer)
    }

    companion object {
        /** Left free beside the app itself. */
        private const val SPARE_ROOM = 50_000_000L
        @Volatile private var one: Installer? = null

        fun of(context: Context): Installer = one ?: synchronized(this) {
            one ?: Installer(context.applicationContext).also { one = it }
        }

        internal fun address(session: Int, token: String): Uri = Uri.parse("appstore://install/$session/$token")
    }
}

private fun IOException.isFull() = (cause as? ErrnoException)?.errno.let { it == OsConstants.ENOSPC || it == OsConstants.EDQUOT }

class InstallAnswer : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Installer.of(context).onAnswer(intent)
}
