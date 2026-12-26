package com.goreecloud.appstore.trust

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** One app in the catalog. The same rules as `store/catalog.py`, so both sides accept the same files. */
data class CatalogApp(val id: String, val name: String, val platform: String)

private const val MAX_APPS = 1000
private val APP_ID = Regex("[a-z0-9]+(?:[.-][a-z0-9]+)*")
private val PLATFORMS = setOf("android", "linux", "web", "server", "cli")
private val HIDDEN = setOf(
    Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE,
    Character.UNASSIGNED, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
).map { it.toInt() }.toSet()

/** Reads a catalog whose signature and size were already checked. Anything unexpected is refused. */
internal fun parseCatalog(bytes: ByteArray): List<CatalogApp> = try {
    val text = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
    JsonReader(text.reader()).use { json ->
        json.strictness = Strictness.STRICT
        var schema: String? = null
        var apps: List<CatalogApp>? = null
        json.fields { key ->
            when (key) {
                "schema" -> schema = json.wholeNumber()
                "apps" -> apps = json.apps()
                else -> refuse()
            }
        }
        if (json.peek() != JsonToken.END_DOCUMENT || schema != "1") refuse()
        apps ?: refuse()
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

private fun JsonReader.apps(): List<CatalogApp> {
    val found = LinkedHashMap<Pair<String, String>, CatalogApp>()
    beginArray()
    while (hasNext()) {
        if (found.size == MAX_APPS) refuse()
        val row = HashMap<String, String>()
        fields { key ->
            if (key !in setOf("id", "name", "platform") || peek() != JsonToken.STRING) refuse()
            row[key] = nextString()
        }
        val app = CatalogApp(row["id"] ?: refuse(), row["name"] ?: refuse(), row["platform"] ?: refuse())
        if (!app.isAllowed() || found.put(app.id to app.platform, app) != null) refuse()
    }
    endArray()
    return found.values.toList()
}

private fun CatalogApp.isAllowed() =
    id.length <= 128 && APP_ID.matches(id) && platform in PLATFORMS && name.isNotBlank() &&
        name.codePointCount(0, name.length) <= 120 && name.isPlain()

/** No hidden characters, which could make one app's name look like another's. */
private fun String.isPlain() = codePoints().allMatch {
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

private fun JsonReader.wholeNumber(): String {
    if (peek() != JsonToken.NUMBER) refuse()
    return nextString()
}

private fun refuse(): Nothing = throw CatalogRefused(Refusal.UNREADABLE)
