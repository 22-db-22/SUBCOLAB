package com.subcolab.android.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Organization-only backup payload for manual `Export / Import Layout (.json)`.
 * Intentionally excludes media bytes, Hidden Vault contents, cookies, and API keys.
 */
@Serializable
data class LibraryLayoutBackup(
    val version: Int = LibraryLayoutBackupCodec.CURRENT_SCHEMA_VERSION,
    val exportedAtMs: Long = 0L,
    val videoFolders: List<PodcastFolder> = emptyList(),
    val podcastFolders: List<PodcastFolder> = emptyList(),
    val podcastKeys: Set<String> = emptySet(),
    val videoUploadDates: Map<String, String> = emptyMap(),
    val podcastResume: Map<String, PodcastResumeState> = emptyMap(),
    val removedRecentKeys: Set<String> = emptySet(),
)

data class LibraryLayoutImportSummary(
    val replacedExisting: Boolean,
    val videoFolderCount: Int,
    val podcastFolderCount: Int,
    val podcastKeyCount: Int,
    val uploadDateCount: Int,
    val resumeEntryCount: Int,
) {
    fun toUserMessage(): String {
        val mode = if (replacedExisting) "Replaced" else "Merged"
        return "$mode layout: $videoFolderCount video folder(s), $podcastFolderCount podcast folder(s), " +
            "$podcastKeyCount podcast link(s), $resumeEntryCount resume mark(s)"
    }
}

/**
 * Pure JVM-testable codec and merge/replace reducer for [LibraryLayoutBackup].
 */
object LibraryLayoutBackupCodec {
    const val CURRENT_SCHEMA_VERSION = 1

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val forbiddenKeys = setOf(
        "geminiApiKey",
        "gemini_api_key",
        "apiKey",
        "api_key",
        "cookies",
        "oauthToken",
        "accessToken",
    )

    fun buildBackup(
        prefs: LibraryPrefsState,
        videoUploadDates: Map<String, String>,
        exportedAtMs: Long = System.currentTimeMillis(),
    ): LibraryLayoutBackup {
        return LibraryLayoutBackup(
            version = CURRENT_SCHEMA_VERSION,
            exportedAtMs = exportedAtMs,
            videoFolders = prefs.videoFolders,
            podcastFolders = prefs.podcastFolders,
            podcastKeys = prefs.podcastKeys,
            videoUploadDates = videoUploadDates
                .filterKeys { it.isNotBlank() }
                .filterValues { it.isNotBlank() },
            podcastResume = prefs.podcastResume,
            removedRecentKeys = prefs.removedRecentKeys,
        )
    }

    fun encode(backup: LibraryLayoutBackup): String {
        return json.encodeToString(backup.copy(version = CURRENT_SCHEMA_VERSION))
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

        val versionEl = obj["version"]
            ?: return Result.failure(IllegalArgumentException("Missing backup schema 'version' field."))
        val version = runCatching { versionEl.jsonPrimitive.intOrNull }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid backup schema 'version' value."))
        if (version != CURRENT_SCHEMA_VERSION) {
            return Result.failure(
                IllegalArgumentException("Unsupported backup version $version (expected $CURRENT_SCHEMA_VERSION)."),
            )
        }

        val parsed = runCatching {
            json.decodeFromString<LibraryLayoutBackup>(trimmed)
        }.getOrElse { err ->
            return Result.failure(
                IllegalArgumentException("Malformed backup payload: ${err.message ?: "parse error"}"),
            )
        }

        // Guard against unexpected secret keys leaking into custom backups (informational check only).
        val cleanDates = parsed.videoUploadDates
            .filterKeys { it.isNotBlank() && it !in forbiddenKeys }
            .filterValues { it.isNotBlank() }

        return Result.success(
            parsed.copy(
                version = CURRENT_SCHEMA_VERSION,
                videoUploadDates = cleanDates,
                podcastKeys = parsed.podcastKeys.filterTo(LinkedHashSet()) { it.isNotBlank() },
                removedRecentKeys = parsed.removedRecentKeys.filterTo(LinkedHashSet()) { it.isNotBlank() },
            ),
        )
    }

    /**
     * Non-destructive merge: keeps all existing folders, items, podcast keys, and resume entries,
     * unioning incoming items and choosing the newer resume state when both exist.
     */
    fun mergeInto(
        current: LibraryPrefsState,
        backup: LibraryLayoutBackup,
    ): LibraryPrefsState {
        return current.copy(
            videoFolders = mergeFolderLists(current.videoFolders, backup.videoFolders),
            podcastFolders = mergeFolderLists(current.podcastFolders, backup.podcastFolders),
            podcastKeys = LinkedHashSet<String>().apply {
                addAll(current.podcastKeys)
                addAll(backup.podcastKeys)
            },
            podcastResume = LinkedHashMap<String, PodcastResumeState>(current.podcastResume).apply {
                backup.podcastResume.forEach { (key, incoming) ->
                    val existing = get(key)
                    if (existing == null || incoming.updatedAtMs >= existing.updatedAtMs) {
                        put(key, incoming)
                    }
                }
            },
            removedRecentKeys = LinkedHashSet<String>().apply {
                addAll(current.removedRecentKeys)
                addAll(backup.removedRecentKeys)
            },
        )
    }

    /**
     * Replaces only layout organization fields from [backup]. Leaves hidden tracks, dismissed
     * banners, playback speeds, and metadata overrides untouched.
     */
    fun replaceWith(
        current: LibraryPrefsState,
        backup: LibraryLayoutBackup,
    ): LibraryPrefsState {
        return current.copy(
            videoFolders = backup.videoFolders,
            podcastFolders = backup.podcastFolders,
            podcastKeys = backup.podcastKeys,
            podcastResume = backup.podcastResume,
            removedRecentKeys = backup.removedRecentKeys,
        )
    }

    fun buildSummary(
        backup: LibraryLayoutBackup,
        replacedExisting: Boolean,
    ): LibraryLayoutImportSummary {
        return LibraryLayoutImportSummary(
            replacedExisting = replacedExisting,
            videoFolderCount = backup.videoFolders.size,
            podcastFolderCount = backup.podcastFolders.size,
            podcastKeyCount = backup.podcastKeys.size,
            uploadDateCount = backup.videoUploadDates.size,
            resumeEntryCount = backup.podcastResume.size,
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
                byId[inc.id] = inc
            } else {
                val mergedItems = LinkedHashSet<String>().apply {
                    addAll(cur.itemKeys)
                    addAll(inc.itemKeys)
                }.toList()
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
