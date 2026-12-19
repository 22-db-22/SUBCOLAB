package com.subcolab.android.util

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-app crash catcher + bounded persistent milestone/error logger for SUBCOLAB Android.
 * - Records errors, warnings, crash stack traces, and key pipeline milestones (skips verbose d() noise).
 * - Persists logs to `filesDir/.subcolab_logs/app_events.log` with automatic 5-day age pruning and
 *   size-capped log rotation (max 1.5 MB total on disk + 350-entry in-memory ring buffer).
 * - Writes uncaught exceptions to `filesDir/last_crash.txt` before process exit.
 */
object AppLogger {

    const val MAX_ENTRIES = 350
    const val MAX_DISK_LOG_BYTES = 1_500_000L
    const val MAX_SINGLE_FILE_BYTES = 750_000L
    const val MAX_LOG_AGE_MS = 5L * 24L * 60L * 60L * 1000L

    const val DEDUP_WINDOW_MS = 5_000L

    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val LOG_DIR_NAME = ".subcolab_logs"
    private const val LOG_FILE_NAME = "app_events.log"
    private const val LOG_BACKUP_FILE_NAME = "app_events.log.1"
    private const val ENTRY_DELIMITER = "\n---LOG_END---\n"

    /**
     * Pure JVM-testable burst/consecutive deduplicator for noisy warning/error logs
     * (e.g. repeated FFmpeg/libmpv decoder frame errors). Zero threads or timers.
     */
    internal class LogDeduplicator(private val windowMs: Long = DEDUP_WINDOW_MS) {
        data class Pending(
            val level: String,
            val tag: String,
            val message: String,
            val firstTimestampMs: Long,
            var lastTimestampMs: Long,
            var suppressedCount: Int,
        )

        data class Decision(
            val emitSummary: Pending? = null,
            val emitCurrent: Boolean = true,
        )

        private var pending: Pending? = null

        fun shouldDedupLevel(level: String): Boolean = level == "W" || level == "E"

        fun offer(level: String, tag: String, message: String, nowMs: Long): Decision {
            val cur = pending
            if (cur != null && shouldDedupLevel(level) &&
                cur.level == level && cur.tag == tag && cur.message == message &&
                (nowMs - cur.firstTimestampMs) <= windowMs
            ) {
                cur.suppressedCount++
                cur.lastTimestampMs = nowMs
                return Decision(emitSummary = null, emitCurrent = false)
            }
            val flushed = cur?.takeIf { it.suppressedCount > 0 }
            pending = if (shouldDedupLevel(level)) {
                Pending(
                    level = level,
                    tag = tag,
                    message = message,
                    firstTimestampMs = nowMs,
                    lastTimestampMs = nowMs,
                    suppressedCount = 0,
                )
            } else {
                null
            }
            return Decision(emitSummary = flushed, emitCurrent = true)
        }

        fun flush(): Pending? {
            val flushed = pending?.takeIf { it.suppressedCount > 0 }
            pending = null
            return flushed
        }

        fun reset() {
            pending = null
        }
    }

