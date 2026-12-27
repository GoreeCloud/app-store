package com.goreecloud.appstore

import com.goreecloud.appstore.trust.AppDetails
import com.goreecloud.appstore.trust.CatalogApp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What Android says about an app that is on this phone. */
internal data class Installed(
    val version: String,
    val code: Long,
    /** SHA-256 of every certificate that signs it now. */
    val signers: Set<String>,
    val firstInstalled: Long,
    val lastUpdated: Long,
    val canOpen: Boolean,
)

/** How the person wants apps to update. */
internal enum class UpdatePlan(val title: String, val line: String) {
    AfterThreeDays("On their own, after 3 days", "Recommended. A bad version is caught first."),
    RightAway("On their own, right away", "You get new things as soon as they’re out."),
    WhenISaySo("Only when I say so", "Nothing changes until you tap Update."),
}

/** Where an app stands on this phone. */
internal sealed interface Standing {
    data object NotHere : Standing
    data object UpToDate : Standing
    data object UpdateReady : Standing
    data class Waiting(val days: Int) : Standing
    /** An app with the right name, but not signed with the key in the signed catalog. */
    data object OtherKey : Standing
}

internal data class ShelfApp(val id: String, val name: String, val about: AppDetails, val here: Installed?, val standing: Standing)

internal const val WAIT_DAYS = 3

internal fun standing(about: AppDetails, here: Installed?, plan: UpdatePlan, today: LocalDate): Standing {
    if (here == null) return Standing.NotHere
    if (here.signers != setOf(about.signer)) return Standing.OtherKey
    if (here.code >= about.code) return Standing.UpToDate
    val left = WAIT_DAYS - ChronoUnit.DAYS.between(about.listed, today)
    // A listing day in the future, or a wrong clock, can't stretch the wait.
    return if (plan == UpdatePlan.AfterThreeDays && left > 0) Standing.Waiting(left.coerceAtMost(WAIT_DAYS.toLong()).toInt())
    else Standing.UpdateReady
}

/** The Android apps that the catalog describes in full, by name. */
internal fun shelve(
    apps: List<CatalogApp>, phone: Map<String, Installed>, plan: UpdatePlan, today: LocalDate,
): List<ShelfApp> = apps.mapNotNull { app ->
    app.details?.let { ShelfApp(app.id, app.name, it, phone[app.id], standing(it, phone[app.id], plan, today)) }
}.sortedBy { it.name.lowercase(Locale.ROOT) }

internal fun search(apps: List<ShelfApp>, words: String): List<ShelfApp> {
    val terms = words.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return apps.filter { app -> terms.all { app.name.contains(it, ignoreCase = true) || app.about.summary.contains(it, ignoreCase = true) } }
}

/** Long version names don't fit in a list, so those apps show Android's build number. */
internal fun shortVersion(version: String, code: Long) = if (version.length <= 16) version else "Build $code"

internal fun standingLine(app: ShelfApp): String = when (val now = app.standing) {
    Standing.NotHere -> "Not on this phone"
    Standing.UpToDate -> app.here?.let { shortVersion(it.version, it.code) + ", up to date" } ?: "Up to date"
    Standing.UpdateReady -> "Update ready"
    is Standing.Waiting -> "New version in ${days(now.days)}"
    Standing.OtherKey -> "Signed with a different key"
}

internal fun days(count: Int) = if (count == 1) "1 day" else "$count days"

internal fun librarySummary(here: List<ShelfApp>): String {
    if (here.isEmpty()) return "No GoreeCloud apps are on this phone yet."
    val count = if (here.size == 1) "1 GoreeCloud app" else "${here.size} GoreeCloud apps"
    return when (val odd = here.count { it.standing == Standing.OtherKey }) {
        0 -> if (here.size == 1) "$count, properly signed" else "$count, all properly signed"
        1 -> "$count. 1 has a different key"
        else -> "$count. $odd have a different key"
    }
}

internal fun sizeText(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return if (mb < 10) String.format(Locale.US, "%.1f MB", mb.coerceAtLeast(0.1)) else "${Math.round(mb)} MB"
}

internal fun dayText(time: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(day, today)) {
        0L -> "Today"
        1L -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "MMMM d" else "MMMM d, yyyy", Locale.US))
    }
}

/** The start and end of a long key, in groups that are easy to compare. */
internal fun shortKey(sha256: String) = "${sha256.take(4)} ${sha256.substring(4, 8)} … ${sha256.takeLast(8).take(4)} ${sha256.takeLast(4)}"

