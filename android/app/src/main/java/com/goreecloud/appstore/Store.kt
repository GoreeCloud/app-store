package com.goreecloud.appstore

import android.app.Application
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.goreecloud.appstore.trust.Catalog
import com.goreecloud.appstore.trust.CatalogRefused
import com.goreecloud.appstore.trust.CatalogSource
import com.goreecloud.appstore.trust.CatalogTrust
import com.goreecloud.appstore.trust.Featured
import com.goreecloud.appstore.trust.Refusal
import com.goreecloud.appstore.trust.signedFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the screens show. */
internal sealed interface Shelf {
    data object Opening : Shelf
    /** The catalog was refused. Nothing from it is shown. [last] is an earlier one, accepted at [at], when the new one only can't be reached. */
    data class Closed(val why: Refusal, val last: Open? = null, val at: Long = 0) : Shelf
    data class Open(val apps: List<ShelfApp>, val featured: Featured?, val icons: Map<String, ImageBitmap>) : Shelf {
        val here = apps.filter { it.here != null }
        val ready = apps.filter { it.standing == Standing.UpdateReady }
        val waiting = apps.filter { it.standing is Standing.Waiting }
        fun find(id: String?) = apps.firstOrNull { it.id == id }
    }
}

/** The apps to look at, also without a connection. */
internal val Shelf.list: Shelf.Open? get() = this as? Shelf.Open ?: (this as? Shelf.Closed)?.last

internal class Store(application: Application) : AndroidViewModel(application) {
    val choices = Choices(application)
    /** There is no address to get apps from yet, so nothing can be downloaded. */
    val installs: Installs = AndroidInstalls(application, files = null)
    var shelf by mutableStateOf<Shelf>(Shelf.Opening)
        private set
    private var known: Pair<Catalog, Map<String, ImageBitmap>>? = null
    private var knownAt = 0L

    init {
        open()
    }

    /** Checks the catalog again from the start. */
    fun open() {
        val before = shelf.list
        shelf = Shelf.Opening
        viewModelScope.launch {
            shelf = try {
                val found = withContext(Dispatchers.IO) { readCatalog(getApplication<Application>()) }
                known = found
                knownAt = System.currentTimeMillis()
                arrange(found)
            } catch (e: CatalogRefused) {
                known = null
                // A list that was fine before stays readable when only the connection is gone. After a refusal it doesn't.
                if (e.refusal == Refusal.UNREACHABLE) Shelf.Closed(e.refusal, before, knownAt) else Shelf.Closed(e.refusal)
            }
        }
    }

    /** Apps can come and go while the store is in the background. */
    fun lookAgain() {
        val found = known ?: return
        viewModelScope.launch { shelf = arrange(found) }
    }

    private suspend fun arrange(found: Pair<Catalog, Map<String, ImageBitmap>>): Shelf.Open {
        val (catalog, icons) = found
        val plan = choices.plan
        val apps = withContext(Dispatchers.IO) {
            val phone = readPhone(getApplication<Application>(), catalog.apps.filter { it.details != null }.map { it.id })
            shelve(catalog.apps, phone, plan, LocalDate.now())
        }
        return Shelf.Open(apps, catalog.featured, icons)
    }
}

private const val MAX_ICON = 262_144
private const val MAX_ICON_SIDE = 512

/** Reads the signed catalog that this preview carries inside itself. There is no server yet. */
internal fun readCatalog(app: Application): Pair<Catalog, Map<String, ImageBitmap>> {
    val source = AssetSource(app.assets, "catalog/files")
    val root = try {
        app.assets.open("catalog/trusted-root.json").use { it.readBytes() }
    } catch (e: IOException) {
        throw CatalogRefused(Refusal.INCOMPLETE, e)
    }
    // Every preview has new test keys, so its record can't follow on from the one before.
    val name = MessageDigest.getInstance("SHA-256").digest(root).take(8).joinToString("") { "%02x".format(it) }
    val records = File(app.noBackupFilesDir, "preview-catalog")
    records.listFiles()?.filter { it.name != name }?.forEach { it.deleteRecursively() }
    val catalog = CatalogTrust(File(records, name), String(root), source).refresh()
    val icons = catalog.apps.mapNotNull { entry -> entry.details?.let { readIcon(source, it.icon) }?.let { entry.id to it } }.toMap()
    return catalog to icons
}

/** An icon that is missing or damaged leaves a gap in the list. It never stops the store. */
private fun readIcon(source: CatalogSource, sha256: String): ImageBitmap? = try {
    val bytes = source.signedFile(sha256, "png", MAX_ICON)
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    if (size.outWidth !in 1..MAX_ICON_SIDE || size.outHeight !in 1..MAX_ICON_SIDE) null
    else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
} catch (_: IOException) {
    null
}

private class AssetSource(private val assets: AssetManager, private val folder: String) : CatalogSource {
    override fun read(name: String, limit: Int): ByteArray? = try {
        assets.open("$folder/$name").use { file ->
            // One byte more than allowed is enough to know that it's too long.
            val kept = ByteArrayOutputStream()
            val part = ByteArray(8192)
            while (kept.size() <= limit) {
                val count = file.read(part, 0, minOf(part.size, limit + 1 - kept.size()))
                if (count < 0) break
                kept.write(part, 0, count)
            }
            kept.toByteArray()
        }
    } catch (_: FileNotFoundException) {
        null
    }
}