    private val lock = Any()
    private val diskLock = Any()
    private val ringBuffer = ArrayDeque<String>(MAX_ENTRIES + 1)
    private val deduplicator = LogDeduplicator()
    private val crashHandlerInstalled = AtomicBoolean(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val entryDateFormat = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }
    private val legacyTimeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }
    private val exportFileNameFormat = ThreadLocal.withInitial {
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    }

    @Volatile
    private var crashFile: File? = null

    @Volatile
    private var logDir: File? = null

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val _lastCrashText = MutableStateFlow<String?>(null)
    val lastCrashText: StateFlow<String?> = _lastCrashText.asStateFlow()

    fun init(appContext: Context) {
        val cFile = File(appContext.filesDir, CRASH_FILE_NAME)
        crashFile = cFile
        val existingCrash = runCatching {
            if (cFile.exists() && cFile.length() > 0L) cFile.readText(Charsets.UTF_8) else null
        }.getOrNull()
        _lastCrashText.value = existingCrash?.takeIf { it.isNotBlank() }

        val dir = File(appContext.filesDir, LOG_DIR_NAME).apply {
            mkdirs()
            runCatching {
                val nomedia = File(this, ".nomedia")
                if (!nomedia.exists()) nomedia.createNewFile()
            }
        }
        logDir = dir

        persistScope.launch {
            loadAndPrunePersistedLogs(dir)
        }
    }

    fun installCrashHandler(appContext: Context) {
        init(appContext)
        if (!crashHandlerInstalled.compareAndSet(false, true)) return

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val report = buildCrashReport(thread, throwable)
                val target = crashFile ?: File(appContext.filesDir, CRASH_FILE_NAME)
                target.writeText(report, Charsets.UTF_8)
                Log.e("SubcolabCrash", report)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Verbose debug logs go to Logcat only and are intentionally excluded from persisted
     * diagnostic history to prevent noisy bloat.
     */
    fun d(tag: String, message: String) {
        runCatching { Log.d(tag, message) }
    }

    fun i(tag: String, message: String) {
        runCatching { Log.i(tag, message) }
        appendEntry("I", tag, message)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            runCatching { Log.w(tag, message, throwable) }
            appendEntry("W", tag, "$message (${throwable::class.simpleName}: ${throwable.message})")
        } else {
            runCatching { Log.w(tag, message) }
            appendEntry("W", tag, message)
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            runCatching { Log.e(tag, message, throwable) }
            val trace = runCatching { Log.getStackTraceString(throwable) }
                .getOrElse { throwable.stackTraceToString() }
                .lineSequence()
                .take(8)
                .joinToString("\n")
            appendEntry("E", tag, "$message\n$trace")
        } else {
            runCatching { Log.e(tag, message) }
            appendEntry("E", tag, message)
        }
    }

    fun clearLastCrash() {
        runCatching { crashFile?.delete() }
        _lastCrashText.value = null
    }

    fun clearLogs() {
        synchronized(lock) {
            deduplicator.reset()
            ringBuffer.clear()
            _logs.value = emptyList()
        }
        val dir = logDir
        if (dir != null) {
            persistScope.launch {
                synchronized(diskLock) {
                    runCatching { File(dir, LOG_FILE_NAME).delete() }
                    runCatching { File(dir, LOG_BACKUP_FILE_NAME).delete() }
                }
            }
        }
    }

    fun buildExportFileName(nowMs: Long = System.currentTimeMillis()): String {
        val stamp = exportFileNameFormat.get()?.format(Date(nowMs)) ?: nowMs.toString()
        return "subcolab_logs_$stamp.txt"
    }

    fun buildFullReport(): String {
        flushPendingDedupSummary()
        val snapshotLogs = loadCombinedPersistedAndLiveEntries()
        val crash = _lastCrashText.value
        val deviceLine = runCatching { "${Build.MANUFACTURER} ${Build.MODEL}" }.getOrDefault("Unknown")
        val androidLine = runCatching { "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" }.getOrDefault("Unknown")
        val abiLine = runCatching { Build.SUPPORTED_ABIS.joinToString(", ") }.getOrDefault("")
        return buildString {
            append("=== SUBCOLAB Debug Report ===\n")
            append("Generated: ").append(entryDateFormat.get()?.format(Date())).append('\n')
            append("Device: ").append(deviceLine).append('\n')
            append("Android: ").append(androidLine).append('\n')
            if (abiLine.isNotBlank()) {
                append("ABIs: ").append(abiLine).append('\n')
            }
            append('\n')

            if (!crash.isNullOrBlank()) {
                append("=== Last Uncaught Crash (last_crash.txt) ===\n")
                append(crash.trim()).append("\n\n")
            }

            append("=== Event & Error Logs (${snapshotLogs.size} entries) ===\n")
            if (snapshotLogs.isEmpty()) {
                append("(no log entries recorded yet)\n")
            } else {
                snapshotLogs.forEach { append(it).append('\n') }
            }
        }
    }

    internal fun formatLogEntry(
        level: String,
        tag: String,
        message: String,
        timestampMs: Long = System.currentTimeMillis(),
    ): String {
        val ts = entryDateFormat.get()?.format(Date(timestampMs))
            ?: legacyTimeFormat.get()?.format(Date(timestampMs))
            ?: "--:--:--"
        return "[$ts] $level/$tag: $message"
    }

    internal fun parseEntryTimestampMs(entry: String): Long? {
        if (!entry.startsWith("[")) return null
        val endBracket = entry.indexOf(']')
        if (endBracket <= 1) return null
        val stamp = entry.substring(1, endBracket).trim()
        if (stamp.length < 19) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).apply {
                isLenient = false
            }.parse(stamp)?.time
        }.getOrNull()
    }

    /**
     * Pure JVM-testable log pruner enforcing retention age ([maxAgeMs]), byte budget ([maxBytes]),
     * and max entry count ([maxEntries]) while preserving newest logs.
     */
    internal fun pruneAndCapLogEntries(
        entries: List<String>,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = MAX_LOG_AGE_MS,
        maxBytes: Long = MAX_DISK_LOG_BYTES,
        maxEntries: Int = MAX_ENTRIES,
    ): List<String> {
        if (entries.isEmpty()) return emptyList()
        val ageFiltered = entries.filter { raw ->
            val clean = raw.trim()
            if (clean.isEmpty()) return@filter false
            val ts = parseEntryTimestampMs(clean) ?: return@filter true
            (nowMs - ts) <= maxAgeMs
        }
        val cappedCount = if (maxEntries > 0 && ageFiltered.size > maxEntries) {
            ageFiltered.takeLast(maxEntries)
        } else {
            ageFiltered
        }
        if (maxBytes <= 0L) return cappedCount
        var totalBytes = 0L
        val keptReversed = ArrayList<String>(cappedCount.size)
        for (i in cappedCount.indices.reversed()) {
            val item = cappedCount[i]
            val itemBytes = item.toByteArray(Charsets.UTF_8).size.toLong() + 2L
            if (keptReversed.isNotEmpty() && totalBytes + itemBytes > maxBytes) {
                break
            }
            keptReversed.add(item)
            totalBytes += itemBytes
        }
        return keptReversed.asReversed()
    }

    private fun pushFormattedEntryLocked(entry: String) {
        while (ringBuffer.size >= MAX_ENTRIES) {
            ringBuffer.removeFirst()
        }
        ringBuffer.addLast(entry)
    }

    private fun flushPendingDedupSummary() {
        val summaryEntry: String
        synchronized(lock) {
            val flushed = deduplicator.flush() ?: return
            summaryEntry = formatLogEntry(
                level = flushed.level,
                tag = flushed.tag,
                message = "${flushed.message} (repeated ${flushed.suppressedCount} more time${if (flushed.suppressedCount == 1) "" else "s"})",
                timestampMs = flushed.lastTimestampMs,
            )
            pushFormattedEntryLocked(summaryEntry)
            _logs.value = ringBuffer.toList()
        }
        val dir = logDir
        if (dir != null) {
            persistScope.launch {
                appendEntryToDisk(dir, summaryEntry)
            }
        }
    }

    private fun appendEntry(level: String, tag: String, message: String) {
        val nowMs = System.currentTimeMillis()
        val entriesToPersist = ArrayList<String>(2)
        synchronized(lock) {
            val decision = deduplicator.offer(level, tag, message, nowMs)
            decision.emitSummary?.let { flushed ->
                val summary = formatLogEntry(
                    level = flushed.level,
                    tag = flushed.tag,
                    message = "${flushed.message} (repeated ${flushed.suppressedCount} more time${if (flushed.suppressedCount == 1) "" else "s"})",
                    timestampMs = flushed.lastTimestampMs,
                )
                pushFormattedEntryLocked(summary)
                entriesToPersist.add(summary)
            }
            if (decision.emitCurrent) {
                val entry = formatLogEntry(level = level, tag = tag, message = message, timestampMs = nowMs)
                pushFormattedEntryLocked(entry)
                entriesToPersist.add(entry)
            }
            if (entriesToPersist.isNotEmpty()) {
                _logs.value = ringBuffer.toList()
            }
        }
        val dir = logDir
        if (dir != null && entriesToPersist.isNotEmpty()) {
            persistScope.launch {
                entriesToPersist.forEach { appendEntryToDisk(dir, it) }
            }
        }
    }

    private fun loadAndPrunePersistedLogs(dir: File, nowMs: Long = System.currentTimeMillis()) {
        val loaded = synchronized(diskLock) {
            val backupFile = File(dir, LOG_BACKUP_FILE_NAME)
            val mainFile = File(dir, LOG_FILE_NAME)
            val rawEntries = ArrayList<String>()
            if (backupFile.exists() && backupFile.length() > 0L) {
                rawEntries.addAll(readSerializedEntries(backupFile))
            }
            if (mainFile.exists() && mainFile.length() > 0L) {
                rawEntries.addAll(readSerializedEntries(mainFile))
            }
            val prunedDisk = pruneAndCapLogEntries(
                entries = rawEntries,
                nowMs = nowMs,
                maxAgeMs = MAX_LOG_AGE_MS,
                maxBytes = MAX_DISK_LOG_BYTES,
                maxEntries = MAX_ENTRIES * 2,
            )
            if (prunedDisk.size != rawEntries.size || backupFile.exists()) {
                runCatching { backupFile.delete() }
                writeEntriesAtomically(mainFile, prunedDisk)
            }
            prunedDisk
        }
        if (loaded.isNotEmpty()) {
            synchronized(lock) {
                val combined = pruneAndCapLogEntries(
                    entries = loaded + ringBuffer.toList(),
                    nowMs = nowMs,
                    maxAgeMs = MAX_LOG_AGE_MS,
                    maxBytes = MAX_DISK_LOG_BYTES,
                    maxEntries = MAX_ENTRIES,
                ).distinct()
                ringBuffer.clear()
                combined.forEach { ringBuffer.addLast(it) }
                _logs.value = ringBuffer.toList()
            }
        }
    }

    private fun loadCombinedPersistedAndLiveEntries(): List<String> {
        val dir = logDir
        val diskEntries = if (dir != null) {
            synchronized(diskLock) {
                val out = ArrayList<String>()
                val backupFile = File(dir, LOG_BACKUP_FILE_NAME)
                val mainFile = File(dir, LOG_FILE_NAME)
                if (backupFile.exists()) out.addAll(readSerializedEntries(backupFile))
                if (mainFile.exists()) out.addAll(readSerializedEntries(mainFile))
                out
            }
        } else {
            emptyList()
        }
        val live = synchronized(lock) { ringBuffer.toList() }
        if (diskEntries.isEmpty()) return live
        val merged = LinkedHashSet<String>(diskEntries.size + live.size)
        merged.addAll(diskEntries)
        merged.addAll(live)
        return pruneAndCapLogEntries(
            entries = merged.toList(),
            nowMs = System.currentTimeMillis(),
            maxAgeMs = MAX_LOG_AGE_MS,
            maxBytes = MAX_DISK_LOG_BYTES,
            maxEntries = MAX_ENTRIES * 2,
        )
    }

    private fun appendEntryToDisk(dir: File, entry: String) {
        synchronized(diskLock) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                val mainFile = File(dir, LOG_FILE_NAME)
                val backupFile = File(dir, LOG_BACKUP_FILE_NAME)
                val serialized = entry + ENTRY_DELIMITER
                if (mainFile.exists() && mainFile.length() + serialized.length > MAX_SINGLE_FILE_BYTES) {
                    if (backupFile.exists()) backupFile.delete()
                    mainFile.renameTo(backupFile)
                }
                mainFile.appendText(serialized, Charsets.UTF_8)
            }
        }
    }

    private fun readSerializedEntries(file: File): List<String> {
        return runCatching {
            if (!file.exists() || file.length() <= 0L) return@runCatching emptyList()
            file.readText(Charsets.UTF_8)
                .split(ENTRY_DELIMITER)
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun writeEntriesAtomically(target: File, entries: List<String>) {
        runCatching {
            if (entries.isEmpty()) {
                target.delete()
                return
            }
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(entries.joinToString(ENTRY_DELIMITER, postfix = ENTRY_DELIMITER), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun buildCrashReport(thread: Thread, throwable: Throwable): String {
        val snapshotTail = synchronized(lock) { ringBuffer.takeLast(80) }
        return buildString {
            append("Crash Time: ").append(entryDateFormat.get()?.format(Date())).append('\n')
            append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" | Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("Thread: ").append(thread.name).append("\n\n")
            append("Stack Trace:\n")
            append(Log.getStackTraceString(throwable)).append('\n')
            if (snapshotTail.isNotEmpty()) {
                append("\nRecent Logs Before Crash:\n")
                snapshotTail.forEach { append(it).append('\n') }
            }
        }
    }
}
