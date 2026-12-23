package com.subcolab.android.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.subcolab.android.SubcolabApp
import com.subcolab.android.media.BatchListEngine
import com.subcolab.android.media.BatchListItem
import com.subcolab.android.media.BatchListItemStatus
import com.subcolab.android.media.BatchOutputMode
import com.subcolab.android.media.BatchSearchCandidate
import com.subcolab.android.media.BatchWorkflowMode
import com.subcolab.android.media.PersistedBatchListJob
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.WorkflowMode
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.util.MediaDateFormatter
import com.subcolab.android.util.MediaStoreSaver
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BatchListSheetDialog(
    existingTitlesLower: Set<String>,
    existingUrlsLower: Set<String>,
    defaultVideoMaxHeight: Int,
    onEnqueueDownloadUrl: (
        url: String,
        mode: WorkflowMode,
        videoMaxHeight: Int,
        audioQuality: AudioQualityPreference,
    ) -> Unit,
    onPlayDownloadedItem: (title: String, outputMode: BatchOutputMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as SubcolabApp
    val scope = rememberCoroutineScope()

    var rawInput by remember { mutableStateOf("") }
    var outputMode by remember { mutableStateOf(BatchOutputMode.AUTO) }
    var workflowMode by remember { mutableStateOf(BatchWorkflowMode.AUTO) }
    var audioQuality by remember { mutableStateOf(AudioQualityPreference.BEST_OPUS) }
    var videoHeight by remember { mutableStateOf(defaultVideoMaxHeight) }

    var activeJob by remember { mutableStateOf<PersistedBatchListJob?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var activeItemId by remember { mutableStateOf<String?>(null) }
    val skippedItemIds = remember { mutableSetOf<String>() }
    var runnerJob by remember { mutableStateOf<Job?>(null) }

    // Restore persisted batch job for resume/retry
    LaunchedEffect(Unit) {
        val loaded = BatchListEngine.loadJob(context)
        if (loaded != null && loaded.items.isNotEmpty()) {
            activeJob = loaded
            outputMode = loaded.outputMode
            workflowMode = loaded.workflowMode
            audioQuality = loaded.audioQuality
            videoHeight = loaded.videoMaxHeight
        }
    }

    // Zero-idle cleanup: cancel any running search and drop in-memory candidates/input when closed
    DisposableEffect(Unit) {
        onDispose {
            activeItemId?.let { BatchListEngine.cancelProcessForItem(it) }
            activeItemId = null
            runnerJob?.cancel()
            runnerJob = null
            activeJob?.let { BatchListEngine.saveJob(context, it) }
            activeJob = null
            rawInput = ""
        }
    }

    val txtPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.onSuccess { text ->
            if (!text.isNullOrBlank()) {
                rawInput = text
                val label = if (BatchListEngine.isCsvInput(text)) "Loaded CSV playlist" else "Loaded text list"
                Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
            }
        }.onFailure { err ->
            Toast.makeText(context, "Could not read file: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun persistAndSet(job: PersistedBatchListJob) {
        val compacted = BatchListEngine.compactForPersistence(job)
        activeJob = compacted
        BatchListEngine.saveJob(context, compacted)
    }

    fun enqueueCandidate(
        item: BatchListItem,
        cand: BatchSearchCandidate,
        curJob: PersistedBatchListJob,
        resolvedModeOverride: BatchOutputMode? = null,
        usedAudioFallback: Boolean = item.usedAudioFallback,
    ): BatchListItem {
        val effectiveMode = resolvedModeOverride
            ?: item.resolvedOutputMode
            ?: curJob.outputMode.takeUnless { it == BatchOutputMode.AUTO }
            ?: BatchListEngine.classifyAutoOutputMode(cand.url, item.rawLine, item.sourceHint)
        val wf = if (effectiveMode == BatchOutputMode.AUDIO) {
            WorkflowMode.DIRECT_AUDIO_ONLY
        } else {
            WorkflowMode.DIRECT_VIDEO_ONLY
        }
        onEnqueueDownloadUrl(cand.url, wf, curJob.videoMaxHeight, curJob.audioQuality)
        return item.copy(
            status = BatchListItemStatus.DOWNLOADED,
            chosenCandidate = cand,
            resolvedOutputMode = effectiveMode,
            usedAudioFallback = usedAudioFallback,
            durationSec = if (cand.durationSec > 0) cand.durationSec else item.durationSec,
            uploadDate = cand.uploadDate ?: item.uploadDate,
            savedPath = if (effectiveMode == BatchOutputMode.AUDIO) "Music/SUBCOLAB" else "Movies/SUBCOLAB",
            failureReason = null,
        )
    }

    fun startSearchAndQueue(seedJob: PersistedBatchListJob, onlyStatuses: Set<BatchListItemStatus>? = null) {
        runnerJob?.cancel()
        runnerJob = scope.launch {
            isWorking = true
            skippedItemIds.clear()
            var cur = seedJob
            persistAndSet(cur)
            val total = cur.items.size
            val existingCanonicalUrls = existingUrlsLower.map { BatchListEngine.canonicalMediaUrlKey(it) }.toSet()

            for (idx in cur.items.indices) {
                val item = cur.items[idx]
                if (!item.selected) continue
                if (onlyStatuses != null && item.status !in onlyStatuses) continue
                if (cur.workflowMode == BatchWorkflowMode.PREVIEW_FIRST && item.candidates.isNotEmpty() && item.chosenCandidate != null) {
                    val updated = enqueueCandidate(item, item.chosenCandidate, cur)
                    cur = cur.copy(items = cur.items.toMutableList().apply { set(idx, updated) })
                    persistAndSet(cur)
                    continue
                }

                val itemCanonKey = item.directUrl?.let { BatchListEngine.canonicalMediaUrlKey(it) }
                val dupBeforeSearch = !item.forceRedownload && (
                    (itemCanonKey != null && itemCanonKey in existingCanonicalUrls) ||
                        (!item.isDirectUrl && BatchListEngine.isDuplicateOfExisting(
                            itemTitle = item.title,
                            candidateUrl = null,
                            candidateTitle = null,
                            existingTitlesLower = existingTitlesLower,
                            existingUrlsLower = existingUrlsLower,
                        ))
                    )
                if (dupBeforeSearch) {
                    val updated = item.copy(status = BatchListItemStatus.DUPLICATE_SKIPPED, failureReason = "Already in library")
                    cur = cur.copy(items = cur.items.toMutableList().apply { set(idx, updated) })
                    persistAndSet(cur)
                    continue
                }

                activeItemId = item.id
                statusText = if (item.isDirectUrl) {
                    "Probing ${idx + 1}/$total: ${item.title}"
                } else {
                    "Searching ${idx + 1}/$total: ${item.title}"
                }
                val resolution = BatchListEngine.resolveItemWithMode(
                    context = context,
                    item = item,
                    requestedMode = cur.outputMode,
                    addPoliteDelay = idx > 0 && !item.isDirectUrl,
                    cookiesFile = app.settingsRepository.cookiesFile,
                )
                if (item.id in skippedItemIds) {
                    val skippedUpdated = item.copy(
                        status = BatchListItemStatus.SKIPPED,
                        failureReason = "Skipped by user",
                    )
                    cur = cur.copy(items = cur.items.toMutableList().apply { set(idx, skippedUpdated) })
                    persistAndSet(cur)
                    activeItemId = null
                    continue
                }
                val resolvedItem = item.copy(
                    title = resolution.probedTitle?.takeIf { it.isNotBlank() } ?: item.title,
                    resolvedOutputMode = resolution.resolvedMode,
                    usedAudioFallback = resolution.usedAudioFallback,
                    durationSec = if (resolution.probedDurationSec > 0) resolution.probedDurationSec else item.durationSec,
                    uploadDate = resolution.probedUploadDate ?: item.uploadDate,
                )

                val cands = resolution.candidates
                val top = cands.firstOrNull()
                val topCanon = top?.url?.let { BatchListEngine.canonicalMediaUrlKey(it) }
                val updated = when {
                    top == null -> resolvedItem.copy(
                        status = BatchListItemStatus.FAILED,
                        candidates = emptyList(),
                        failureReason = resolution.failureReason ?: "No matching media found",
                    )
                    !resolvedItem.forceRedownload && (
                        (topCanon != null && topCanon in existingCanonicalUrls) ||
                            BatchListEngine.isDuplicateOfExisting(
                                itemTitle = resolvedItem.title,
                                candidateUrl = top.url,
                                candidateTitle = top.title,
                                existingTitlesLower = existingTitlesLower,
                                existingUrlsLower = existingUrlsLower,
                            )
                        ) -> resolvedItem.copy(
                        status = BatchListItemStatus.DUPLICATE_SKIPPED,
                        candidates = cands.take(3),
                        chosenCandidate = top,
                        failureReason = "Already in library",
                    )
                    cur.workflowMode == BatchWorkflowMode.PREVIEW_FIRST -> resolvedItem.copy(
                        status = BatchListItemStatus.READY,
                        candidates = cands.take(3),
                        chosenCandidate = top,
                    )
                    resolvedItem.isDirectUrl || top.score >= BatchListEngine.HIGH_CONFIDENCE_SCORE ->
                        enqueueCandidate(
                            item = resolvedItem,
                            cand = top,
                            curJob = cur,
                            resolvedModeOverride = resolution.resolvedMode,
                            usedAudioFallback = resolution.usedAudioFallback,
                        )
                    else -> resolvedItem.copy(
                        status = BatchListItemStatus.NEEDS_REVIEW,
                        candidates = cands.take(3),
                        chosenCandidate = top,
                        failureReason = "Low confidence match — pick one",
                    )
                }
                cur = cur.copy(items = cur.items.toMutableList().apply { set(idx, updated) })
                persistAndSet(cur)
                activeItemId = null
            }
            activeItemId = null
            isWorking = false
            statusText = ""
        }
    }

    fun parseInputAndRun() {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            Toast.makeText(context, "Paste a list or import a .txt / .csv file first.", Toast.LENGTH_SHORT).show()
            return
        }
        runnerJob?.cancel()
        runnerJob = scope.launch {
            isWorking = true
            statusText = "Parsing list offline..."
            val offline = BatchListEngine.parseLinesOffline(trimmed)
            if (offline.items.isEmpty()) {
                isWorking = false
                statusText = ""
                Toast.makeText(context, "No valid entries found in the list.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            var finalItems = offline.items
            if (offline.ambiguousIndices.isNotEmpty()) {
                val apiKey = app.settingsRepository.getGeminiApiKey()
                if (!apiKey.isNullOrBlank()) {
                    statusText = "Refining ${offline.ambiguousIndices.size} messy line(s) in 1 Gemini request..."
                    finalItems = BatchListEngine.refineAmbiguousItemsInOneCall(
                        geminiClient = app.geminiClient,
                        apiKey = apiKey,
                        items = finalItems,
                        ambiguousIndices = offline.ambiguousIndices,
                    )
                }
            }
            val newJob = PersistedBatchListJob(
                outputMode = outputMode,
                workflowMode = workflowMode,
                audioQuality = audioQuality,
                videoMaxHeight = videoHeight,
                items = finalItems,
            )
            persistAndSet(newJob)
            isWorking = false
            statusText = ""
            if (workflowMode == BatchWorkflowMode.AUTO) {
                startSearchAndQueue(newJob)
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = SubcolabColors.Obsidian,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Batch List Downloader",
                        color = SubcolabColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                    )
                    IconButton(
                        onClick = {
                            runnerJob?.cancel()
                            onDismiss()
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = SubcolabColors.TextSecondary)
                    }
                }

                val currentJob = activeJob
                if (currentJob == null) {
                    // ---- INPUT & TOGGLES ----
                    // Row 1: Output Mode (Auto | Audio | Video)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CompactToggleChip(
                            label = "Auto",
                            selected = outputMode == BatchOutputMode.AUTO,
                            onClick = { outputMode = BatchOutputMode.AUTO },
                            modifier = Modifier.weight(1f),
                        )
                        CompactToggleChip(
                            label = "Audio",
                            selected = outputMode == BatchOutputMode.AUDIO,
                            onClick = { outputMode = BatchOutputMode.AUDIO },
                            modifier = Modifier.weight(1f),
                        )
                        CompactToggleChip(
                            label = "Video",
                            selected = outputMode == BatchOutputMode.VIDEO,
                            onClick = { outputMode = BatchOutputMode.VIDEO },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Row 2: Workflow Mode (Auto Queue | Preview First)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CompactToggleChip(
                            label = "Auto Queue",
                            selected = workflowMode == BatchWorkflowMode.AUTO,
                            onClick = { workflowMode = BatchWorkflowMode.AUTO },
                            modifier = Modifier.weight(1f),
                        )
                        CompactToggleChip(
                            label = "Preview First",
                            selected = workflowMode == BatchWorkflowMode.PREVIEW_FIRST,
                            onClick = { workflowMode = BatchWorkflowMode.PREVIEW_FIRST },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Quality sub-chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when (outputMode) {
                            BatchOutputMode.AUDIO -> {
                                listOf(
                                    AudioQualityPreference.BEST_OVERALL to "Best",
                                    AudioQualityPreference.BEST_OPUS to "Opus",
                                    AudioQualityPreference.BEST_MP3 to "MP3",
                                ).forEach { (pref, lbl) ->
                                    CompactToggleChip(
                                        label = lbl,
                                        selected = audioQuality == pref,
                                        onClick = { audioQuality = pref },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            BatchOutputMode.VIDEO -> {
                                listOf(0 to "Best", 1080 to "1080p", 720 to "720p", 360 to "360p").forEach { (h, lbl) ->
                                    CompactToggleChip(
                                        label = lbl,
                                        selected = videoHeight == h,
                                        onClick = { videoHeight = h },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            BatchOutputMode.AUTO -> {
                                listOf(0 to "Best", 1080 to "1080p", 720 to "720p", 360 to "360p").forEach { (h, lbl) ->
                                    CompactToggleChip(
                                        label = lbl,
                                        selected = videoHeight == h,
                                        onClick = { videoHeight = h },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = rawInput,
                        onValueChange = { rawInput = it },
                        placeholder = {
                            Text(
                                "Paste links (one per line), numbered titles, or import .txt / .csv playlist...",
                                fontSize = 11.5.sp,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                txtPicker.launch(
                                    arrayOf(
                                        "text/plain",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "application/csv",
                                        "application/vnd.ms-excel",
                                    ),
                                )
                            },
                            enabled = !isWorking,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import .txt / .csv", fontSize = 12.sp)
                        }
                        Button(
                            onClick = { parseInputAndRun() },
                            enabled = !isWorking && rawInput.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.SagePrimary),
                        ) {
                            Icon(
                                imageVector = if (workflowMode == BatchWorkflowMode.AUTO) Icons.Default.Download else Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (workflowMode == BatchWorkflowMode.AUTO) "Find & Queue" else "Parse & Preview",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else {
                    // ---- PREVIEW / RESULTS SUMMARY ----
                    val downloaded = currentJob.items.filter { it.status == BatchListItemStatus.DOWNLOADED }
                    val needsReview = currentJob.items.filter { it.status == BatchListItemStatus.NEEDS_REVIEW }
                    val failed = currentJob.items.filter { it.status == BatchListItemStatus.FAILED }
                    val manualSkipped = currentJob.items.filter { it.status == BatchListItemStatus.SKIPPED }
                    val skipped = currentJob.items.filter { it.status == BatchListItemStatus.DUPLICATE_SKIPPED }
                    val readyCount = currentJob.items.count { it.status == BatchListItemStatus.READY && it.selected }
                    val pendingCount = currentJob.items.count { it.status == BatchListItemStatus.PENDING && it.selected }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SummaryStatBadge("Queued", downloaded.size, SubcolabColors.SuccessGreen, Modifier.weight(1f))
                        SummaryStatBadge("Review", needsReview.size, SubcolabColors.SubtitleYellow, Modifier.weight(1f))
                        SummaryStatBadge("Skipped", skipped.size + manualSkipped.size, SubcolabColors.GpuCyan, Modifier.weight(1f))
                        SummaryStatBadge("Failed", failed.size, SubcolabColors.DangerRed, Modifier.weight(1f))
                    }

                    if (isWorking && statusText.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text(
                                text = statusText,
                                color = SubcolabColors.GpuCyan,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val curActiveId = activeItemId
                            if (curActiveId != null) {
                                TextButton(
                                    onClick = {
                                        skippedItemIds.add(curActiveId)
                                        BatchListEngine.cancelProcessForItem(curActiveId)
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(26.dp),
                                ) {
                                    Text("Skip", fontSize = 11.sp, color = SubcolabColors.SubtitleYellow, fontWeight = FontWeight.Bold)
                                }
                            }
                            TextButton(
                                onClick = {
                                    activeItemId?.let { BatchListEngine.cancelProcessForItem(it) }
                                    activeItemId = null
                                    runnerJob?.cancel()
                                    isWorking = false
                                    statusText = ""
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(26.dp),
                            ) {
                                Text("Cancel", fontSize = 11.sp, color = SubcolabColors.DangerRed, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(currentJob.items, key = { _, it -> it.id }) { idx, item ->
                            BatchItemCard(
                                item = item,
                                outputMode = currentJob.outputMode,
                                isWorking = isWorking,
                                onToggleSelect = { checked ->
                                    persistAndSet(currentJob.copy(items = currentJob.items.toMutableList().apply { set(idx, item.copy(selected = checked)) }))
                                },
                                onEditQuery = { newQ ->
                                    persistAndSet(currentJob.copy(items = currentJob.items.toMutableList().apply { set(idx, item.copy(query = newQ)) }))
                                },
                                onPickCandidate = { cand ->
                                    val updated = enqueueCandidate(item, cand, currentJob)
                                    persistAndSet(currentJob.copy(items = currentJob.items.toMutableList().apply { set(idx, updated) }))
                                    Toast.makeText(context, "Queued: ${cand.title}", Toast.LENGTH_SHORT).show()
                                },
                                onPlay = {
                                    val playMode = item.resolvedOutputMode
                                        ?: currentJob.outputMode.takeUnless { it == BatchOutputMode.AUTO }
                                        ?: BatchOutputMode.AUDIO
                                    onPlayDownloadedItem(item.title, playMode)
                                },
                                onForceRedownload = {
                                    val updated = item.copy(status = BatchListItemStatus.PENDING, forceRedownload = true, selected = true)
                                    val nextJob = currentJob.copy(items = currentJob.items.toMutableList().apply { set(idx, updated) })
                                    persistAndSet(nextJob)
                                    startSearchAndQueue(nextJob, setOf(BatchListItemStatus.PENDING))
                                },
                            )
                        }
                    }

                    // Bottom Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (pendingCount > 0 || readyCount > 0) {
                            Button(
                                onClick = {
                                    startSearchAndQueue(
                                        currentJob,
                                        setOf(BatchListItemStatus.PENDING, BatchListItemStatus.READY),
                                    )
                                },
                                enabled = !isWorking,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SubcolabColors.SagePrimary),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = if (readyCount > 0) "Download ($readyCount)" else "Search ($pendingCount)",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (failed.isNotEmpty() || manualSkipped.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    startSearchAndQueue(
                                        currentJob,
                                        setOf(BatchListItemStatus.FAILED, BatchListItemStatus.SKIPPED),
                                    )
                                },
                                enabled = !isWorking,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    if (failed.isNotEmpty() && manualSkipped.isNotEmpty()) "Retry"
                                    else if (manualSkipped.isNotEmpty()) "Retry Skipped"
                                    else "Retry Failed",
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val report = BatchListEngine.buildSummaryReportText(currentJob)
                                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                val saved = MediaStoreSaver.savePublicDownloadTextFile(
                                    context = context,
                                    fileName = "subcolab_batch_$ts.txt",
                                    content = report,
                                )
                                if (saved != null) {
                                    Toast.makeText(context, "Saved ${saved.displayPath}", Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(context, "Could not save summary file.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text("Summary .txt", fontSize = 11.sp)
                        }
                        TextButton(
                            onClick = {
                                runnerJob?.cancel()
                                BatchListEngine.clearJob(context)
                                activeJob = null
                                isWorking = false
                                statusText = ""
                            },
                        ) {
                            Text("New", fontSize = 11.sp, color = SubcolabColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchItemCard(
    item: BatchListItem,
    outputMode: BatchOutputMode,
    isWorking: Boolean,
    onToggleSelect: (Boolean) -> Unit,
    onEditQuery: (String) -> Unit,
    onPickCandidate: (BatchSearchCandidate) -> Unit,
    onPlay: () -> Unit,
    onForceRedownload: () -> Unit,
) {
    val borderColor = when (item.status) {
        BatchListItemStatus.DOWNLOADED -> SubcolabColors.SuccessGreen.copy(alpha = 0.5f)
        BatchListItemStatus.NEEDS_REVIEW -> SubcolabColors.SubtitleYellow.copy(alpha = 0.6f)
        BatchListItemStatus.FAILED -> SubcolabColors.DangerRed.copy(alpha = 0.55f)
        BatchListItemStatus.DUPLICATE_SKIPPED,
        BatchListItemStatus.SKIPPED -> SubcolabColors.GpuCyan.copy(alpha = 0.45f)
        else -> SubcolabColors.BorderSubtle
    }
    Surface(
        color = SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.status == BatchListItemStatus.PENDING || item.status == BatchListItemStatus.READY) {
                    Checkbox(
                        checked = item.selected,
                        onCheckedChange = onToggleSelect,
                        enabled = !isWorking,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = "${item.number}. ${item.title}",
                    color = SubcolabColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when (item.status) {
                    BatchListItemStatus.DOWNLOADED -> IconButton(onClick = onPlay, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = SubcolabColors.SuccessGreen, modifier = Modifier.size(18.dp))
                    }
                    BatchListItemStatus.DUPLICATE_SKIPPED -> TextButton(
                        onClick = onForceRedownload,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) { Text("Re-get", fontSize = 10.5.sp, color = SubcolabColors.GpuCyan) }
                    BatchListItemStatus.SKIPPED -> TextButton(
                        onClick = onForceRedownload,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) { Text("Retry", fontSize = 10.5.sp, color = SubcolabColors.SubtitleYellow) }
                    BatchListItemStatus.NEEDS_REVIEW -> Icon(Icons.Default.Warning, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(16.dp))
                    BatchListItemStatus.FAILED -> Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = SubcolabColors.DangerRed, modifier = Modifier.size(16.dp))
                    else -> Unit
                }
            }

            // Per-item mode badge (VIDEO / AUDIO / AUDIO (fallback)), duration & upload date
            val previewMode = item.resolvedOutputMode ?: if (outputMode == BatchOutputMode.AUTO) {
                BatchListEngine.classifyAutoOutputMode(item.directUrl, item.rawLine, item.sourceHint)
            } else {
                outputMode
            }
            val badgeLabel = BatchListEngine.formatOutputBadgeLabel(previewMode, item.usedAudioFallback)
            val badgeColor = when {
                item.usedAudioFallback -> SubcolabColors.SubtitleYellow
                previewMode == BatchOutputMode.VIDEO -> SubcolabColors.GpuCyan
                else -> SubcolabColors.SagePrimary
            }
            val metaParts = buildList {
                if (item.isDirectUrl) add("Direct Link")
                MediaDateFormatter.formatDurationMs(item.durationSec * 1000L)?.let { add(it) }
                MediaDateFormatter.formatDisplayDate(item.uploadDate)?.let { add(it) }
            }
            if (badgeLabel.isNotBlank() || metaParts.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (badgeLabel.isNotBlank()) {
                        Surface(
                            color = badgeColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(0.5.dp, badgeColor.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                text = badgeLabel,
                                color = badgeColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" • "),
                            color = SubcolabColors.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (!item.duplicateWarning.isNullOrBlank()) {
                Surface(
                    color = SubcolabColors.SubtitleYellow.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(0.5.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = item.duplicateWarning,
                        color = SubcolabColors.SubtitleYellow,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            if (item.status == BatchListItemStatus.PENDING && !item.isDirectUrl) {
                OutlinedTextField(
                    value = item.query,
                    onValueChange = onEditQuery,
                    singleLine = true,
                    label = { Text("Search query", fontSize = 10.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isWorking,
                )
            }

            if (!item.failureReason.isNullOrBlank() && item.status != BatchListItemStatus.DOWNLOADED) {
                Text(
                    text = item.failureReason,
                    color = if (item.status == BatchListItemStatus.FAILED) SubcolabColors.DangerRed else SubcolabColors.TextSecondary,
                    fontSize = 10.5.sp,
                )
            }

            if ((item.status == BatchListItemStatus.NEEDS_REVIEW || item.status == BatchListItemStatus.READY) && item.candidates.isNotEmpty()) {
                item.candidates.take(3).forEach { cand ->
                    val isSelected = item.chosenCandidate?.url == cand.url
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPickCandidate(cand) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onPickCandidate(cand) },
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cand.title,
                                color = SubcolabColors.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val candDur = MediaDateFormatter.formatDurationMs(cand.durationSec * 1000L)
                            val candDate = MediaDateFormatter.formatDisplayDate(cand.uploadDate)
                            val candMeta = buildList {
                                add(cand.source)
                                add("score ${cand.score}")
                                if (candDur != null) add(candDur)
                                if (candDate != null) add(candDate)
                            }.joinToString(" • ")
                            Text(
                                text = candMeta,
                                color = SubcolabColors.TextSecondary,
                                fontSize = 9.5.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.22f) else SubcolabColors.SurfaceDark,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) SubcolabColors.SagePrimary else SubcolabColors.BorderSubtle),
        modifier = modifier.height(32.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                color = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SummaryStatBadge(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = count.toString(), color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(text = label, color = SubcolabColors.TextSecondary, fontSize = 9.5.sp)
        }
    }
}
