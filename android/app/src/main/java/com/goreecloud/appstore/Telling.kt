package com.goreecloud.appstore

import com.goreecloud.appstore.install.Refused
import com.goreecloud.appstore.install.Room
import com.goreecloud.appstore.install.Step
import com.goreecloud.appstore.install.Stop
import java.util.Locale

/** What the person can do next on an app's way to the phone. */
internal enum class Act { Cancel, Ask, Open, Leave, Again, Report, Space, Allow }

internal enum class Mark3 { Done, Now, Next, Bad }

internal data class Stage(val mark: Mark3, val title: String, val line: String = "")

/** Everything that the page about one install says. The same page shows every step and every ending. */
internal data class Telling(
    val look: BagLook, val says: String, val title: String, val line: String, val stages: List<Stage> = emptyList(),
    val main: Pair<String, Act>? = null, val other: Pair<String, Act>? = null, val fill: Float? = null,
    /** Free and needed space, when that is the problem. */
    val room: Room? = null, val code: String? = null,
)

private const val UNCHANGED = "Nothing on your phone changed."
private val LISTED = Stage(Mark3.Done, "It’s on the store’s signed list")

internal fun partText(done: Long, size: Long): String {
    val places = if (size < 10_000_000) 1 else 0
    return String.format(Locale.US, "%.${places}f of %.${places}f MB", done / 1_000_000.0, size / 1_000_000.0)
}

/** Null when there is nothing to tell, because the person said no. */
internal fun tell(app: ShelfApp, step: Step, room: Room): Telling? {
    val name = app.name
    val arrived = Stage(Mark3.Done, "All ${sizeText(app.about.size)} arrived")
    val match = Stage(Mark3.Done, "Every byte and the key match")
    val cancel = "Cancel" to Act.Cancel
    val again = "Try again" to Act.Again
    val leave = "Back to the store" to Act.Leave
    return when (step) {
        Step.Canceled -> null
        Step.InLine -> Telling(BagLook.Getting, "$name waits in the bag", "$name is next", "Another app goes first. You can keep looking around.",
            listOf(LISTED, Stage(Mark3.Next, "Get the file"), Stage(Mark3.Next, "Check every byte and its key"), Stage(Mark3.Next, "Android asks you")), other = cancel, fill = 0f)
        is Step.Getting -> {
            val part = (step.done.toFloat() / step.size).coerceIn(0f, 1f)
            Telling(BagLook.Getting, "$name sits in the bag. Its handle is ${percentOf(step)} percent full", "Getting $name", "You can keep looking around.",
                listOf(LISTED, Stage(Mark3.Now, "Getting the file", partText(step.done, step.size)), Stage(Mark3.Next, "Check every byte and its key"), Stage(Mark3.Next, "Android asks you")), other = cancel, fill = part)
        }
        Step.Checking -> Telling(BagLook.Getting, "$name sits in the full bag", "Checking $name", "You can keep looking around.",
            listOf(LISTED, arrived, Stage(Mark3.Now, "Checking every byte and its key"), Stage(Mark3.Next, "Android asks you")), other = cancel, fill = 1f)
        is Step.AndroidAsks -> Telling(BagLook.Asking, "$name waits in the full bag while Android asks a question", "Android is asking you",
            "$name is checked and ready. Answer Android’s question to finish.",
            listOf(LISTED, arrived, match, Stage(Mark3.Now, "Android asks you")), "Show the question" to Act.Ask, "Don’t install" to Act.Cancel, fill = 1f)
        Step.Installing -> Telling(BagLook.Getting, "$name sits in the full bag", "Installing $name", "Android is putting it on your phone.",
            listOf(LISTED, arrived, match, Stage(Mark3.Now, "Android installs it")), fill = 1f)
        Step.Installed -> Telling(BagLook.Done, "$name has popped out of the bag, with a check mark", "$name is on your phone",
            "The store looked at it after Android was done. It’s the version on the signed list.", main = "Open $name" to Act.Open, other = leave)
        Step.InstalledUnseen -> Telling(BagLook.DoneUnseen, "$name has popped out of the bag", "Android installed $name",
            "Android hides this app from the store, so the store couldn’t look at it afterwards.", main = leave)
        is Step.StoreStopped -> stopped(app, step.why, room, arrived, match)
        is Step.AndroidRefused -> if (step.why == Refused.NO_ROOM) noRoom(name, room) else Telling(
            BagLook.Stopped, "$name leans out of the bag with a stop sign. It was not installed", "Android didn’t install it", "${refusedWords(step.why, name)} $UNCHANGED",
            main = again, other = "Report this" to Act.Report, fill = 1f, code = step.code)
    }
}

private fun noRoom(name: String, room: Room): Telling {
    val enough = room.free >= room.needed
    return Telling(BagLook.NoRoom, "The bag is full. $name sits on top and doesn’t fit", "There isn’t enough room",
        if (enough) "$name didn’t fit a moment ago. Now there is room. $UNCHANGED"
        else "$name needs ${sizeText(room.needed)} while it installs, and ${sizeText(room.free)} is free. $UNCHANGED",
        main = if (enough) "Try again" to Act.Again else "Free up space" to Act.Space, other = if (enough) null else "Try again" to Act.Again, room = room.takeIf { !enough })
}

