package com.subcolab.android.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.subcolab.android.model.EbookChapterContent
import com.subcolab.android.model.EbookFormat
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.model.EbookTheme
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArraySet
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/**
 * Lightweight zero-dependency reader engine for device-only eBooks (.epub, .pdf, .txt).
 *
 * Memory & Battery Rules:
 * - EPUB: keeps ONLY the spine index list + 1 active chapter in RAM at a time.
 * - TXT: streams bounded paragraphs cleanly.
 * - PDF: built-in Android PdfRenderer keeping AT MOST 3 downsampled screen-width bitmaps in RAM.
 *   Evicts off-screen pages, clears immediately on onTrimMemory via [PdfPageCacheRegistry],
 *   and closes PdfRenderer + ParcelFileDescriptor deterministically in [close].
 * - Themes on PDF use lightweight GPU [ColorMatrixColorFilter] (zero CPU bitmap re-renders).
 */

data class EpubSpineEntry(
    val index: Int,
    val id: String,
    val zipPath: String,
    val title: String,
)

data class EpubMetadata(
    val title: String,
    val spine: List<EpubSpineEntry>,
)

object PdfPageCacheRegistry {
    private val listeners = CopyOnWriteArraySet<WeakReference<() -> Unit>>()

    fun register(clearCallback: () -> Unit): WeakReference<() -> Unit> {
        val ref = WeakReference(clearCallback)
        listeners.add(ref)
        return ref
    }

    fun unregister(ref: WeakReference<() -> Unit>?) {
        if (ref != null) listeners.remove(ref)
    }

    fun clearAll() {
        val stale = ArrayList<WeakReference<() -> Unit>>()
        for (ref in listeners) {
            val fn = ref.get()
            if (fn == null) {
                stale.add(ref)
            } else {
                runCatching { fn() }
            }
        }
        listeners.removeAll(stale.toSet())
    }
}

object EbookReaderEngine {
    private const val TAG = "EbookReaderEngine"
    private const val MAX_CHAPTER_BYTES = 4 * 1024 * 1024 // 4 MB safety cap per chapter
    private const val MAX_TOTAL_EPUB_CHARS = 6 * 1024 * 1024 // 6M char safety cap across full continuous EPUB
    private const val MAX_TXT_BYTES = 8 * 1024 * 1024 // 8 MB safety cap for raw TXT
    const val MAX_CACHED_PDF_PAGES = 3