internal enum class Mark { Good, Code, Caution, Offline, Online, Unknown }

/** One line of an app's passport. [more] appears when the person taps it. */
internal data class Fact(val mark: Mark, val title: String, val line: String, val more: String)

private data class Power(val names: Set<String>, val title: String, val line: String, val more: String)

private const val ASKS_FIRST = "Android asks you first, and you can take it back in Android’s settings."
private val POWERS = listOf(
    Power(setOf("REQUEST_INSTALL_PACKAGES"), "Can install other apps", "You confirm each one. Play Protect may warn you.",
        "Android asks you once whether this app may install others, and then again for every new app."),
    Power(setOf("CALL_PHONE", "READ_CALL_LOG", "WRITE_CALL_LOG", "ANSWER_PHONE_CALLS"), "Can use your phone calls", "It can make calls or read your call list", ASKS_FIRST),
    Power(setOf("READ_CONTACTS", "WRITE_CONTACTS"), "Can use your contacts", "Only after you say yes", ASKS_FIRST),
    Power(setOf("READ_CALENDAR", "WRITE_CALENDAR"), "Can use your calendar", "Only after you say yes", ASKS_FIRST),
    Power(setOf("READ_SMS", "RECEIVE_SMS", "SEND_SMS"), "Can use your text messages", "Only after you say yes", ASKS_FIRST),
    Power(setOf("READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_VISUAL_USER_SELECTED"),
        "Can see your photos and videos", "Only after you say yes", "$ASKS_FIRST You can also choose only some photos."),
    Power(setOf("CAMERA"), "Can use the camera", "Only after you say yes", ASKS_FIRST),
    Power(setOf("RECORD_AUDIO"), "Can use the microphone", "Only after you say yes", ASKS_FIRST),
    Power(setOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"), "Can use your location", "Only after you say yes", ASKS_FIRST),
    Power(setOf("PACKAGE_USAGE_STATS"), "Can see which apps you use", "Only if you turn it on in Android’s settings", "This is a special permission. It is off until you find it in Android’s settings and turn it on."),
)

/** Everything comes from the signed catalog and from Android. Nothing here is a promise that an app is safe. */
internal fun passport(app: ShelfApp): List<Fact> = buildList {
    val about = app.about
    val key = shortKey(about.signer)
    val testKey = if (about.testKey) " This is GoreeCloud’s test key, which several of its unfinished apps share. The finished app gets a key of its own." else ""
    val signed = if (about.testKey) "Signed by GoreeCloud, with a test key" else "Signed by GoreeCloud"
    add(
        when {
            app.here == null -> Fact(Mark.Good, signed, "Key: $key",
                "The store’s signed list names this key. An app with any other key is refused when it’s installed.$testKey")
            app.standing == Standing.OtherKey -> Fact(Mark.Caution, "Signed with a different key", "The store’s list says $key",
                "The copy on this phone isn’t signed with the key in the store’s list, so the store can’t say who made it. The store won’t update it.")
            else -> Fact(Mark.Good, signed, "The key matches: $key",
                "Android checked the copy on this phone, and its key is the one in the store’s signed list. That shows who made it, not that it has no mistakes.$testKey")
        }
    )
    add(Fact(Mark.Code, "Open source, ${about.license} license", "Anyone can read the code on GitHub", about.source.removePrefix("https://")))
    val names = about.permissions.map { it.removePrefix("android.permission.") }.toSet()
    for (power in POWERS) if (names.any { it in power.names }) add(Fact(Mark.Caution, power.title, power.line, power.more))
    add(
        if ("INTERNET" in names) Fact(Mark.Online, "Uses the internet", "It can send and receive data", "Android doesn’t say what an app sends. The code shows it.")
        else Fact(Mark.Offline, "No internet access", "It can’t send anything from your phone",
            "Android keeps this app offline. It can still hand something to another app, such as your mail app, when you share it.")
    )
    val count = names.size
    if (count > 0) add(Fact(Mark.Unknown, if (count == 1) "1 permission in all" else "$count permissions in all", "Tap to see Android’s names for them", names.sorted().joinToString(", ")))
    add(Fact(Mark.Unknown, "Google registration not checked", "Some phones may refuse the app without it",
        "From 2027, Google wants every app’s maker to be registered. The store can’t check that yet."))
}
