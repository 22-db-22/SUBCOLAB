package com.subcolab.android.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Portable identity hint stored beside each item key so restoring a snapshot after an
 * uninstall + fresh reinstall can re-link items even if Android assigns new MediaStore IDs.
 */
@Serializable
data class PortableItemHint(
    val itemKey: String,
    val canonicalPath: String? = null,
    val displayName: String? = null,
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val isVideo: Boolean = false,
)

@Serializable
data class BackupPlaylistEntry(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList(),
    val sourcePlaylistUrl: String? = null,
    val createdAtMs: Long = 0L,
)

/**
 * Non-secret UI & playback preferences included in a v2 Full App Snapshot.
 * Strictly excludes Gemini API keys, cookies.txt contents, OAuth tokens, tunnel tokens, and signing secrets.
 */
@Serializable
data class BackupUiPreferences(
    val themeMode: String? = null,
    val transcriptFontFamily: String? = null,
    val transcriptTextSizeSp: Int? = null,
    val podcastPlaybackSpeed: Float? = null,
    val musicPlaybackSpeed: Float? = null,
    val lastAudioDownloadDest: String? = null,
    val lastAudioDownloadFolderId: String? = null,
    val lastVideoDownloadDest: String? = null,
    val lastVideoDownloadFolderId: String? = null,
    val podcastAutoResumeEnabled: Boolean? = null,
    val floatingMusicBarEnabled: Boolean? = null,
    val floatingBarOpacity: Float? = null,
    val defaultVideoMaxHeight: Int? = null,
    val defaultSourceLang: String? = null,
    val playerSeekStepSec: Int? = null,
    val subtitleFontSize: Int? = null,
    val subtitleBorderSize: Int? = null,
    val subtitleBoxEnabled: Boolean? = null,
    val subtitleDelaySec: Float? = null,
    val autoOpenPlayerOnReady: Boolean? = null,
)

/**
 * Full lightweight organization, playback, and non-secret preference snapshot for
 * `Export / Import Snapshot (.json)` in Settings.
 *
 * Intentionally excludes media bytes, Hidden Vault contents, Gemini API keys, `cookies.txt`,
 * OAuth/tunnel tokens, and release signing secrets.
 * Forward-compatible: unknown future fields (e.g., v3 Audiobooks) and unknown tab names are safely ignored.
 */
@Serializable
data class LibraryLayoutBackup(
    val version: Int = LibraryLayoutBackupCodec.CURRENT_SCHEMA_VERSION,
    val schemaVersion: Int = LibraryLayoutBackupCodec.CURRENT_SCHEMA_VERSION,
    val appVersionName: String = "2.0.1",
    val exportedAtMs: Long = 0L,
    val videoFolders: List<PodcastFolder> = emptyList(),
    val podcastFolders: List<PodcastFolder> = emptyList(),
    val podcastKeys: Set<String> = emptySet(),
    val hiddenAudioKeys: Set<String> = emptySet(),
    val metadataOverrides: Map<String, AudioMetadataOverride> = emptyMap(),
    val playlists: List<BackupPlaylistEntry> = emptyList(),
    val recentTracks: Map<String, Long> = emptyMap(),
    val videoUploadDates: Map<String, String> = emptyMap(),
    val podcastResume: Map<String, PodcastResumeState> = emptyMap(),
    val removedRecentKeys: Set<String> = emptySet(),
    val coldLaunchState: ColdLaunchUiState = ColdLaunchUiState(),
    val uiPreferences: BackupUiPreferences = BackupUiPreferences(),
    val itemHints: Map<String, PortableItemHint> = emptyMap(),
    val audiobooks: List<AudiobookEntry> = emptyList(),
    val audiobookSettings: AudiobookSettingsState = AudiobookSettingsState(),
    val audiobookStats: AudiobookStatsState = AudiobookStatsState(),
)

data class LibraryLayoutImportSummary(
    val replacedExisting: Boolean,
    val videoFolderCount: Int,
    val podcastFolderCount: Int,
    val podcastKeyCount: Int,
    val uploadDateCount: Int,
    val resumeEntryCount: Int,
    val playlistCount: Int = 0,
    val relinkedItemCount: Int = 0,
) {
    fun toUserMessage(): String {
        val totalFolders = videoFolderCount + podcastFolderCount
        val relinkNote = if (relinkedItemCount > 0) " ($relinkedItemCount re-linked)" else ""
        return "Restored $totalFolders folder(s), $resumeEntryCount position(s), " +
            "$playlistCount playlist(s)$relinkNote — re-grant folder access if files are missing after reinstall"
    }
}