private fun stopped(app: ShelfApp, why: Stop, room: Room, arrived: Stage, match: Stage): Telling {
    val name = app.name
    fun page(title: String, line: String, stages: List<Stage> = emptyList(), main: Pair<String, Act>? = "Try again" to Act.Again, other: Pair<String, Act>? = "Back to the store" to Act.Leave) =
        Telling(BagLook.Stopped, "$name leans out of the bag with a stop sign. It was not installed", title, line, stages, main, other, fill = 0f)
    val report = "Report this" to Act.Report
    val deleted = "The store deleted it before Android saw it. $UNCHANGED"
    return when (why) {
        Stop.NO_ROOM -> noRoom(name, room)
        Stop.CHANGED -> page("This isn’t the listed file", deleted, listOf(LISTED, arrived, Stage(Mark3.Bad, "The bytes don’t match", "The file was changed after it was signed, or damaged on the way.")), other = report)
        Stop.NOT_AS_LISTED -> page("This isn’t the listed app", deleted, listOf(LISTED, arrived, Stage(Mark3.Bad, "What’s inside doesn’t match", "Its name, version or key isn’t what the store’s list says.")), other = report)
        Stop.MORE_PERMISSIONS -> page("It asks for more than it shows", deleted, listOf(LISTED, arrived, match, Stage(Mark3.Bad, "Its passport isn’t complete", "The file asks for a permission that the passport doesn’t show.")), other = report)
        Stop.NOT_ALLOWED -> page("The store may not install yet", "Android asks for this once. Turn on the App Store in Android’s settings, then try again.", main = "Open Android settings" to Act.Allow, other = "Try again" to Act.Again)
        Stop.OTHER_KEY_HERE -> page("Yours has a different key", "The $name on this phone isn’t signed with the key in the store’s list, so the store can’t say who made it. It won’t touch it.", main = "Back to the store" to Act.Leave, other = null)
        Stop.NEWER_HERE -> page("Yours is newer", "This phone has a newer $name than the store’s list. $UNCHANGED", main = "Back to the store" to Act.Leave, other = null)
        Stop.SAME_HERE -> page("You already have it", "This version of $name is on your phone.", main = "Back to the store" to Act.Leave, other = null)
        Stop.NEEDS_NEWER_ANDROID -> page("This Android is too old for it", "$name needs a newer version of Android than this phone has. $UNCHANGED", main = "Back to the store" to Act.Leave, other = null)
        Stop.UNREACHABLE -> page("The download stopped", "The store’s address didn’t answer, or the connection broke. $UNCHANGED")
        Stop.MISSING -> page("The file isn’t there", "$name is on the signed list, but the store’s address doesn’t have the file. $UNCHANGED", other = report)
        Stop.PHONE_ERROR -> page("The phone couldn’t do it", "It couldn’t store or read the file. $UNCHANGED If it happens again, restart the phone.")
    }
}

private fun refusedWords(why: Refused, name: String) = when (why) {
    Refused.OTHER_KEY -> "The $name that’s already here was signed with a different key."
    Refused.NEWER_HERE -> "A newer $name is already here."
    Refused.BLOCKED -> "Android, Play Protect or the person who manages this phone blocked it. If you saw a warning, take it seriously."
    Refused.CLASH -> "It clashes with an app that’s already here."
    Refused.WRONG_PHONE -> "It isn’t made for this phone."
    Refused.DAMAGED -> "Android found a problem with the file."
    Refused.TOO_SLOW -> "Android took too long."
    Refused.NOT_CONFIRMED -> "Android said that it worked, but the $name on this phone isn’t the listed one."
    Refused.NO_ROOM, Refused.UNKNOWN -> "It didn’t give a clear reason."
}

/** What a list says about an app on its way. */
internal fun stepLine(app: ShelfApp, step: Step): String {
    val version = shortVersion(app.about.version, app.about.code).replaceFirstChar { it.lowercase(Locale.ROOT) }
    return when (step) {
        Step.InLine -> "Waiting its turn"
        is Step.Getting -> "Getting $version"
        Step.Checking -> "Checking $version"
        is Step.AndroidAsks -> "Android is asking you"
        Step.Installing -> "Installing $version"
        Step.Installed, Step.InstalledUnseen -> "Installed"
        Step.Canceled -> "Canceled"
        is Step.StoreStopped, is Step.AndroidRefused -> "Not installed. Tap to see why"
    }
}

/** Whole percent of the download, rounded down, so 100 means that all of it is here. */
internal fun percentOf(step: Step.Getting) = (step.done * 100 / step.size).coerceIn(0, 100)

/** How far it is, from 0 to 1. Only the download can be measured. */
internal fun stepPart(step: Step): Float? = when (step) {
    Step.InLine -> 0f
    is Step.Getting -> (step.done.toFloat() / step.size).coerceIn(0f, 1f)
    Step.Checking, is Step.AndroidAsks, Step.Installing -> 1f
    else -> null
}
