package com.goreecloud.appstore.trust

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.DateTimeException
import java.time.LocalDate

/** Everything a signed catalog says. The same rules as `store/catalog.py`, so both sides accept the same files. */
data class Catalog(val apps: List<CatalogApp>, val featured: Featured? = null)

/** One app in the catalog. [details] are there for Android apps that the store can show in full. */
data class CatalogApp(val id: String, val name: String, val platform: String, val details: AppDetails? = null)

/** What the signed catalog says about one version of an Android app. */
data class AppDetails(
    val summary: String,
    val version: String,
    /** Android's own version number. A higher one is newer. */
    val code: Long,
    val size: Long,
    /** SHA-256 of the whole APK, in small hexadecimal letters. */
    val sha256: String,
    /** SHA-256 of the certificate that must have signed the app. */
    val signer: String,
    /** True when that certificate belongs to a shared test key and not to the app alone. */
    val testKey: Boolean,
    val license: String,
    val source: String,
    /** The day this version came into the catalog. The waiting time counts from here. */
    val listed: LocalDate,
    val permissions: List<String>,
    /** SHA-256 of the icon, a PNG file. */
    val icon: String,
    val notes: String? = null,
)

/** The one app at the top of Discover. */
data class Featured(val id: String, val title: String, val text: String)

private const val MAX_APPS = 1000
private const val MAX_PERMISSIONS = 200
private const val MAX_APK = 2_147_483_648L
private val APP_ID = Regex("[a-z0-9]+(?:[.-][a-z0-9]+)*")
private val HASH = Regex("[0-9a-f]{64}")
private val COUNT = Regex("[1-9][0-9]{0,14}")
private val DAY = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val PERMISSION = Regex("[A-Za-z0-9_.]{1,200}")
private val SOURCE = Regex("https://github\\.com/GoreeCloud/[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
private val PLATFORMS = setOf("android", "linux", "web", "server", "cli")
private val HIDDEN = setOf(
    Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE,
    Character.UNASSIGNED, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
).map { it.toInt() }.toSet()

/** Reads a catalog whose signature and size were already checked. Anything unexpected is refused. */
internal fun parseCatalog(bytes: ByteArray): Catalog = try {
    val text = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
    JsonReader(text.reader()).use { json ->
        json.strictness = Strictness.STRICT
        var schema: String? = null
        var apps: List<CatalogApp>? = null
        var featured: Featured? = null
        json.fields { key ->
            when (key) {
                "schema" -> schema = json.number()
                "apps" -> apps = json.readApps()
                "featured" -> featured = json.readFeatured()
                else -> refuse()
            }
        }
        if (json.peek() != JsonToken.END_DOCUMENT || schema != "1") refuse()
        val found = apps ?: refuse()
        featured?.let { top -> if (found.none { it.id == top.id && it.details != null }) refuse() }
        Catalog(found, featured)
    }
} catch (e: CatalogRefused) {
    throw e
} catch (e: CharacterCodingException) {
    throw CatalogRefused(Refusal.UNREADABLE, e)
} catch (e: java.io.IOException) {
    throw CatalogRefused(Refusal.UNREADABLE, e)
} catch (e: IllegalStateException) {
    throw CatalogRefused(Refusal.UNREADABLE, e)
}

private fun JsonReader.readApps(): List<CatalogApp> {
    val found = LinkedHashMap<Pair<String, String>, CatalogApp>()
    beginArray()
    while (hasNext()) {
        if (found.size == MAX_APPS) refuse()
        val row = HashMap<String, String>()
        var details: AppDetails? = null
        fields { key ->
            when (key) {
                "id", "name", "platform" -> row[key] = string()
                "details" -> details = readDetails()
                else -> refuse()
            }
        }
        val app = CatalogApp(row["id"] ?: refuse(), row["name"] ?: refuse(), row["platform"] ?: refuse(), details)
        if (!app.isAllowed() || found.put(app.id to app.platform, app) != null) refuse()
    }
    endArray()
    return found.values.toList()
}

private fun CatalogApp.isAllowed() = id.length <= 128 && APP_ID.matches(id) && platform in PLATFORMS &&
    name.isPlain(120) && (details == null || platform == "android")

private fun JsonReader.readDetails(): AppDetails {
    val text = HashMap<String, String>()
    var testKey: Boolean? = null
    var permissions: List<String>? = null
    fields { key ->
        when (key) {
            "summary", "version", "sha256", "signer", "license", "source", "listed", "icon", "notes" -> text[key] = string()
            "code", "size" -> text[key] = number()
            "test_key" -> testKey = if (peek() == JsonToken.BOOLEAN) nextBoolean() else refuse()
            "permissions" -> permissions = readPermissions()
            else -> refuse()
        }
    }
    fun plain(key: String, max: Int) = text[key]?.takeIf { it.isPlain(max) } ?: refuse()
    fun shaped(key: String, shape: Regex) = text[key]?.takeIf { shape.matches(it) } ?: refuse()
    return AppDetails(
        summary = plain("summary", 120),
        version = plain("version", 60),
        code = shaped("code", COUNT).toLong(),
        size = shaped("size", COUNT).toLong().also { if (it > MAX_APK) refuse() },
        sha256 = shaped("sha256", HASH),
        signer = shaped("signer", HASH),
        testKey = testKey ?: refuse(),
        license = plain("license", 60),
        source = shaped("source", SOURCE),
        listed = day(shaped("listed", DAY)),
        permissions = permissions ?: refuse(),
        icon = shaped("icon", HASH),
        notes = if ("notes" in text) plain("notes", 400) else null,
    )
}

private fun JsonReader.readPermissions(): List<String> {
    val found = LinkedHashSet<String>()
    beginArray()
    while (hasNext()) {
        val name = string()
        if (found.size == MAX_PERMISSIONS || !PERMISSION.matches(name) || !found.add(name)) refuse()
    }
    endArray()
    return found.toList()
}

private fun JsonReader.readFeatured(): Featured {
    val text = HashMap<String, String>()
    fields { key ->
        if (key !in setOf("id", "title", "text")) refuse()
        text[key] = string()
    }
    return Featured(
        text["id"] ?: refuse(),
        text["title"]?.takeIf { it.isPlain(60) } ?: refuse(),
        text["text"]?.takeIf { it.isPlain(120) } ?: refuse(),
    )
}

private fun day(text: String): LocalDate = try {
    LocalDate.parse(text)
} catch (e: DateTimeException) {
    throw CatalogRefused(Refusal.UNREADABLE, e)
}

/** Something to read, not too long, and no hidden characters, which could make one name look like another. */
private fun String.isPlain(max: Int) = isNotBlank() && codePointCount(0, length) <= max && codePoints().allMatch {
    val type = Character.getType(it)
    type !in HIDDEN && (type != Character.SPACE_SEPARATOR.toInt() || it == ' '.code)
}

private inline fun JsonReader.fields(read: (String) -> Unit) {
    val seen = HashSet<String>()
    beginObject()
    while (hasNext()) {
        val key = nextName()
        if (!seen.add(key)) refuse()
        read(key)
    }
    endObject()
}

private fun JsonReader.string(): String = if (peek() == JsonToken.STRING) nextString() else refuse()

private fun JsonReader.number(): String = if (peek() == JsonToken.NUMBER) nextString() else refuse()

private fun refuse(): Nothing = throw CatalogRefused(Refusal.UNREADABLE)