/**
 * Pure JVM-testable codec, portable re-linker, and merge/replace reducer for [LibraryLayoutBackup].
 * Backward-compatible with v1 backups and forward-compatible with future v3+ backups.
 */
object LibraryLayoutBackupCodec {
    const val CURRENT_SCHEMA_VERSION = 3
    const val MAX_SUPPORTED_SCHEMA_VERSION = 3

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val forbiddenKeys = setOf(
        "geminiApiKey",
        "gemini_api_key",
        "apiKey",
        "api_key",
        "cookies",
        "cookiesTxt",
        "yt_cookies",
        "oauthToken",
        "accessToken",
        "customTunnelToken",
        "customOauthClientSecret",
        "SIGNING_KEY",
        "KEY_PASSWORD",
        "KEY_STORE_PASSWORD",
        "ALIAS",
    )

    fun buildSnapshotFileName(nowMs: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
        return "subcolab_backup_v3_$stamp.json"
    }

    fun buildBackup(
        prefs: LibraryPrefsState,
        videoUploadDates: Map<String, String>,
        appVersionName: String = "2.0.1",
        playlists: List<BackupPlaylistEntry> = emptyList(),
        uiPreferences: BackupUiPreferences = BackupUiPreferences(
            transcriptFontFamily = prefs.transcriptFontFamily.name,
            transcriptTextSizeSp = prefs.transcriptTextSizeSp,
            podcastPlaybackSpeed = prefs.podcastPlaybackSpeed,
            musicPlaybackSpeed = prefs.musicPlaybackSpeed,
            lastAudioDownloadDest = prefs.lastAudioDownloadDest.name,
            lastAudioDownloadFolderId = prefs.lastAudioDownloadFolderId,
            lastVideoDownloadDest = prefs.lastVideoDownloadDest.name,
            lastVideoDownloadFolderId = prefs.lastVideoDownloadFolderId,
        ),
        itemHints: Map<String, PortableItemHint> = emptyMap(),
        exportedAtMs: Long = System.currentTimeMillis(),
    ): LibraryLayoutBackup {
        val safeColdLaunch = ColdLaunchStateResolver.sanitizeForSave(
            raw = prefs.coldLaunchState,
            previousTabName = MainTab.GENERAL.name,
        )
        return LibraryLayoutBackup(
            version = CURRENT_SCHEMA_VERSION,
            schemaVersion = CURRENT_SCHEMA_VERSION,
            appVersionName = appVersionName.ifBlank { "2.0.1" },
            exportedAtMs = exportedAtMs,
            videoFolders = prefs.videoFolders.map { f ->
                f.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(f.itemKeys))
            },
            podcastFolders = prefs.podcastFolders.map { f ->
                f.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(f.itemKeys))
            },
            podcastKeys = prefs.podcastKeys.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in forbiddenKeys },
            hiddenAudioKeys = prefs.hiddenAudioKeys.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in forbiddenKeys },
            metadataOverrides = prefs.metadataOverrides.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
            playlists = playlists.filter { it.id.isNotBlank() && it.name.isNotBlank() },
            recentTracks = prefs.recentTracks.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
            videoUploadDates = videoUploadDates
                .filterKeys { it.isNotBlank() && it !in forbiddenKeys }
                .filterValues { it.isNotBlank() },
            podcastResume = prefs.podcastResume.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
            removedRecentKeys = prefs.removedRecentKeys.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in forbiddenKeys },
            coldLaunchState = safeColdLaunch,
            uiPreferences = uiPreferences,
            itemHints = itemHints.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
            audiobooks = AudiobookEngineHelpers.deduplicateAudiobooks(prefs.audiobooks),
            audiobookSettings = prefs.audiobookSettings,
            audiobookStats = prefs.audiobookStats,
        )
    }

    fun encode(backup: LibraryLayoutBackup): String {
        return json.encodeToString(
            backup.copy(
                version = CURRENT_SCHEMA_VERSION,
                schemaVersion = CURRENT_SCHEMA_VERSION,
            ),
        )
    }

    fun parseValidated(rawJson: String): Result<LibraryLayoutBackup> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Backup file is empty."))
        }
        val obj = runCatching {
            json.parseToJsonElement(trimmed) as? JsonObject
        }.getOrNull() ?: return Result.failure(
            IllegalArgumentException("Invalid JSON format in backup file."),
        )

        val versionEl = obj["schemaVersion"] ?: obj["version"]
            ?: return Result.failure(IllegalArgumentException("Missing backup 'schemaVersion' or 'version' field."))
        val parsedVersion = runCatching { versionEl.jsonPrimitive.intOrNull }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid backup schema version value."))
        if (parsedVersion !in 1..MAX_SUPPORTED_SCHEMA_VERSION) {
            return Result.failure(
                IllegalArgumentException(
                    "Unsupported backup schemaVersion $parsedVersion (supported: 1..$MAX_SUPPORTED_SCHEMA_VERSION).",
                ),
            )
        }

        val parsed = runCatching {
            json.decodeFromString<LibraryLayoutBackup>(trimmed)
        }.getOrElse { err ->
            return Result.failure(
                IllegalArgumentException("Malformed backup payload: ${err.message ?: "parse error"}"),
            )
        }

        val safeTab = ColdLaunchStateResolver.restoreTopTab(parsed.coldLaunchState.lastTabName).name
        val safeAudioSub = ColdLaunchStateResolver.restoreAudioSubTab(parsed.coldLaunchState.lastAudioSubTabName).name
        val safeColdLaunch = parsed.coldLaunchState.copy(
            lastTabName = safeTab,
            lastAudioSubTabName = safeAudioSub,
            lastVideosFolderId = ColdLaunchStateResolver.restoreFolderId(
                parsed.coldLaunchState.lastVideosFolderId,
                parsed.videoFolders,
            ),
            lastPodcastsFolderId = ColdLaunchStateResolver.restoreFolderId(
                parsed.coldLaunchState.lastPodcastsFolderId,
                parsed.podcastFolders,
            ),
            lastMediaPositionMs = parsed.coldLaunchState.lastMediaPositionMs.coerceAtLeast(0L),
            lastMediaDurationMs = parsed.coldLaunchState.lastMediaDurationMs.coerceAtLeast(0L),
        )

        // Strip any forbidden secret keys if a crafted JSON inserted them inside maps/sets.
        val cleanDates = parsed.videoUploadDates
            .filterKeys { it.isNotBlank() && it !in forbiddenKeys }
            .filterValues { it.isNotBlank() }

        return Result.success(
            parsed.copy(
                version = parsedVersion,
                schemaVersion = parsedVersion,
                videoFolders = parsed.videoFolders.map { f ->
                    f.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(f.itemKeys))
                },
                podcastFolders = parsed.podcastFolders.map { f ->
                    f.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(f.itemKeys))
                },
                videoUploadDates = cleanDates,
                podcastKeys = parsed.podcastKeys.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in forbiddenKeys },
                hiddenAudioKeys = parsed.hiddenAudioKeys.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in forbiddenKeys },
                metadataOverrides = parsed.metadataOverrides.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
                recentTracks = parsed.recentTracks.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
                podcastResume = parsed.podcastResume.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
                removedRecentKeys = parsed.removedRecentKeys.filterTo(LinkedHashSet()) { it.isNotBlank() && it !in forbiddenKeys },
                itemHints = parsed.itemHints.filterKeys { it.isNotBlank() && it !in forbiddenKeys },
                coldLaunchState = safeColdLaunch,
            ),
        )
    }

    /**
     * Resolves portable re-link mappings from old backed-up item keys to live device keys
     * using (1) normalized canonical path, and (2) `(displayName.lowercase(), fileSizeBytes)` fallback
     * when Android assigns new `MediaStore` IDs after an uninstall + fresh reinstall.
     */
    fun buildRelinkKeyMap(
        backupHints: Map<String, PortableItemHint>,
        liveCandidates: List<PortableItemHint>,
    ): Map<String, String> {
        if (backupHints.isEmpty() || liveCandidates.isEmpty()) return emptyMap()
        val liveByKey = liveCandidates.associateBy { it.itemKey }
        val liveByPath = HashMap<String, String>()
        val liveByNameSize = HashMap<String, String>()
        for (cand in liveCandidates) {
            if (cand.itemKey.startsWith("pack:") || cand.itemKey.startsWith("vpack:")) continue
            CanonicalMediaIdentity.normalizeUriOrPath(cand.canonicalPath)?.let { normPath ->
                liveByPath.putIfAbsent(normPath, cand.itemKey)
            }
            CanonicalMediaIdentity.fallbackNameSizeKey(cand.displayName, cand.fileSizeBytes)?.let { ns ->
                liveByNameSize.putIfAbsent(ns, cand.itemKey)
            }
        }
        val remap = LinkedHashMap<String, String>()
        for ((oldKey, hint) in backupHints) {
            if (oldKey in liveByKey) continue
            val prefix = when {
                oldKey.startsWith("pack:") -> "pack:"
                oldKey.startsWith("vpack:") -> "vpack:"
                else -> ""
            }
            val matchedByPath = CanonicalMediaIdentity.normalizeUriOrPath(hint.canonicalPath)?.let { liveByPath[it] }
            val matchedByNameSize = if (matchedByPath == null) {
                CanonicalMediaIdentity.fallbackNameSizeKey(hint.displayName, hint.fileSizeBytes)?.let { liveByNameSize[it] }
            } else {
                null
            }
            val resolvedBase = matchedByPath ?: matchedByNameSize
            if (resolvedBase != null) {
                val resolved = if (prefix.isNotEmpty() && !resolvedBase.startsWith(prefix)) {
                    "$prefix$resolvedBase"
                } else {
                    resolvedBase
                }
                if (resolved != oldKey) {
                    remap[oldKey] = resolved
                }
            }
        }
        return remap
    }

    fun resolveRemappedKey(rawKey: String, keyRemap: Map<String, String>): String {
        if (keyRemap.isEmpty()) return rawKey
        keyRemap[rawKey]?.let { return it }
        if (rawKey.startsWith("pack:")) {
            val base = rawKey.removePrefix("pack:")
            keyRemap[base]?.let { return "pack:$it" }
        }
        if (rawKey.startsWith("vpack:")) {
            val base = rawKey.removePrefix("vpack:")
            keyRemap[base]?.let { return "vpack:$it" }
        }
        return rawKey
    }

    fun applyKeyRemapToBackup(
        backup: LibraryLayoutBackup,
        keyRemap: Map<String, String>,
    ): LibraryLayoutBackup {
        if (keyRemap.isEmpty()) return backup
        fun mapKey(k: String): String = resolveRemappedKey(k, keyRemap)
        return backup.copy(
            videoFolders = backup.videoFolders.map { f ->
                f.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(f.itemKeys.map(::mapKey)))
            },
            podcastFolders = backup.podcastFolders.map { f ->
                f.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(f.itemKeys.map(::mapKey)))
            },
            podcastKeys = backup.podcastKeys.mapTo(LinkedHashSet(), ::mapKey),
            hiddenAudioKeys = backup.hiddenAudioKeys.mapTo(LinkedHashSet(), ::mapKey),
            metadataOverrides = backup.metadataOverrides.mapKeys { (k, _) -> mapKey(k) },
            recentTracks = backup.recentTracks.mapKeys { (k, _) -> mapKey(k) },
            removedRecentKeys = backup.removedRecentKeys.mapTo(LinkedHashSet(), ::mapKey),
            videoUploadDates = backup.videoUploadDates.mapKeys { (k, _) -> mapKey(k) },
            podcastResume = backup.podcastResume.mapKeys { (k, _) -> mapKey(k) },
            playlists = backup.playlists.map { pl ->
                pl.copy(trackIds = pl.trackIds.map(::mapKey).distinct())
            },
            coldLaunchState = backup.coldLaunchState.copy(
                lastMediaItemKey = backup.coldLaunchState.lastMediaItemKey?.let(::mapKey),
            ),
        )
    }

    /**
     * Non-destructive merge: keeps existing folders, items, overrides, recent history,
     * podcast links, and resume entries, choosing the newer resume state when both exist.
     */
    fun mergeInto(
        current: LibraryPrefsState,
        backup: LibraryLayoutBackup,
        keyRemap: Map<String, String> = emptyMap(),
    ): LibraryPrefsState {
        val remapped = applyKeyRemapToBackup(backup, keyRemap)
        val mergedVideoFolders = mergeFolderLists(current.videoFolders, remapped.videoFolders)
        val mergedPodcastFolders = mergeFolderLists(current.podcastFolders, remapped.podcastFolders)
        val ui = remapped.uiPreferences
        return current.copy(
            videoFolders = mergedVideoFolders,
            podcastFolders = mergedPodcastFolders,
            podcastKeys = LinkedHashSet<String>().apply {
                addAll(current.podcastKeys)
                addAll(remapped.podcastKeys)
            },
            hiddenAudioKeys = LinkedHashSet<String>().apply {
                addAll(current.hiddenAudioKeys)
                addAll(remapped.hiddenAudioKeys)
            },
            metadataOverrides = LinkedHashMap<String, AudioMetadataOverride>(current.metadataOverrides).apply {
                remapped.metadataOverrides.forEach { (k, v) -> putIfAbsent(k, v) }
            },
            recentTracks = LinkedHashMap<String, Long>(current.recentTracks).apply {
                remapped.recentTracks.forEach { (k, ts) ->
                    val existing = get(k)
                    if (existing == null || ts > existing) put(k, ts)
                }
            },
            podcastResume = LinkedHashMap<String, PodcastResumeState>(current.podcastResume).apply {
                remapped.podcastResume.forEach { (key, incoming) ->
                    val existing = get(key)
                    if (existing == null || incoming.updatedAtMs >= existing.updatedAtMs) {
                        put(key, incoming)
                    }
                }
            },
            removedRecentKeys = LinkedHashSet<String>().apply {
                addAll(current.removedRecentKeys)
                addAll(remapped.removedRecentKeys)
            },
            transcriptFontFamily = ui.transcriptFontFamily?.let { name ->
                TranscriptFontFamily.entries.firstOrNull { it.name == name }
            } ?: current.transcriptFontFamily,
            transcriptTextSizeSp = ui.transcriptTextSizeSp?.let {
                TranscriptHelpers.clampTextSizeSp(it)
            } ?: current.transcriptTextSizeSp,
            podcastPlaybackSpeed = ui.podcastPlaybackSpeed?.coerceIn(0.5f, 2.5f) ?: current.podcastPlaybackSpeed,
            musicPlaybackSpeed = ui.musicPlaybackSpeed?.coerceIn(0.5f, 2.5f) ?: current.musicPlaybackSpeed,
            lastAudioDownloadDest = ui.lastAudioDownloadDest?.let { name ->
                MediaDownloadDestination.entries.firstOrNull { it.name == name }
                    ?.let(DownloadDestinationRouter::resolveAudioDestination)
            } ?: current.lastAudioDownloadDest,
            lastAudioDownloadFolderId = if (ui.lastAudioDownloadFolderId != null) {
                ColdLaunchStateResolver.restoreFolderId(ui.lastAudioDownloadFolderId, mergedPodcastFolders)
            } else current.lastAudioDownloadFolderId,
            lastVideoDownloadDest = ui.lastVideoDownloadDest?.let { name ->
                MediaDownloadDestination.entries.firstOrNull { it.name == name }
                    ?.let(DownloadDestinationRouter::resolveVideoDestination)
            } ?: current.lastVideoDownloadDest,
            lastVideoDownloadFolderId = if (ui.lastVideoDownloadFolderId != null) {
                ColdLaunchStateResolver.restoreFolderId(ui.lastVideoDownloadFolderId, mergedVideoFolders)
            } else current.lastVideoDownloadFolderId,
            coldLaunchState = if (current.coldLaunchState.lastMediaItemKey == null && remapped.coldLaunchState.lastMediaItemKey != null) {
                current.coldLaunchState.copy(
                    lastMediaItemKey = remapped.coldLaunchState.lastMediaItemKey,
                    lastMediaType = remapped.coldLaunchState.lastMediaType,
                    lastMediaPositionMs = remapped.coldLaunchState.lastMediaPositionMs,
                    lastMediaDurationMs = remapped.coldLaunchState.lastMediaDurationMs,
                    lastMediaTitle = remapped.coldLaunchState.lastMediaTitle,
                )
            } else {
                current.coldLaunchState
            },
            audiobooks = mergeAudiobooks(current.audiobooks, remapped.audiobooks),
            audiobookSettings = if (remapped.schemaVersion >= 3) remapped.audiobookSettings else current.audiobookSettings,
            audiobookStats = AudiobookStatsState(
                totalListenedMs = maxOf(current.audiobookStats.totalListenedMs, remapped.audiobookStats.totalListenedMs),
                completedBookCount = maxOf(current.audiobookStats.completedBookCount, remapped.audiobookStats.completedBookCount),
            ),
        )
    }

    /**
     * Replaces snapshot-managed library metadata and non-secret UI preferences from [backup].
     * Never deletes media files or API keys / cookies.
     */
    fun replaceWith(
        current: LibraryPrefsState,
        backup: LibraryLayoutBackup,
        keyRemap: Map<String, String> = emptyMap(),
    ): LibraryPrefsState {
        val remapped = applyKeyRemapToBackup(backup, keyRemap)
        val ui = remapped.uiPreferences
        val safeCold = remapped.coldLaunchState.copy(
            lastTabName = ColdLaunchStateResolver.restoreTopTab(remapped.coldLaunchState.lastTabName).name,
            lastAudioSubTabName = ColdLaunchStateResolver.restoreAudioSubTab(remapped.coldLaunchState.lastAudioSubTabName).name,
            lastVideosFolderId = ColdLaunchStateResolver.restoreFolderId(
                remapped.coldLaunchState.lastVideosFolderId,
                remapped.videoFolders,
            ),
            lastPodcastsFolderId = ColdLaunchStateResolver.restoreFolderId(
                remapped.coldLaunchState.lastPodcastsFolderId,
                remapped.podcastFolders,
            ),
        )
        return current.copy(
            videoFolders = remapped.videoFolders,
            podcastFolders = remapped.podcastFolders,
            podcastKeys = remapped.podcastKeys,
            hiddenAudioKeys = if (remapped.schemaVersion >= 2) remapped.hiddenAudioKeys else current.hiddenAudioKeys,
            metadataOverrides = remapped.metadataOverrides,
            recentTracks = remapped.recentTracks,
            podcastResume = remapped.podcastResume,
            removedRecentKeys = remapped.removedRecentKeys,
            coldLaunchState = safeCold,
            transcriptFontFamily = ui.transcriptFontFamily?.let { name ->
                TranscriptFontFamily.entries.firstOrNull { it.name == name }
            } ?: current.transcriptFontFamily,
            transcriptTextSizeSp = ui.transcriptTextSizeSp?.let {
                TranscriptHelpers.clampTextSizeSp(it)
            } ?: current.transcriptTextSizeSp,
            podcastPlaybackSpeed = ui.podcastPlaybackSpeed?.coerceIn(0.5f, 2.5f) ?: current.podcastPlaybackSpeed,
            musicPlaybackSpeed = ui.musicPlaybackSpeed?.coerceIn(0.5f, 2.5f) ?: current.musicPlaybackSpeed,
            lastAudioDownloadDest = ui.lastAudioDownloadDest?.let { name ->
                MediaDownloadDestination.entries.firstOrNull { it.name == name }
                    ?.let(DownloadDestinationRouter::resolveAudioDestination)
            } ?: current.lastAudioDownloadDest,
            lastAudioDownloadFolderId = ColdLaunchStateResolver.restoreFolderId(
                ui.lastAudioDownloadFolderId,
                remapped.podcastFolders,
            ),
            lastVideoDownloadDest = ui.lastVideoDownloadDest?.let { name ->
                MediaDownloadDestination.entries.firstOrNull { it.name == name }
                    ?.let(DownloadDestinationRouter::resolveVideoDestination)
            } ?: current.lastVideoDownloadDest,
            lastVideoDownloadFolderId = ColdLaunchStateResolver.restoreFolderId(
                ui.lastVideoDownloadFolderId,
                remapped.videoFolders,
            ),
            audiobooks = if (remapped.schemaVersion >= 3) {
                AudiobookEngineHelpers.deduplicateAudiobooks(remapped.audiobooks)
            } else {
                current.audiobooks
            },
            audiobookSettings = if (remapped.schemaVersion >= 3) remapped.audiobookSettings else current.audiobookSettings,
            audiobookStats = if (remapped.schemaVersion >= 3) remapped.audiobookStats else current.audiobookStats,
        )
    }

    private fun mergeAudiobooks(
        existing: List<AudiobookEntry>,
        incoming: List<AudiobookEntry>,
    ): List<AudiobookEntry> {
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return AudiobookEngineHelpers.deduplicateAudiobooks(incoming)
        val byId = LinkedHashMap<String, AudiobookEntry>()
        existing.forEach { byId[it.id] = it }
        incoming.forEach { inc ->
            val cur = byId[inc.id]
            if (cur == null) {
                byId[inc.id] = inc
            } else {
                val preferIncoming = inc.lastPlayedAtMs >= cur.lastPlayedAtMs
                val primary = if (preferIncoming) inc else cur
                val secondary = if (preferIncoming) cur else inc
                val mergedHistory = (cur.listeningHistory + inc.listeningHistory)
                    .sortedBy { it.recordedAtMs }
                    .takeLast(AudiobookEngineHelpers.MAX_HISTORY_PER_BOOK)
                val keepSecondaryEbook = !primary.hasAttachedEbook && secondary.hasAttachedEbook
                val keepSecondarySync = primary.syncMapPath.isNullOrBlank() && !secondary.syncMapPath.isNullOrBlank()
                val keepSecondaryEbookSync = primary.ebookSyncPath.isNullOrBlank() && !secondary.ebookSyncPath.isNullOrBlank()
                val keepSecondaryTranscript = primary.transcriptPath.isNullOrBlank() && !secondary.transcriptPath.isNullOrBlank()
                byId[inc.id] = primary.copy(
                    listeningHistory = mergedHistory,
                    ebookUriString = if (keepSecondaryEbook) secondary.ebookUriString else primary.ebookUriString,
                    ebookFormat = if (keepSecondaryEbook) secondary.ebookFormat else primary.ebookFormat,
                    ebookDisplayName = if (keepSecondaryEbook) secondary.ebookDisplayName else primary.ebookDisplayName,
                    ebookChapterIndex = if (keepSecondaryEbook) secondary.ebookChapterIndex else primary.ebookChapterIndex,
                    ebookPageIndex = if (keepSecondaryEbook) secondary.ebookPageIndex else primary.ebookPageIndex,
                    ebookScrollOffsetPx = if (keepSecondaryEbook) secondary.ebookScrollOffsetPx else primary.ebookScrollOffsetPx,
                    syncMapPath = if (keepSecondarySync) secondary.syncMapPath else primary.syncMapPath,
                    syncOffsetMs = if (keepSecondarySync) secondary.syncOffsetMs else primary.syncOffsetMs,
                    syncModeLabel = if (keepSecondarySync) secondary.syncModeLabel else primary.syncModeLabel,
                    ebookSyncPath = if (keepSecondaryEbookSync) secondary.ebookSyncPath else primary.ebookSyncPath,
                    ebookSyncModeLabel = if (keepSecondaryEbookSync) secondary.ebookSyncModeLabel else primary.ebookSyncModeLabel,
                    transcriptPath = if (keepSecondaryTranscript) secondary.transcriptPath else primary.transcriptPath,
                    transcriptModeLabel = if (keepSecondaryTranscript) secondary.transcriptModeLabel else primary.transcriptModeLabel,
                )
            }
        }
        return AudiobookEngineHelpers.deduplicateAudiobooks(byId.values.toList())
    }

    fun mergePlaylists(
        existing: List<AudioPlaylist>,
        incoming: List<BackupPlaylistEntry>,
        replaceExisting: Boolean,
        keyRemap: Map<String, String> = emptyMap(),
    ): List<AudioPlaylist> {
        fun mapId(id: String) = resolveRemappedKey(id, keyRemap)
        val mappedIncoming = incoming.map { entry ->
            AudioPlaylist(
                id = entry.id,
                name = entry.name,
                trackIds = entry.trackIds.map(::mapId).distinct(),
                sourcePlaylistUrl = entry.sourcePlaylistUrl,
                createdAtMs = if (entry.createdAtMs > 0L) entry.createdAtMs else System.currentTimeMillis(),
            )
        }
        if (replaceExisting) return mappedIncoming
        val byId = LinkedHashMap<String, AudioPlaylist>()
        existing.forEach { byId[it.id] = it }
        mappedIncoming.forEach { inc ->
            val cur = byId[inc.id]
            if (cur == null) {
                byId[inc.id] = inc
            } else {
                byId[inc.id] = cur.copy(
                    name = inc.name.ifBlank { cur.name },
                    trackIds = (cur.trackIds + inc.trackIds).distinct(),
                    sourcePlaylistUrl = inc.sourcePlaylistUrl ?: cur.sourcePlaylistUrl,
                )
            }
        }
        return byId.values.toList()
    }

    fun applyUiPreferencesToAppSettings(
        current: AppSettings,
        prefs: BackupUiPreferences,
    ): AppSettings {
        return current.copy(
            themeMode = prefs.themeMode?.let { name ->
                ThemeMode.entries.firstOrNull { it.name == name }
            } ?: current.themeMode,
            podcastAutoResumeEnabled = prefs.podcastAutoResumeEnabled ?: current.podcastAutoResumeEnabled,
            floatingMusicBarEnabled = prefs.floatingMusicBarEnabled ?: current.floatingMusicBarEnabled,
            floatingBarOpacity = prefs.floatingBarOpacity?.coerceIn(0.3f, 1.0f) ?: current.floatingBarOpacity,
            defaultVideoMaxHeight = prefs.defaultVideoMaxHeight?.takeIf { it > 0 } ?: current.defaultVideoMaxHeight,
            defaultSourceLang = prefs.defaultSourceLang?.takeIf { it.isNotBlank() } ?: current.defaultSourceLang,
            playerSeekStepSec = prefs.playerSeekStepSec?.coerceIn(5, 60) ?: current.playerSeekStepSec,
            subtitleFontSize = prefs.subtitleFontSize?.coerceIn(16, 120) ?: current.subtitleFontSize,
            subtitleBorderSize = prefs.subtitleBorderSize?.coerceIn(0, 10) ?: current.subtitleBorderSize,
            subtitleBoxEnabled = prefs.subtitleBoxEnabled ?: current.subtitleBoxEnabled,
            subtitleDelaySec = prefs.subtitleDelaySec ?: current.subtitleDelaySec,
            autoOpenPlayerOnReady = prefs.autoOpenPlayerOnReady ?: current.autoOpenPlayerOnReady,
        )
    }

    fun extractUiPreferences(
        settings: AppSettings,
        prefs: LibraryPrefsState,
    ): BackupUiPreferences {
        return BackupUiPreferences(
            themeMode = settings.themeMode.name,
            transcriptFontFamily = prefs.transcriptFontFamily.name,
            transcriptTextSizeSp = prefs.transcriptTextSizeSp,
            podcastPlaybackSpeed = prefs.podcastPlaybackSpeed,
            musicPlaybackSpeed = prefs.musicPlaybackSpeed,
            lastAudioDownloadDest = prefs.lastAudioDownloadDest.name,
            lastAudioDownloadFolderId = prefs.lastAudioDownloadFolderId,
            lastVideoDownloadDest = prefs.lastVideoDownloadDest.name,
            lastVideoDownloadFolderId = prefs.lastVideoDownloadFolderId,
            podcastAutoResumeEnabled = settings.podcastAutoResumeEnabled,
            floatingMusicBarEnabled = settings.floatingMusicBarEnabled,
            floatingBarOpacity = settings.floatingBarOpacity,
            defaultVideoMaxHeight = settings.defaultVideoMaxHeight,
            defaultSourceLang = settings.defaultSourceLang,
            playerSeekStepSec = settings.playerSeekStepSec,
            subtitleFontSize = settings.subtitleFontSize,
            subtitleBorderSize = settings.subtitleBorderSize,
            subtitleBoxEnabled = settings.subtitleBoxEnabled,
            subtitleDelaySec = settings.subtitleDelaySec,
            autoOpenPlayerOnReady = settings.autoOpenPlayerOnReady,
        )
    }

    fun buildSummary(
        backup: LibraryLayoutBackup,
        replacedExisting: Boolean,
        relinkedItemCount: Int = 0,
    ): LibraryLayoutImportSummary {
        return LibraryLayoutImportSummary(
            replacedExisting = replacedExisting,
            videoFolderCount = backup.videoFolders.size,
            podcastFolderCount = backup.podcastFolders.size,
            podcastKeyCount = backup.podcastKeys.size,
            uploadDateCount = backup.videoUploadDates.size,
            resumeEntryCount = backup.podcastResume.size,
            playlistCount = backup.playlists.size,
            relinkedItemCount = relinkedItemCount,
        )
    }

    private fun mergeFolderLists(
        existing: List<PodcastFolder>,
        incoming: List<PodcastFolder>,
    ): List<PodcastFolder> {
        val byId = LinkedHashMap<String, PodcastFolder>()
        existing.forEach { byId[it.id] = it }
        incoming.forEach { inc ->
            val cur = byId[inc.id]
            if (cur == null) {
                byId[inc.id] = inc.copy(itemKeys = CanonicalMediaIdentity.deduplicateFolderItemKeys(inc.itemKeys))
            } else {
                val mergedItems = CanonicalMediaIdentity.deduplicateFolderItemKeys(cur.itemKeys + inc.itemKeys)
                val preferredParent = if (inc.updatedAtMs > cur.updatedAtMs) inc.parentFolderId else cur.parentFolderId
                val preferredName = if (inc.updatedAtMs > cur.updatedAtMs) inc.name else cur.name
                byId[inc.id] = cur.copy(
                    name = preferredName,
                    parentFolderId = preferredParent,
                    itemKeys = mergedItems,
                    updatedAtMs = maxOf(cur.updatedAtMs, inc.updatedAtMs),
                )
            }
        }
        return byId.values.toList()
    }
}