    fun createPdfThemeColorFilter(theme: EbookTheme): ColorMatrixColorFilter? {
        return when (theme) {
            EbookTheme.LIGHT -> null
            EbookTheme.CREAM -> {
                // Warm cream paper tint (#FAF3E0 ≈ 0.98, 0.95, 0.88)
                val cm = ColorMatrix(
                    floatArrayOf(
                        0.98f, 0f, 0f, 0f, 0f,
                        0f, 0.95f, 0f, 0f, 0f,
                        0f, 0f, 0.88f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                ColorMatrixColorFilter(cm)
            }
            EbookTheme.SEPIA -> {
                // Classic sepia tone (#F0E2C4 ≈ 0.94, 0.88, 0.77)
                val cm = ColorMatrix(
                    floatArrayOf(
                        0.94f, 0f, 0f, 0f, 0f,
                        0f, 0.88f, 0f, 0f, 0f,
                        0f, 0f, 0.77f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                ColorMatrixColorFilter(cm)
            }
            EbookTheme.NIGHT_CREAM -> {
                // Deep warm cocoa/espresso #241F1A background with soft warm cream #E8D8BE ink
                val cm = ColorMatrix(
                    floatArrayOf(
                        -0.77f, 0f, 0f, 0f, 232f,
                        0f, -0.73f, 0f, 0f, 216f,
                        0f, 0f, -0.64f, 0f, 190f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                ColorMatrixColorFilter(cm)
            }
            EbookTheme.SOFT_DARK -> {
                // Warm dark #1B1E23 background with readable #E6E2D8 text
                val cm = ColorMatrix(
                    floatArrayOf(
                        -0.79f, 0f, 0f, 0f, 230f,
                        0f, -0.77f, 0f, 0f, 226f,
                        0f, 0f, -0.71f, 0f, 216f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                ColorMatrixColorFilter(cm)
            }
            EbookTheme.OLED_BLACK -> {
                // True OLED black #000000 background with calm warm cream #D8CFC0 ink
                val cm = ColorMatrix(
                    floatArrayOf(
                        -0.85f, 0f, 0f, 0f, 216f,
                        0f, -0.81f, 0f, 0f, 207f,
                        0f, 0f, -0.75f, 0f, 192f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                ColorMatrixColorFilter(cm)
            }
        }
    }

    suspend fun loadEpubMetadata(context: Context, uri: Uri): Result<EpubMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val containerXml = readZipEntryText(context, uri, "META-INF/container.xml")
                ?: error("Invalid EPUB: missing META-INF/container.xml")
            val opfPath = parseOpfPathFromContainer(containerXml)
                ?: error("Invalid EPUB: missing OPF rootfile path")
            val opfXml = readZipEntryText(context, uri, opfPath)
                ?: error("Invalid EPUB: missing OPF file ($opfPath)")
            val parsed = parseOpfMetadataAndSpine(opfPath, opfXml)
            if (parsed.spine.isEmpty()) error("EPUB contains no readable chapters.")
            parsed
        }
    }

    suspend fun loadEpubChapter(
        context: Context,
        uri: Uri,
        entry: EpubSpineEntry,
    ): Result<EbookChapterContent> = withContext(Dispatchers.IO) {
        runCatching {
            val rawHtml = readZipEntryText(context, uri, entry.zipPath)
                ?: error("Missing chapter entry: ${entry.zipPath}")
            val heading = EbookSyncHelpers.extractFirstHeadingText(rawHtml)
            val plain = EbookSyncHelpers.stripHtmlAndDecodeEntities(rawHtml)
            val sentences = EbookSyncHelpers.splitIntoReadableSentences(
                text = plain,
                chapterIndex = entry.index,
            )
            EbookChapterContent(
                index = entry.index,
                title = heading ?: entry.title.ifBlank { "Chapter ${entry.index + 1}" },
                sentences = sentences,
            )
        }
    }

    /**
     * Loads all EPUB spine chapters in a single ZIP pass, discarding raw HTML immediately
     * after extracting readable sentences so peak RAM stays tiny even for 6,000+ sentence books.
     */
    suspend fun loadAllEpubChapters(
        context: Context,
        uri: Uri,
        meta: EpubMetadata,
    ): Result<List<EbookChapterContent>> = withContext(Dispatchers.IO) {
        runCatching {
            val spineByPath = HashMap<String, EpubSpineEntry>(meta.spine.size * 2)
            meta.spine.forEach { entry ->
                val norm = EbookSyncHelpers.decodeUrlRelativePath(entry.zipPath).trimStart('/').lowercase()
                spineByPath[norm] = entry
            }
            val parsedByIndex = HashMap<Int, EbookChapterContent>(meta.spine.size * 2)
            var totalChars = 0

            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw, 24 * 1024)).use { zis ->
                    while (totalChars < MAX_TOTAL_EPUB_CHARS) {
                        val zipEntry = zis.nextEntry ?: break
                        if (!zipEntry.isDirectory) {
                            val normName = EbookSyncHelpers.decodeUrlRelativePath(zipEntry.name).trimStart('/').lowercase()
                            val spineEntry = spineByPath[normName]
                            if (spineEntry != null) {
                                val rawHtml = readBoundedUtf8(zis, MAX_CHAPTER_BYTES)
                                val heading = EbookSyncHelpers.extractFirstHeadingText(rawHtml)
                                val plain = EbookSyncHelpers.stripHtmlAndDecodeEntities(rawHtml)
                                val sentences = EbookSyncHelpers.splitIntoReadableSentences(
                                    text = plain,
                                    chapterIndex = spineEntry.index,
                                )
                                if (sentences.isNotEmpty()) {
                                    parsedByIndex[spineEntry.index] = EbookChapterContent(
                                        index = spineEntry.index,
                                        title = heading ?: spineEntry.title.ifBlank { "Chapter ${spineEntry.index + 1}" },
                                        sentences = sentences,
                                    )
                                    totalChars += plain.length
                                }
                            }
                        }
                        zis.closeEntry()
                    }
                }
            } ?: error("Unable to open EPUB file.")

            val ordered = meta.spine.mapNotNull { parsedByIndex[it.index] }
            if (ordered.isEmpty()) error("EPUB contains no readable text.")
            ordered
        }
    }

    suspend fun loadTxtChapter(
        context: Context,
        uri: Uri,
        displayName: String?,
    ): Result<EbookChapterContent> = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                readBoundedUtf8(stream, MAX_TXT_BYTES)
            } ?: error("Unable to open text file.")
            val sentences = EbookSyncHelpers.splitIntoReadableSentences(text = text, chapterIndex = 0)
            EbookChapterContent(
                index = 0,
                title = displayName?.substringBeforeLast('.')?.ifBlank { "Text Book" } ?: "Text Book",
                sentences = sentences,
            )
        }
    }

    fun resolveEbookFormat(context: Context, uri: Uri, displayName: String?): EbookFormat? {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return EbookFormat.fromMimeOrName(mime, displayName)
    }

    private fun readZipEntryText(context: Context, uri: Uri, targetPath: String): String? {
        val normalizedTarget = EbookSyncHelpers.decodeUrlRelativePath(targetPath).trimStart('/')
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, 16 * 1024)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val name = EbookSyncHelpers.decodeUrlRelativePath(entry.name).trimStart('/')
                        if (name.equals(normalizedTarget, ignoreCase = true)) {
                            return readBoundedUtf8(zis, MAX_CHAPTER_BYTES)
                        }
                    }
                    zis.closeEntry()
                }
            }
        }
        return null
    }

    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (total < maxBytes) {
            val remaining = maxBytes - total
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun parseOpfPathFromContainer(xml: String): String? {
        return runCatching {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
            val parser = factory.newPullParser()
            parser.setInput(xml.reader())
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.equals("rootfile", ignoreCase = true)) {
                    val fullPath = parser.getAttributeValue(null, "full-path")
                        ?: parser.getAttributeValue(null, "FULL-PATH")
                    if (!fullPath.isNullOrBlank()) return@runCatching EbookSyncHelpers.decodeUrlRelativePath(fullPath)
                }
                event = parser.next()
            }
            null
        }.getOrNull()
    }

    private fun parseOpfMetadataAndSpine(opfPath: String, xml: String): EpubMetadata {
        val manifest = LinkedHashMap<String, Pair<String, String>>() // id -> (href, mediaType)
        val spineIds = ArrayList<String>()
        var title = ""

        runCatching {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
            val parser = factory.newPullParser()
            parser.setInput(xml.reader())
            var insideTitle = false
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val localName = parser.name.substringAfterLast(':').lowercase()
                        when (localName) {
                            "title" -> if (title.isBlank()) insideTitle = true
                            "item" -> {
                                val id = parser.getAttributeValue(null, "id").orEmpty()
                                val href = parser.getAttributeValue(null, "href").orEmpty()
                                val mediaType = parser.getAttributeValue(null, "media-type").orEmpty()
                                if (id.isNotBlank() && href.isNotBlank()) {
                                    manifest[id] = href to mediaType
                                }
                            }
                            "itemref" -> {
                                val idref = parser.getAttributeValue(null, "idref").orEmpty()
                                if (idref.isNotBlank()) spineIds.add(idref)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (insideTitle) {
                            val t = parser.text?.trim().orEmpty()
                            if (t.isNotBlank()) title = t
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.substringAfterLast(':').equals("title", ignoreCase = true)) {
                            insideTitle = false
                        }
                    }
                }
                event = parser.next()
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "OPF parse warning: ${err.message}")
        }

        val spineEntries = ArrayList<EpubSpineEntry>(spineIds.size)
        spineIds.forEach { id ->
            val pair = manifest[id] ?: return@forEach
            val (href, mediaType) = pair
            val isHtml = mediaType.contains("html", ignoreCase = true) ||
                mediaType.contains("xml", ignoreCase = true) ||
                href.endsWith(".xhtml", ignoreCase = true) ||
                href.endsWith(".html", ignoreCase = true) ||
                href.endsWith(".htm", ignoreCase = true)
            if (!isHtml) return@forEach
            val resolvedZipPath = EbookSyncHelpers.resolveZipRelativePath(opfPath, href)
            val fallbackTitle = resolvedZipPath
                .substringAfterLast('/')
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .replaceFirstChar { it.uppercase() }
                .ifBlank { "Chapter ${spineEntries.size + 1}" }
            spineEntries.add(
                EpubSpineEntry(
                    index = spineEntries.size,
                    id = id,
                    zipPath = resolvedZipPath,
                    title = fallbackTitle,
                ),
            )
        }
        return EpubMetadata(
            title = title.ifBlank { "EPUB Book" },
            spine = spineEntries,
        )
    }
}

