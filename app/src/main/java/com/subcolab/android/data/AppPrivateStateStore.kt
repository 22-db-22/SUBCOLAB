package com.subcolab.android.data

import android.content.Context
import com.subcolab.android.model.AudiobookChapter
import com.subcolab.android.model.AudiobookEngineHelpers
import com.subcolab.android.model.AudiobookEntry
import com.subcolab.android.model.AudiobookSettingsState
import com.subcolab.android.model.AudiobookStatsState
import com.subcolab.android.model.AudioMetadataOverride
import com.subcolab.android.model.AudioTrackItem
import com.subcolab.android.model.BackupPlaylistEntry
import com.subcolab.android.model.BackupUiPreferences
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.GeminiModelCooldown
import com.subcolab.android.model.GeminiRegistryCache
import com.subcolab.android.model.LibraryLayoutBackup
import com.subcolab.android.model.LibraryLayoutBackupCodec
import com.subcolab.android.model.LibraryLayoutImportSummary
import com.subcolab.android.model.LibraryPrefsState
import com.subcolab.android.model.ListeningHistoryEntry
import com.subcolab.android.model.ListeningHistoryReason
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.model.PodcastResumeState
import com.subcolab.android.model.PortableItemHint
import com.subcolab.android.util.CoverTintCache
import com.subcolab.android.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File

/**
 * Persists internal app state strictly inside app-private storage (context.filesDir/.subcolab_data)
 * with .nomedia protection so zero non-media files appear in Android File Managers or Recent Files.
 */
class AppPrivateStateStore(private val context: Context) {

    companion object {
        private const val TAG = "AppPrivateStateStore"
        private const val PRIVATE_ROOT = ".subcolab_data"
        private const val LIBRARY_PREFS_FILE = "library_prefs.json"
        private const val GEMINI_REGISTRY_FILE = "gemini_registry.json"
        const val PODCAST_RESUME_MIN_MS = 2_000L
        const val PODCAST_RESUME_MIN_REMAINING_MS = 10_000L
        const val PODCAST_COMPLETE_THRESHOLD = 0.98f
        const val VIDEO_PODCAST_KEY_PREFIX = "vpack:"

        fun videoPodcastKeyForPack(packId: String): String =
            "$VIDEO_PODCAST_KEY_PREFIX${packId.trim()}"

        fun buildVideoPackMatchKeys(packId: String): Set<String> {
            val clean = packId.trim()
            if (clean.isEmpty()) return emptySet()
            return linkedSetOf(videoPodcastKeyForPack(clean), "pack:$clean")
        }

        fun canonicalPodcastFolderKey(track: AudioTrackItem): String {
            return if (track.isVideo && !track.packId.isNullOrBlank()) {
                videoPodcastKeyForPack(track.packId)
            } else {
                track.id.trim()
            }
        }

        fun privateRootDir(context: Context): File =
            File(context.filesDir, PRIVATE_ROOT).apply {
                mkdirs()
                ensureNomedia(this)
            }

        fun ensureNomedia(dir: File) {
            if (!dir.exists()) dir.mkdirs()
            val nomedia = File(dir, ".nomedia")
            if (!nomedia.exists()) {
                runCatching { nomedia.createNewFile() }
            }
        }

        fun canonicalFileKey(pathOrName: String?, sizeBytes: Long): String? {
            val baseName = pathOrName
                ?.substringAfterLast('/')
                ?.substringAfterLast('\\')
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }
                ?: return null
            return if (sizeBytes > 0L) "$baseName|$sizeBytes" else baseName
        }

        fun stemDurationKey(titleOrName: String?, durationMs: Long): String? {
            val stem = titleOrName
                ?.substringAfterLast('/')
                ?.substringAfterLast('\\')
                ?.substringBeforeLast('.')
                ?.lowercase()
                ?.replace(Regex("[^\\p{L}\\p{N}]+"), "")
                ?.takeIf { it.length >= 2 }
                ?: return null
            if (durationMs <= 0L) return null
            return "$stem|${durationMs / 1000L}"
        }