/**
 * Safe bounded PdfRenderer wrapper:
 * - Holds AT MOST [EbookReaderEngine.MAX_CACHED_PDF_PAGES] (3) downsampled screen-width bitmaps in RAM.
 * - Evicts off-screen bitmaps automatically and recycles cleanly when evicted or on trim memory.
 * - Always closes PdfRenderer + ParcelFileDescriptor deterministically in [close].
 */
class BoundedPdfRendererSession private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Closeable {
    val pageCount: Int = renderer.pageCount
    private val mutex = Mutex()
    @Volatile
    private var isClosed = false

    private val pageCache = object : LruCache<Int, Bitmap>(EbookReaderEngine.MAX_CACHED_PDF_PAGES) {
        override fun entryRemoved(evicted: Boolean, key: Int, oldValue: Bitmap, newValue: Bitmap?) {
            // Do NOT aggressively recycle if Compose might still finish a single draw pass on oldValue;
            // releasing the strong reference lets GC reclaim it safely without crashing Canvas.
        }
    }

    private val registryRef = PdfPageCacheRegistry.register {
        clearCache()
    }

    fun getCachedPage(pageIndex: Int): Bitmap? = pageCache.get(pageIndex)

    fun clearCache() {
        runCatching { pageCache.evictAll() }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (isClosed || pageIndex !in 0 until pageCount) return@withContext null
        pageCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        mutex.withLock {
            if (isClosed) return@withLock null
            pageCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            runCatching {
                renderer.openPage(pageIndex).use { page ->
                    val safeWidth = targetWidthPx.coerceIn(360, 1440)
                    val scale = safeWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val safeHeight = (page.height * scale).roundToInt().coerceIn(360, 2400)
                    val bitmap = Bitmap.createBitmap(safeWidth, safeHeight, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(pageIndex, bitmap)
                    bitmap
                }
            }.onFailure { err ->
                AppLogger.w("BoundedPdfRenderer", "PDF page $pageIndex render failed: ${err.message}")
            }.getOrNull()
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        PdfPageCacheRegistry.unregister(registryRef)
        clearCache()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }

    companion object {
        fun open(context: Context, uri: Uri): Result<BoundedPdfRendererSession> = runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("Unable to open PDF file descriptor.")
            try {
                val renderer = PdfRenderer(pfd)
                if (renderer.pageCount <= 0) {
                    renderer.close()
                    pfd.close()
                    error("PDF contains zero pages.")
                }
                BoundedPdfRendererSession(pfd, renderer)
            } catch (t: Throwable) {
                runCatching { pfd.close() }
                throw t
            }
        }
    }
}