        fun buildTrackMatchKeys(
            trackId: String,
            uriString: String,
            filePath: String? = null,
            title: String? = null,
            durationMs: Long = 0L,
            packId: String? = null,
            fileSizeBytes: Long = 0L,
        ): Set<String> {
            val out = LinkedHashSet<String>()
            trackId.trim().takeIf { it.isNotEmpty() }?.let { out.add("id:$it") }
            packId?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add("pack:$it") }
            uriString.trim().takeIf { it.isNotEmpty() }?.let { out.add("uri:$it") }
            val actualSize = if (fileSizeBytes > 0L) {
                fileSizeBytes
            } else {
                filePath?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L
            }
            canonicalFileKey(filePath ?: uriString, actualSize)?.let { out.add("canon:$it") }
            stemDurationKey(title ?: filePath, durationMs)?.let { out.add("stemdur:$it") }
            return out
        }

        fun buildTrackMatchKeys(track: AudioTrackItem): Set<String> {
            return if (track.matchKeys.isNotEmpty()) {
                track.matchKeys
            } else {
                buildTrackMatchKeys(
                    trackId = track.id,
                    uriString = track.uriString,
                    filePath = track.filePath,
                    title = track.title,
                    durationMs = track.durationMs,
                    packId = track.packId,
                )
            }
        }

        /**
         * Returns the resume position if meaningful (>=2s played, >=10s left, <98% complete), else 0L.
         */
        fun resolveValidResumePositionMs(positionMs: Long, durationMs: Long): Long {
            if (positionMs < PODCAST_RESUME_MIN_MS) return 0L
            if (durationMs <= 0L) return positionMs
            val remaining = durationMs - positionMs
            val ratio = positionMs.toFloat() / durationMs.toFloat()
            return if (remaining >= PODCAST_RESUME_MIN_REMAINING_MS && ratio < PODCAST_COMPLETE_THRESHOLD) {
                positionMs
            } else {
                0L
            }
        }

        fun primaryStableKey(keys: Set<String>): String? {
            if (keys.isEmpty()) return null
            return keys.firstOrNull { it.startsWith("pack:") }
                ?: keys.firstOrNull { it.startsWith("canon:") }
                ?: keys.firstOrNull { it.startsWith("id:") }
                ?: keys.firstOrNull { it.startsWith("uri:") }
                ?: keys.first()
        }
    }

    private val lock = Any()
    private val diskWriteLock = Any()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    val privateRootDir: File by lazy {
        File(context.filesDir, PRIVATE_ROOT).apply {
            mkdirs()
            ensureNoMediaFile(this)
        }
    }

    val lyricsCacheDir: File by lazy {
        File(privateRootDir, "lyrics_cache").apply {
            mkdirs()
            ensureNoMediaFile(this)
        }
    }

    val sharedMediaDir: File by lazy {
        File(privateRootDir, "shared_media").apply {
            mkdirs()
            ensureNoMediaFile(this)
        }
    }

    private val libraryPrefsFile: File
        get() = File(privateRootDir, LIBRARY_PREFS_FILE)

    private val geminiRegistryFile: File
        get() = File(privateRootDir, GEMINI_REGISTRY_FILE)

    private val _libraryPrefs = MutableStateFlow(loadLibraryPrefs())
    val libraryPrefs: StateFlow<LibraryPrefsState> = _libraryPrefs.asStateFlow()

    private val _geminiRegistry = MutableStateFlow(loadGeminiRegistry())
    val geminiRegistry: StateFlow<GeminiRegistryCache> = _geminiRegistry.asStateFlow()

    init {
        ensurePrivateMediaIsolation()
    }

    fun ensurePrivateMediaIsolation() {
        runCatching {
            ensureNoMediaFile(privateRootDir)
            ensureNoMediaFile(lyricsCacheDir)
            ensureNoMediaFile(sharedMediaDir)
            ensureNoMediaFile(File(context.filesDir, "thumbs"))
            ensureNoMediaFile(File(context.filesDir, "packs"))
            ensureNoMediaFile(context.cacheDir)
            // Migrate legacy filesDir/lyrics_cache cleanly into .subcolab_data/lyrics_cache
            val legacyCache = File(context.filesDir, "lyrics_cache")
            if (legacyCache.exists() && legacyCache.isDirectory) {
                legacyCache.listFiles()?.forEach { child ->
                    if (child.isFile) {
                        val dest = File(lyricsCacheDir, child.name)
                        if (!dest.exists()) {
                            runCatching { child.copyTo(dest, overwrite = false) }
                        }
                        runCatching { child.delete() }
                    }
                }
                if (legacyCache.listFiles().isNullOrEmpty()) {
                    runCatching { legacyCache.delete() }
                }
            }
        }
    }

    private fun ensureNoMediaFile(dir: File) {
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
    }

    private fun loadLibraryPrefs(): LibraryPrefsState {
        return synchronized(lock) {
            runCatching {
                if (!libraryPrefsFile.exists()) return@runCatching LibraryPrefsState()
                val decoded = json.decodeFromString<LibraryPrefsState>(libraryPrefsFile.readText(Charsets.UTF_8))
                com.subcolab.android.model.ItemStatePurgeHelper.dedupeAndPruneFolders(decoded, knownPackIds = null)
            }.onFailure { err ->
                AppLogger.w(TAG, "Failed loading library prefs: ${err.message}")
            }.getOrDefault(LibraryPrefsState())
        }
    }

    private fun saveLibraryPrefs(state: LibraryPrefsState) {
        _libraryPrefs.value = state
        persistScope.launch {
            writeLibraryPrefsToDisk(_libraryPrefs.value)
        }
    }

    fun flushLibraryPrefsBlocking() {
        val snapshot = synchronized(lock) { _libraryPrefs.value }
        writeLibraryPrefsToDisk(snapshot)
    }

    private fun writeLibraryPrefsToDisk(state: LibraryPrefsState) {
        synchronized(diskWriteLock) {
            runCatching {
                privateRootDir.mkdirs()
                val tmp = File(privateRootDir, "$LIBRARY_PREFS_FILE.tmp")
                tmp.writeText(json.encodeToString(state), Charsets.UTF_8)
                if (!tmp.renameTo(libraryPrefsFile)) {
                    tmp.copyTo(libraryPrefsFile, overwrite = true)
                    tmp.delete()
                }
            }.onFailure { err ->
                AppLogger.w(TAG, "Failed saving library prefs: ${err.message}")
            }
        }
    }

    private fun updateLibraryPrefs(transform: (LibraryPrefsState) -> LibraryPrefsState) {
        synchronized(lock) {
            val current = _libraryPrefs.value
            val next = transform(current)
            if (next != current) {
                saveLibraryPrefs(next)
            }
        }
    }

    fun isTrackPodcast(keys: Set<String>): Boolean {
        val podKeys = _libraryPrefs.value.podcastKeys
        return keys.any { it in podKeys }
    }

    fun isTrackHidden(keys: Set<String>): Boolean {
        val hidKeys = _libraryPrefs.value.hiddenAudioKeys
        return keys.any { it in hidKeys }
    }

    fun setTrackPodcast(track: AudioTrackItem, isPodcast: Boolean) {
        if (track.isVideo && !track.packId.isNullOrBlank()) {
            setVideoPackPodcast(track.packId, isPodcast)
            return
        }
        val keys = buildTrackMatchKeys(track)
        if (keys.isEmpty()) return
        updateLibraryPrefs { cur ->
            val nextPods = cur.podcastKeys.toMutableSet()
            if (isPodcast) {
                nextPods.addAll(keys)
            } else {
                nextPods.removeAll(keys)
            }
            cur.copy(podcastKeys = nextPods)
        }
    }

    fun isVideoPackPodcast(packId: String): Boolean {
        val clean = packId.trim()
        if (clean.isEmpty()) return false
        return videoPodcastKeyForPack(clean) in _libraryPrefs.value.podcastKeys
    }

    fun setVideoPackPodcast(packId: String, isPodcast: Boolean) {
        val clean = packId.trim()
        if (clean.isEmpty()) return
        val key = videoPodcastKeyForPack(clean)
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextPods = cur.podcastKeys.toMutableSet()
            if (isPodcast) {
                nextPods.add(key)
                // Virtual move to Podcasts: remove from videoFolders without touching files on disk
                val nextVideoFolders = cur.videoFolders.map { folder ->
                    if (clean in folder.itemKeys) {
                        folder.copy(itemKeys = folder.itemKeys.filterNot { it == clean }, updatedAtMs = now)
                    } else folder
                }
                cur.copy(podcastKeys = nextPods, videoFolders = nextVideoFolders)
            } else {
                nextPods.remove(key)
                // Virtual move back to Videos: remove from all podcastFolders without touching files on disk
                val nextPodcastFolders = cur.podcastFolders.map { folder ->
                    if (key in folder.itemKeys) {
                        folder.copy(itemKeys = folder.itemKeys.filterNot { it == key }, updatedAtMs = now)
                    } else folder
                }
                cur.copy(podcastKeys = nextPods, podcastFolders = nextPodcastFolders)
            }
        }
    }

    fun hideAudioTrack(track: AudioTrackItem) {
        val keys = buildTrackMatchKeys(track)
        if (keys.isEmpty()) return
        updateLibraryPrefs { cur ->
            val nextHidden = cur.hiddenAudioKeys.toMutableSet()
            nextHidden.addAll(keys)
            cur.copy(hiddenAudioKeys = nextHidden)
        }
    }

    fun unhideAudioMatching(keys: Set<String>) {
        if (keys.isEmpty()) return
        updateLibraryPrefs { cur ->
            if (cur.hiddenAudioKeys.none { it in keys }) return@updateLibraryPrefs cur
            val nextHidden = cur.hiddenAudioKeys.toMutableSet()
            nextHidden.removeAll(keys)
            cur.copy(hiddenAudioKeys = nextHidden)
        }
    }

    /**
     * Atomically purges ALL saved metadata, folder memberships, resume timestamps, recent history,
     * metadata overrides, and cold-launch last-playing pointer matching the deleted item/pack.
     */
    fun purgeItemState(
        targetIds: Set<String>,
        targetMatchKeys: Set<String>,
        targetFolderKeys: Set<String> = emptySet(),
        clearHiddenKeys: Boolean = false,
    ) {
        if (targetIds.isEmpty() && targetMatchKeys.isEmpty() && targetFolderKeys.isEmpty()) return
        updateLibraryPrefs { cur ->
            com.subcolab.android.model.ItemStatePurgeHelper.purgeFromLibraryPrefs(
                prefs = cur,
                targetIds = targetIds,
                targetMatchKeys = targetMatchKeys,
                targetFolderKeys = targetFolderKeys,
                clearHiddenKeys = clearHiddenKeys,
            )
        }
    }

    /**
     * Clears hidden flags plus any stale resume/recent/metadata flags when the user explicitly
     * re-imports a file via `+` so it starts fresh with 0ms resume and no ghost state.
     */
    fun clearItemStateForReimport(
        targetIds: Set<String>,
        targetMatchKeys: Set<String>,
        targetFolderKeys: Set<String> = emptySet(),
    ) {
        purgeItemState(
            targetIds = targetIds,
            targetMatchKeys = targetMatchKeys,
            targetFolderKeys = targetFolderKeys,
            clearHiddenKeys = true,
        )
    }

    /**
     * Startup migration pass removing exact duplicate keys inside saved folders and pruning
     * orphaned pack IDs whose owning pack was already deleted (never touches user files or unmounted SAF items).
     */
    fun dedupeAndPruneFoldersOnStartup(knownPackIds: Set<String>?) {
        updateLibraryPrefs { cur ->
            com.subcolab.android.model.ItemStatePurgeHelper.dedupeAndPruneFolders(cur, knownPackIds)
        }
    }

    fun unhideAllAudioTracks(): Int {
        var clearedCount = 0
        updateLibraryPrefs { cur ->
            if (cur.hiddenAudioKeys.isEmpty()) return@updateLibraryPrefs cur
            clearedCount = cur.hiddenAudioKeys.size
            cur.copy(hiddenAudioKeys = emptySet())
        }
        return clearedCount
    }

    fun setTrackMetadataOverride(
        track: AudioTrackItem,
        override: AudioMetadataOverride,
        updatedUriString: String? = null,
    ) {
        val stableKeys = LinkedHashSet<String>()
        track.packId?.trim()?.takeIf { it.isNotEmpty() }?.let { stableKeys.add("pack:$it") }
        track.id.trim().takeIf { it.isNotEmpty() }?.let { stableKeys.add("id:$it") }
        track.uriString.trim().takeIf { it.isNotEmpty() }?.let { stableKeys.add("uri:$it") }
        updatedUriString?.trim()?.takeIf { it.isNotEmpty() && it != track.uriString }?.let { nextUri ->
            stableKeys.add("uri:$nextUri")
            if (track.packId.isNullOrBlank()) {
                stableKeys.add("id:local:${nextUri.hashCode().toUInt().toString(16)}")
            }
        }
        if (stableKeys.isEmpty()) return
        updateLibraryPrefs { cur ->
            val nextMap = cur.metadataOverrides.toMutableMap()
            for (k in stableKeys) {
                nextMap[k] = override
            }
            cur.copy(metadataOverrides = nextMap)
        }
    }

    fun getPodcastResume(keys: Set<String>): PodcastResumeState? {
        val map = _libraryPrefs.value.podcastResume
        return keys.firstNotNullOfOrNull { map[it] }
    }

    fun touchPodcastPlayed(keys: Set<String>, durationMs: Long) {
        if (keys.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextMap = cur.podcastResume.toMutableMap()
            val existing = keys.firstNotNullOfOrNull { nextMap[it] }
            val canonicalKey = primaryStableKey(keys) ?: return@updateLibraryPrefs cur
            keys.forEach { nextMap.remove(it) }
            nextMap[canonicalKey] = PodcastResumeState(
                positionMs = existing?.positionMs ?: 0L,
                durationMs = maxOf(existing?.durationMs ?: 0L, durationMs.coerceAtLeast(0L)),
                updatedAtMs = now,
                completed = existing?.completed ?: false,
            )
            trimPodcastResumeMap(nextMap)
            cur.copy(podcastResume = nextMap)
        }
    }

    fun savePodcastResume(keys: Set<String>, positionMs: Long, durationMs: Long) {
        if (keys.isEmpty()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(0L)
        val isCompletedPos = safeDur > 0L && (
            (safePos.toFloat() / safeDur.toFloat()) >= PODCAST_COMPLETE_THRESHOLD ||
                (safeDur > 30_000L && (safeDur - safePos) < PODCAST_RESUME_MIN_REMAINING_MS)
            )
        val validPos = resolveValidResumePositionMs(safePos, safeDur)
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextMap = cur.podcastResume.toMutableMap()
            val existing = keys.firstNotNullOfOrNull { nextMap[it] }
            val canonicalKey = primaryStableKey(keys) ?: return@updateLibraryPrefs cur
            keys.forEach { nextMap.remove(it) }
            if (isCompletedPos) {
                nextMap[canonicalKey] = PodcastResumeState(
                    positionMs = 0L,
                    durationMs = safeDur,
                    updatedAtMs = now,
                    completed = true,
                )
            } else if (validPos > 0L) {
                nextMap[canonicalKey] = PodcastResumeState(
                    positionMs = validPos,
                    durationMs = maxOf(existing?.durationMs ?: 0L, safeDur),
                    updatedAtMs = now,
                    completed = false,
                )
            } else if (existing != null) {
                nextMap[canonicalKey] = existing.copy(
                    durationMs = maxOf(existing.durationMs, safeDur),
                    updatedAtMs = now,
                )
            }
            trimPodcastResumeMap(nextMap)
            cur.copy(podcastResume = nextMap)
        }
    }

    fun markPodcastCompleted(keys: Set<String>, durationMs: Long) {
        if (keys.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextMap = cur.podcastResume.toMutableMap()
            val existing = keys.firstNotNullOfOrNull { nextMap[it] }
            val canonicalKey = primaryStableKey(keys) ?: return@updateLibraryPrefs cur
            keys.forEach { nextMap.remove(it) }
            nextMap[canonicalKey] = PodcastResumeState(
                positionMs = 0L,
                durationMs = maxOf(existing?.durationMs ?: 0L, durationMs.coerceAtLeast(0L)),
                updatedAtMs = now,
                completed = true,
            )
            trimPodcastResumeMap(nextMap)
            cur.copy(podcastResume = nextMap)
        }
    }

    fun resetPodcastProgress(keys: Set<String>) {
        if (keys.isEmpty()) return
        updateLibraryPrefs { cur ->
            if (keys.none { it in cur.podcastResume }) return@updateLibraryPrefs cur
            val nextMap = cur.podcastResume.toMutableMap()
            keys.forEach { nextMap.remove(it) }
            cur.copy(podcastResume = nextMap)
        }
    }

    fun recordTrackPlayed(track: AudioTrackItem) {
        val keys = buildTrackMatchKeys(track)
        val canonical = primaryStableKey(keys) ?: return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextRecent = cur.recentTracks.toMutableMap()
            keys.forEach { nextRecent.remove(it) }
            nextRecent[canonical] = now
            if (nextRecent.size > 200) {
                val oldest = nextRecent.entries.sortedBy { it.value }.take(nextRecent.size - 160)
                oldest.forEach { nextRecent.remove(it.key) }
            }
            val nextRemoved = cur.removedRecentKeys.toMutableSet()
            nextRemoved.removeAll(keys)
            cur.copy(
                recentTracks = nextRecent,
                removedRecentKeys = nextRemoved,
            )
        }
    }

    fun removeTrackFromRecent(track: AudioTrackItem) {
        val keys = buildTrackMatchKeys(track)
        if (keys.isEmpty()) return
        updateLibraryPrefs { cur ->
            val nextRecent = cur.recentTracks.toMutableMap()
            keys.forEach { nextRecent.remove(it) }
            val nextRemoved = (cur.removedRecentKeys + keys).toList().takeLast(400).toSet()
            cur.copy(
                recentTracks = nextRecent,
                removedRecentKeys = nextRemoved,
            )
        }
    }

    fun setPodcastPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        updateLibraryPrefs { cur ->
            if (kotlin.math.abs(cur.podcastPlaybackSpeed - clamped) < 0.01f) cur
            else cur.copy(podcastPlaybackSpeed = clamped)
        }
    }

    fun setMusicPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        updateLibraryPrefs { cur ->
            if (kotlin.math.abs(cur.musicPlaybackSpeed - clamped) < 0.01f) cur
            else cur.copy(musicPlaybackSpeed = clamped)
        }
    }

    fun setTranscriptFontFamily(fontFamily: com.subcolab.android.model.TranscriptFontFamily) {
        updateLibraryPrefs { cur ->
            if (cur.transcriptFontFamily == fontFamily) cur
            else cur.copy(transcriptFontFamily = fontFamily)
        }
    }

    fun setTranscriptTextSizeSp(sizeSp: Int) {
        val clamped = com.subcolab.android.model.TranscriptHelpers.clampTextSizeSp(sizeSp)
        updateLibraryPrefs { cur ->
            if (cur.transcriptTextSizeSp == clamped) cur
            else cur.copy(transcriptTextSizeSp = clamped)
        }
    }

    fun createPodcastFolder(
        name: String,
        initialItemKeys: List<String> = emptyList(),
        parentFolderId: String? = null,
    ): PodcastFolder? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val now = System.currentTimeMillis()
        val dedupedKeys = initialItemKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        var created: PodcastFolder? = null
        updateLibraryPrefs { cur ->
            val validParent = parentFolderId?.takeIf { pid -> cur.podcastFolders.any { it.id == pid } }
            val folder = PodcastFolder(
                id = "pfolder_${now}_${(Math.random() * 1_000_000).toInt()}",
                name = trimmed,
                itemKeys = dedupedKeys,
                parentFolderId = validParent,
                createdAtMs = now,
                updatedAtMs = now,
            )
            created = folder
            cur.copy(podcastFolders = cur.podcastFolders + folder)
        }
        return created
    }

    fun renamePodcastFolder(folderId: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        var changed = false
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.podcastFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.podcastFolders[idx]
            if (existing.name == trimmed) return@updateLibraryPrefs cur
            val next = cur.podcastFolders.toMutableList()
            next[idx] = existing.copy(name = trimmed, updatedAtMs = now)
            changed = true
            cur.copy(podcastFolders = next)
        }
        return changed
    }

    fun movePodcastFolder(folderId: String, targetParentId: String?): Boolean {
        var moved = false
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val next = com.subcolab.android.model.MediaFolderTree.moveFolder(
                folders = cur.podcastFolders,
                folderId = folderId,
                targetParentId = targetParentId,
                nowMs = now,
            )
            if (next === cur.podcastFolders) return@updateLibraryPrefs cur
            moved = true
            cur.copy(podcastFolders = next)
        }
        return moved
    }

    fun deletePodcastFolder(folderId: String) {
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val next = com.subcolab.android.model.MediaFolderTree.deleteFolderReparenting(
                folders = cur.podcastFolders,
                folderId = folderId,
                nowMs = now,
            )
            if (next.size == cur.podcastFolders.size) return@updateLibraryPrefs cur
            cur.copy(podcastFolders = next)
        }
    }

    fun addItemsToPodcastFolder(folderId: String, itemKeys: List<String>) {
        val cleanKeys = itemKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanKeys.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.podcastFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.podcastFolders[idx]
            val merged = (existing.itemKeys + cleanKeys).distinct()
            if (merged.size == existing.itemKeys.size) return@updateLibraryPrefs cur
            val next = cur.podcastFolders.toMutableList()
            next[idx] = existing.copy(itemKeys = merged, updatedAtMs = now)
            cur.copy(podcastFolders = next)
        }
    }

    fun removeItemFromPodcastFolder(folderId: String, itemKey: String) {
        val clean = itemKey.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.podcastFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.podcastFolders[idx]
            val filtered = existing.itemKeys.filterNot { it == clean }
            if (filtered.size == existing.itemKeys.size) return@updateLibraryPrefs cur
            val next = cur.podcastFolders.toMutableList()
            next[idx] = existing.copy(itemKeys = filtered, updatedAtMs = now)
            cur.copy(podcastFolders = next)
        }
    }

    fun setItemPodcastFolders(itemKey: String, folderIds: Set<String>) {
        val clean = itemKey.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            var changed = false
            val next = cur.podcastFolders.map { folder ->
                val shouldContain = folder.id in folderIds
                val alreadyContains = clean in folder.itemKeys
                when {
                    shouldContain && !alreadyContains -> {
                        changed = true
                        folder.copy(itemKeys = (folder.itemKeys + clean).distinct(), updatedAtMs = now)
                    }
                    !shouldContain && alreadyContains -> {
                        changed = true
                        folder.copy(itemKeys = folder.itemKeys.filterNot { it == clean }.distinct(), updatedAtMs = now)
                    }
                    else -> {
                        val deduped = folder.itemKeys.distinct()
                        if (deduped.size != folder.itemKeys.size) {
                            changed = true
                            folder.copy(itemKeys = deduped, updatedAtMs = now)
                        } else folder
                    }
                }
            }
            if (!changed) cur else cur.copy(podcastFolders = next)
        }
    }

    fun reorderPodcastFolderItems(folderId: String, orderedKeys: List<String>) {
        val clean = orderedKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.podcastFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.podcastFolders[idx]
            if (existing.itemKeys == clean) return@updateLibraryPrefs cur
            val next = cur.podcastFolders.toMutableList()
            next[idx] = existing.copy(itemKeys = clean, updatedAtMs = now)
            cur.copy(podcastFolders = next)
        }
    }

    // ---- Virtual Nested Video Folders (decoupled from disk scans) ----

    fun createVideoFolder(
        name: String,
        initialItemKeys: List<String> = emptyList(),
        parentFolderId: String? = null,
    ): PodcastFolder? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val now = System.currentTimeMillis()
        val dedupedKeys = initialItemKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        var created: PodcastFolder? = null
        updateLibraryPrefs { cur ->
            val validParent = parentFolderId?.takeIf { pid -> cur.videoFolders.any { it.id == pid } }
            val folder = PodcastFolder(
                id = "vfolder_${now}_${(Math.random() * 1_000_000).toInt()}",
                name = trimmed,
                itemKeys = dedupedKeys,
                parentFolderId = validParent,
                createdAtMs = now,
                updatedAtMs = now,
            )
            created = folder
            cur.copy(videoFolders = cur.videoFolders + folder)
        }
        return created
    }

    fun renameVideoFolder(folderId: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        var changed = false
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.videoFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.videoFolders[idx]
            if (existing.name == trimmed) return@updateLibraryPrefs cur
            val next = cur.videoFolders.toMutableList()
            next[idx] = existing.copy(name = trimmed, updatedAtMs = now)
            changed = true
            cur.copy(videoFolders = next)
        }
        return changed
    }

    fun moveVideoFolder(folderId: String, targetParentId: String?): Boolean {
        var moved = false
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val next = com.subcolab.android.model.MediaFolderTree.moveFolder(
                folders = cur.videoFolders,
                folderId = folderId,
                targetParentId = targetParentId,
                nowMs = now,
            )
            if (next === cur.videoFolders) return@updateLibraryPrefs cur
            moved = true
            cur.copy(videoFolders = next)
        }
        return moved
    }

    fun deleteVideoFolder(folderId: String) {
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val next = com.subcolab.android.model.MediaFolderTree.deleteFolderReparenting(
                folders = cur.videoFolders,
                folderId = folderId,
                nowMs = now,
            )
            if (next.size == cur.videoFolders.size) return@updateLibraryPrefs cur
            cur.copy(videoFolders = next)
        }
    }

    fun addItemsToVideoFolder(folderId: String, itemKeys: List<String>) {
        val cleanKeys = itemKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanKeys.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.videoFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.videoFolders[idx]
            val merged = (existing.itemKeys + cleanKeys).distinct()
            if (merged.size == existing.itemKeys.size) return@updateLibraryPrefs cur
            val next = cur.videoFolders.toMutableList()
            next[idx] = existing.copy(itemKeys = merged, updatedAtMs = now)
            cur.copy(videoFolders = next)
        }
    }

    fun removeItemFromVideoFolder(folderId: String, itemKey: String) {
        val clean = itemKey.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val idx = cur.videoFolders.indexOfFirst { it.id == folderId }
            if (idx < 0) return@updateLibraryPrefs cur
            val existing = cur.videoFolders[idx]
            val filtered = existing.itemKeys.filterNot { it == clean }
            if (filtered.size == existing.itemKeys.size) return@updateLibraryPrefs cur
            val next = cur.videoFolders.toMutableList()
            next[idx] = existing.copy(itemKeys = filtered, updatedAtMs = now)
            cur.copy(videoFolders = next)
        }
    }

    fun setItemVideoFolders(itemKey: String, folderIds: Set<String>) {
        val clean = itemKey.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            var changed = false
            val next = cur.videoFolders.map { folder ->
                val shouldContain = folder.id in folderIds
                val alreadyContains = clean in folder.itemKeys
                when {
                    shouldContain && !alreadyContains -> {
                        changed = true
                        folder.copy(itemKeys = (folder.itemKeys + clean).distinct(), updatedAtMs = now)
                    }
                    !shouldContain && alreadyContains -> {
                        changed = true
                        folder.copy(itemKeys = folder.itemKeys.filterNot { it == clean }.distinct(), updatedAtMs = now)
                    }
                    else -> {
                        val deduped = folder.itemKeys.distinct()
                        if (deduped.size != folder.itemKeys.size) {
                            changed = true
                            folder.copy(itemKeys = deduped, updatedAtMs = now)
                        } else folder
                    }
                }
            }
            if (!changed) cur else cur.copy(videoFolders = next)
        }
    }

    // ---- Cold-Launch UI State & 1-Tap Download Destinations ----

    fun updateColdLaunchState(
        transform: (com.subcolab.android.model.ColdLaunchUiState) -> com.subcolab.android.model.ColdLaunchUiState,
    ) {
        updateLibraryPrefs { cur ->
            val nextRaw = transform(cur.coldLaunchState)
            val sanitized = com.subcolab.android.model.ColdLaunchStateResolver.sanitizeForSave(
                raw = nextRaw,
                previousTabName = cur.coldLaunchState.lastTabName,
            )
            if (sanitized == cur.coldLaunchState) cur else cur.copy(coldLaunchState = sanitized)
        }
    }

    fun setAudioDownloadDestination(
        dest: com.subcolab.android.model.MediaDownloadDestination,
        folderId: String? = null,
    ) {
        val resolved = com.subcolab.android.model.DownloadDestinationRouter.resolveAudioDestination(dest)
        updateLibraryPrefs { cur ->
            val validFolder = com.subcolab.android.model.DownloadDestinationRouter.resolveValidFolderId(
                destination = resolved,
                folderId = folderId,
                videoFolders = cur.videoFolders,
                podcastFolders = cur.podcastFolders,
            )
            if (cur.lastAudioDownloadDest == resolved && cur.lastAudioDownloadFolderId == validFolder) cur
            else cur.copy(lastAudioDownloadDest = resolved, lastAudioDownloadFolderId = validFolder)
        }
    }

    fun setVideoDownloadDestination(
        dest: com.subcolab.android.model.MediaDownloadDestination,
        folderId: String? = null,
    ) {
        val resolved = com.subcolab.android.model.DownloadDestinationRouter.resolveVideoDestination(dest)
        updateLibraryPrefs { cur ->
            val validFolder = com.subcolab.android.model.DownloadDestinationRouter.resolveValidFolderId(
                destination = resolved,
                folderId = folderId,
                videoFolders = cur.videoFolders,
                podcastFolders = cur.podcastFolders,
            )
            if (cur.lastVideoDownloadDest == resolved && cur.lastVideoDownloadFolderId == validFolder) cur
            else cur.copy(lastVideoDownloadDest = resolved, lastVideoDownloadFolderId = validFolder)
        }
    }

    /**
     * Strictly virtual metadata move for an audio or video-podcast track across `Audio`, `Podcasts`,
     * and `Videos` (with optional target folder ID inside `Videos` / `Podcasts`).
     * Zero physical file moves, zero deletions, zero disk rescans.
     */
    fun moveTrackToDestination(
        track: AudioTrackItem,
        targetTab: com.subcolab.android.model.MoveDestinationTab,
        targetFolderId: String? = null,
    ) {
        if (track.isVideo && !track.packId.isNullOrBlank()) {
            moveVideoPackToDestination(track.packId, targetTab, targetFolderId)
            return
        }
        val keys = buildTrackMatchKeys(track)
        val canonicalKey = canonicalPodcastFolderKey(track)
        if (keys.isEmpty() || canonicalKey.isBlank()) return
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextPods = cur.podcastKeys.toMutableSet()
            var nextPodcastFolders = cur.podcastFolders
            when (targetTab) {
                com.subcolab.android.model.MoveDestinationTab.PODCASTS -> {
                    nextPods.addAll(keys)
                    nextPodcastFolders = cur.podcastFolders.map { folder ->
                        val shouldContain = targetFolderId != null && folder.id == targetFolderId
                        val hasItem = canonicalKey in folder.itemKeys
                        when {
                            shouldContain && !hasItem -> folder.copy(itemKeys = (folder.itemKeys + canonicalKey).distinct(), updatedAtMs = now)
                            !shouldContain && hasItem -> folder.copy(itemKeys = folder.itemKeys.filterNot { it == canonicalKey }.distinct(), updatedAtMs = now)
                            else -> folder
                        }
                    }
                }
                com.subcolab.android.model.MoveDestinationTab.AUDIO -> {
                    nextPods.removeAll(keys)
                    nextPodcastFolders = cur.podcastFolders.map { folder ->
                        if (canonicalKey in folder.itemKeys) {
                            folder.copy(itemKeys = folder.itemKeys.filterNot { it == canonicalKey }.distinct(), updatedAtMs = now)
                        } else folder
                    }
                }
                com.subcolab.android.model.MoveDestinationTab.AUDIOBOOKS -> {
                    nextPods.removeAll(keys)
                    nextPodcastFolders = cur.podcastFolders.map { folder ->
                        if (canonicalKey in folder.itemKeys) {
                            folder.copy(itemKeys = folder.itemKeys.filterNot { it == canonicalKey }.distinct(), updatedAtMs = now)
                        } else folder
                    }
                    val newBook = AudiobookEntry(
                        id = "ab_${java.util.UUID.randomUUID().toString().take(10)}",
                        title = track.title.ifBlank { "Audiobook" },
                        author = track.artist?.takeIf { it.isNotBlank() },
                        coverArtPath = track.coverArtPath,
                        chapters = listOf(
                            AudiobookChapter(
                                id = "ch_1",
                                title = track.title.ifBlank { "Chapter 1" },
                                uriString = track.uriString,
                                filePath = track.filePath,
                                startOffsetMs = 0L,
                                durationMs = track.durationMs.coerceAtLeast(0L),
                            ),
                        ),
                        currentPositionMs = track.resumePositionMs.coerceAtLeast(0L),
                        totalDurationMs = track.durationMs.coerceAtLeast(0L),
                        addedAtMs = now,
                    )
                    val mergedBooks = AudiobookEngineHelpers.deduplicateAudiobooks(listOf(newBook) + cur.audiobooks)
                    return@updateLibraryPrefs cur.copy(
                        podcastKeys = nextPods,
                        podcastFolders = nextPodcastFolders,
                        audiobooks = mergedBooks,
                    )
                }
                com.subcolab.android.model.MoveDestinationTab.VIDEOS -> return@updateLibraryPrefs cur
            }
            cur.copy(podcastKeys = nextPods, podcastFolders = nextPodcastFolders)
        }
    }

    // ---- Audiobooks (v3.0.0) ----

    fun addAudiobooks(newBooks: List<AudiobookEntry>): Int {
        if (newBooks.isEmpty()) return 0
        var added = 0
        updateLibraryPrefs { cur ->
            val before = cur.audiobooks.size
            val merged = AudiobookEngineHelpers.deduplicateAudiobooks(newBooks + cur.audiobooks)
            added = (merged.size - before).coerceAtLeast(0)
            if (added == 0) cur else cur.copy(audiobooks = merged)
        }
        return added
    }

    fun updateAudiobook(bookId: String, transform: (AudiobookEntry) -> AudiobookEntry) {
        val clean = bookId.trim()
        if (clean.isEmpty()) return
        updateLibraryPrefs { cur ->
            var changed = false
            val next = cur.audiobooks.map { book ->
                if (book.id == clean) {
                    val updated = transform(book)
                    if (updated != book) changed = true
                    updated
                } else book
            }
            if (!changed) {
                cur
            } else {
                cur.copy(
                    audiobooks = next,
                    audiobookStats = cur.audiobookStats.copy(
                        completedBookCount = AudiobookEngineHelpers.countCompletedBooks(next),
                    ),
                )
            }
        }
    }

    fun updateAudiobookSettings(transform: (AudiobookSettingsState) -> AudiobookSettingsState) {
        updateLibraryPrefs { cur ->
            val next = transform(cur.audiobookSettings)
            if (next == cur.audiobookSettings) cur else cur.copy(audiobookSettings = next)
        }
    }

    fun setAudiobookPlaybackSpeed(bookId: String, speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        updateAudiobook(bookId) { it.copy(playbackSpeed = clamped) }
    }

    fun getAudiobookById(bookId: String?): AudiobookEntry? {
        val clean = bookId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return _libraryPrefs.value.audiobooks.firstOrNull { it.id == clean }
    }

    fun recordAudiobookHistory(
        bookId: String,
        chapterIndex: Int,
        timestampMs: Long,
        reason: ListeningHistoryReason,
    ) {
        val now = System.currentTimeMillis()
        updateAudiobook(bookId) { book ->
            val entry = ListeningHistoryEntry(
                timestampMs = timestampMs.coerceAtLeast(0L),
                chapterIndex = chapterIndex.coerceAtLeast(0),
                recordedAtMs = now,
                reason = reason,
            )
            book.copy(
                listeningHistory = AudiobookEngineHelpers.appendHistoryCapped(
                    existing = book.listeningHistory,
                    incoming = entry,
                ),
            )
        }
    }

    fun saveAudiobookProgress(
        bookId: String,
        chapterIndex: Int,
        positionMs: Long,
        durationMs: Long = 0L,
        listenedDeltaMs: Long = 0L,
        completed: Boolean? = null,
    ) {
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextBooks = cur.audiobooks.map { book ->
                if (book.id != bookId) return@map book
                val safeIdx = if (book.chapters.isEmpty()) 0 else chapterIndex.coerceIn(0, book.chapters.lastIndex)
                val nextCompleted = completed ?: book.completed
                val nextChapters = if (durationMs > 0L && safeIdx in book.chapters.indices && book.chapters[safeIdx].durationMs <= 0L) {
                    book.chapters.mapIndexed { i, ch -> if (i == safeIdx) ch.copy(durationMs = durationMs) else ch }
                } else {
                    book.chapters
                }
                val isEmbedded = !book.isMultiFileBook && nextChapters.any { it.startOffsetMs > 0L }
                val nextTotal = when {
                    isEmbedded && durationMs > book.totalDurationMs -> durationMs
                    !isEmbedded -> maxOf(book.totalDurationMs, nextChapters.sumOf { it.durationMs.coerceAtLeast(0L) })
                    else -> book.totalDurationMs
                }
                book.copy(
                    chapters = nextChapters,
                    currentChapterIndex = safeIdx,
                    currentPositionMs = positionMs.coerceAtLeast(0L),
                    totalDurationMs = nextTotal,
                    completed = nextCompleted,
                    lastPlayedAtMs = now,
                )
            }
            val nextCompletedCount = AudiobookEngineHelpers.countCompletedBooks(nextBooks)
            val nextStats = if (listenedDeltaMs > 0L || nextCompletedCount != cur.audiobookStats.completedBookCount) {
                AudiobookStatsState(
                    totalListenedMs = cur.audiobookStats.totalListenedMs + listenedDeltaMs.coerceAtLeast(0L),
                    completedBookCount = nextCompletedCount,
                )
            } else {
                cur.audiobookStats
            }
            cur.copy(audiobooks = nextBooks, audiobookStats = nextStats)
        }
    }

    fun deleteAudiobookAndPurge(bookId: String): AudiobookEntry? {
        val target = getAudiobookById(bookId) ?: return null
        val keys = target.matchKeys
        target.coverArtPath?.let { cover ->
            CoverTintCache.evict(cover)
            com.subcolab.android.util.ImageBitmapCache.invalidateWithDisk(cover)
        }
        listOf(target.syncMapPath, target.ebookSyncPath, target.transcriptPath).forEach { sp ->
            if (!sp.isNullOrBlank()) {
                runCatching { File(sp).takeIf { it.exists() }?.delete() }
            }
        }
        runCatching {
            val syncDir = File(context.filesDir, com.subcolab.android.model.EbookSyncHelpers.AUDIOBOOK_SYNC_DIR_NAME)
            listOf(
                com.subcolab.android.model.EbookSyncHelpers.syncMapFileNameForBook(target.id),
                com.subcolab.android.model.EbookSyncHelpers.ebookSyncFileNameForBook(target.id),
                com.subcolab.android.model.EbookSyncHelpers.transcriptFileNameForBook(target.id),
            ).forEach { name ->
                val f = File(syncDir, name)
                if (f.exists()) f.delete()
            }
        }
        updateLibraryPrefs { cur ->
            val purged = com.subcolab.android.model.ItemStatePurgeHelper.purgeFromLibraryPrefs(
                prefs = cur,
                targetIds = setOf(target.id, "abook:${target.id}"),
                targetMatchKeys = keys,
                targetFolderKeys = setOf(target.id, "abook:${target.id}"),
            )
            purged.copy(
                audiobookStats = purged.audiobookStats.copy(
                    completedBookCount = AudiobookEngineHelpers.countCompletedBooks(purged.audiobooks),
                ),
            )
        }
        return target
    }

    fun reorderAudiobookChapters(bookId: String, fromIndex: Int, toIndex: Int) {
        updateAudiobook(bookId) { book ->
            AudiobookEngineHelpers.reorderChapters(book, fromIndex, toIndex)
        }
    }

    fun removeAudiobookChapter(bookId: String, chapterIndex: Int) {
        updateAudiobook(bookId) { book ->
            AudiobookEngineHelpers.removeChapter(book, chapterIndex)
        }
    }

    /**
     * Strictly virtual metadata move for a video pack between `Videos` and `Podcasts`,
     * placing it into [targetFolderId] (or Root when null). Zero file operations.
     */
    fun moveVideoPackToDestination(
        packId: String,
        targetTab: com.subcolab.android.model.MoveDestinationTab,
        targetFolderId: String? = null,
    ) {
        val clean = packId.trim()
        if (clean.isEmpty()) return
        val vpodKey = videoPodcastKeyForPack(clean)
        val now = System.currentTimeMillis()
        updateLibraryPrefs { cur ->
            val nextPods = cur.podcastKeys.toMutableSet()
            when (targetTab) {
                com.subcolab.android.model.MoveDestinationTab.PODCASTS -> {
                    nextPods.add(vpodKey)
                    val nextVideoFolders = cur.videoFolders.map { folder ->
                        if (clean in folder.itemKeys) {
                            folder.copy(itemKeys = folder.itemKeys.filterNot { it == clean }.distinct(), updatedAtMs = now)
                        } else folder
                    }
                    val nextPodcastFolders = cur.podcastFolders.map { folder ->
                        val shouldContain = targetFolderId != null && folder.id == targetFolderId
                        val hasItem = vpodKey in folder.itemKeys
                        when {
                            shouldContain && !hasItem -> folder.copy(itemKeys = (folder.itemKeys + vpodKey).distinct(), updatedAtMs = now)
                            !shouldContain && hasItem -> folder.copy(itemKeys = folder.itemKeys.filterNot { it == vpodKey }.distinct(), updatedAtMs = now)
                            else -> folder
                        }
                    }
                    cur.copy(
                        podcastKeys = nextPods,
                        videoFolders = nextVideoFolders,
                        podcastFolders = nextPodcastFolders,
                    )
                }
                com.subcolab.android.model.MoveDestinationTab.VIDEOS -> {
                    nextPods.remove(vpodKey)
                    val nextPodcastFolders = cur.podcastFolders.map { folder ->
                        if (vpodKey in folder.itemKeys) {
                            folder.copy(itemKeys = folder.itemKeys.filterNot { it == vpodKey }.distinct(), updatedAtMs = now)
                        } else folder
                    }
                    val nextVideoFolders = cur.videoFolders.map { folder ->
                        val shouldContain = targetFolderId != null && folder.id == targetFolderId
                        val hasItem = clean in folder.itemKeys
                        when {
                            shouldContain && !hasItem -> folder.copy(itemKeys = (folder.itemKeys + clean).distinct(), updatedAtMs = now)
                            !shouldContain && hasItem -> folder.copy(itemKeys = folder.itemKeys.filterNot { it == clean }.distinct(), updatedAtMs = now)
                            else -> folder
                        }
                    }
                    cur.copy(
                        podcastKeys = nextPods,
                        videoFolders = nextVideoFolders,
                        podcastFolders = nextPodcastFolders,
                    )
                }
                com.subcolab.android.model.MoveDestinationTab.AUDIO,
                com.subcolab.android.model.MoveDestinationTab.AUDIOBOOKS,
                -> cur
            }
        }
    }

    private fun trimPodcastResumeMap(map: MutableMap<String, PodcastResumeState>) {
        if (map.size > 400) {
            val oldest = map.entries.sortedBy { it.value.updatedAtMs }.take(map.size - 350)
            oldest.forEach { map.remove(it.key) }
        }
    }

    fun isBannerDismissed(eventId: String?): Boolean {
        val id = eventId?.trim().takeIf { !it.isNullOrEmpty() } ?: return false
        return id in _libraryPrefs.value.dismissedBannerIds
    }

    fun dismissBannerEvent(eventId: String?) {
        val id = eventId?.trim().takeIf { !it.isNullOrEmpty() } ?: return
        updateLibraryPrefs { cur ->
            if (id in cur.dismissedBannerIds) return@updateLibraryPrefs cur
            val bounded = (cur.dismissedBannerIds + id).toList().takeLast(60).toSet()
            cur.copy(dismissedBannerIds = bounded)
        }
    }

    fun clearDismissedBanners() {
        updateLibraryPrefs { cur ->
            if (cur.dismissedBannerIds.isEmpty()) return@updateLibraryPrefs cur
            cur.copy(dismissedBannerIds = emptySet())
        }
    }

    fun exportLayoutBackupJson(
        videoUploadDates: Map<String, String>,
        appVersionName: String = "2.0.1",
        playlists: List<BackupPlaylistEntry> = emptyList(),
        uiPreferences: BackupUiPreferences? = null,
        itemHints: Map<String, PortableItemHint> = emptyMap(),
    ): String {
        val prefs = _libraryPrefs.value
        val resolvedUiPrefs = uiPreferences ?: BackupUiPreferences(
            transcriptFontFamily = prefs.transcriptFontFamily.name,
            transcriptTextSizeSp = prefs.transcriptTextSizeSp,
            podcastPlaybackSpeed = prefs.podcastPlaybackSpeed,
            musicPlaybackSpeed = prefs.musicPlaybackSpeed,
            lastAudioDownloadDest = prefs.lastAudioDownloadDest.name,
            lastAudioDownloadFolderId = prefs.lastAudioDownloadFolderId,
            lastVideoDownloadDest = prefs.lastVideoDownloadDest.name,
            lastVideoDownloadFolderId = prefs.lastVideoDownloadFolderId,
        )
        val backup = LibraryLayoutBackupCodec.buildBackup(
            prefs = prefs,
            videoUploadDates = videoUploadDates,
            appVersionName = appVersionName,
            playlists = playlists,
            uiPreferences = resolvedUiPrefs,
            itemHints = itemHints,
        )
        return LibraryLayoutBackupCodec.encode(backup)
    }

    fun importLayoutBackupJson(
        rawJson: String,
        replaceExisting: Boolean,
        keyRemap: Map<String, String> = emptyMap(),
        preParsedBackup: LibraryLayoutBackup? = null,
    ): Result<Pair<LibraryLayoutBackup, LibraryLayoutImportSummary>> {
        val parsed = preParsedBackup ?: LibraryLayoutBackupCodec.parseValidated(rawJson).getOrElse { err ->
            return Result.failure(err)
        }
        updateLibraryPrefs { cur ->
            if (replaceExisting) {
                LibraryLayoutBackupCodec.replaceWith(cur, parsed, keyRemap)
            } else {
                LibraryLayoutBackupCodec.mergeInto(cur, parsed, keyRemap)
            }
        }
        val summary = LibraryLayoutBackupCodec.buildSummary(
            backup = parsed,
            replacedExisting = replaceExisting,
            relinkedItemCount = keyRemap.size,
        )
        return Result.success(parsed to summary)
    }

    private fun loadGeminiRegistry(): GeminiRegistryCache {
        return synchronized(lock) {
            runCatching {
                if (!geminiRegistryFile.exists()) return@runCatching GeminiRegistryCache()
                json.decodeFromString<GeminiRegistryCache>(geminiRegistryFile.readText(Charsets.UTF_8))
            }.onFailure { err ->
                AppLogger.w(TAG, "Failed loading Gemini registry: ${err.message}")
            }.getOrDefault(GeminiRegistryCache())
        }
    }

    fun updateGeminiRegistry(transform: (GeminiRegistryCache) -> GeminiRegistryCache) {
        synchronized(lock) {
            val next = transform(_geminiRegistry.value)
            _geminiRegistry.value = next
            runCatching {
                privateRootDir.mkdirs()
                val tmp = File(privateRootDir, "$GEMINI_REGISTRY_FILE.tmp")
                tmp.writeText(json.encodeToString(next), Charsets.UTF_8)
                if (!tmp.renameTo(geminiRegistryFile)) {
                    tmp.copyTo(geminiRegistryFile, overwrite = true)
                    tmp.delete()
                }
            }.onFailure { err ->
                AppLogger.w(TAG, "Failed saving Gemini registry: ${err.message}")
            }
        }
    }

    fun updateModelCooldown(modelId: String, cooldown: GeminiModelCooldown?) {
        updateGeminiRegistry { cur ->
            val now = System.currentTimeMillis()
            val cleaned = cur.cooldowns.filterValues { it.expiresAtMs > now }.toMutableMap()
            if (cooldown == null) cleaned.remove(modelId) else cleaned[modelId] = cooldown
            cur.copy(cooldowns = cleaned)
        }
    }

    private val customModelsFile: File
        get() = File(privateRootDir, "custom_model_recipes.json")

    private val _customModels = MutableStateFlow(loadCustomModels())
    val customModels: StateFlow<List<com.subcolab.android.model.ColabModelRecipe>> = _customModels.asStateFlow()

    private fun loadCustomModels(): List<ColabModelRecipe> {
        return synchronized(lock) {
            runCatching {
                if (!customModelsFile.exists()) return@runCatching emptyList()
                val raw = customModelsFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return@runCatching emptyList()
                val arr = json.parseToJsonElement(raw) as? JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { elem ->
                    runCatching { json.decodeFromJsonElement<ColabModelRecipe>(elem) }
                        .onFailure { err ->
                            AppLogger.w(TAG, "Skipped obsolete/invalid custom model entry: ${err.message}")
                        }
                        .getOrNull()
                }
            }.onFailure { err ->
                AppLogger.w(TAG, "Failed loading custom model recipes: ${err.message}")
            }.getOrDefault(emptyList())
        }
    }

    private fun saveCustomModels(list: List<com.subcolab.android.model.ColabModelRecipe>) {
        _customModels.value = list
        runCatching {
            privateRootDir.mkdirs()
            val tmp = File(privateRootDir, "custom_model_recipes.json.tmp")
            tmp.writeText(json.encodeToString(list), Charsets.UTF_8)
            if (!tmp.renameTo(customModelsFile)) {
                tmp.copyTo(customModelsFile, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            AppLogger.w(TAG, "Failed saving custom model recipes: ${err.message}")
        }
    }

    fun upsertCustomModelRecipe(recipe: com.subcolab.android.model.ColabModelRecipe) {
        val clean = recipe.copy(isBuiltIn = false, isFallbackProtected = false)
        synchronized(lock) {
            val filtered = _customModels.value.filterNot {
                it.id.equals(clean.id, ignoreCase = true) ||
                    (it.repoId.equals(clean.repoId, ignoreCase = true) && it.role == clean.role)
            }
            saveCustomModels(filtered + clean)
        }
    }

    fun deleteCustomModelRecipe(modelId: String): Boolean {
        val current = _customModels.value
        if (!com.subcolab.android.model.AiModelCatalog.canDeleteCustomModel(modelId, current)) {
            return false
        }
        synchronized(lock) {
            val next = _customModels.value.filterNot { it.id.equals(modelId, ignoreCase = true) }
            if (next.size == _customModels.value.size) return false
            saveCustomModels(next)
            return true
        }
    }

    fun clearAllCustomModelRecipes(): Int {
        synchronized(lock) {
            val count = _customModels.value.size
            if (count == 0) return 0
            saveCustomModels(emptyList())
            return count
        }
    }
}
