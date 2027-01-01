package com.subcolab.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subcolab.android.model.MediaFolderTree
import com.subcolab.android.model.MoveDestinationResolver
import com.subcolab.android.model.MoveDestinationTab
import com.subcolab.android.model.MoveItemKind
import com.subcolab.android.model.PodcastFolder
import com.subcolab.android.ui.theme.SubcolabColors

/**
 * Unified compact "Move to…" popup shared across `Videos`, `Podcasts`, and `Audio`
 * 3-dot menus and multi-select bars. Executes strictly as a virtual metadata move.
 */
@Composable
fun MoveToDialog(
    title: String,
    subtitle: String? = null,
    itemKind: MoveItemKind,
    initialTab: MoveDestinationTab,
    initialFolderId: String? = null,
    videoFolders: List<PodcastFolder>,
    podcastFolders: List<PodcastFolder>,
    movingFolderId: String? = null,
    accentColor: Color = SubcolabColors.GpuCyan,
    onDismiss: () -> Unit,
    onCreateFolder: (tab: MoveDestinationTab, name: String, parentFolderId: String?) -> PodcastFolder?,
    onConfirm: (targetTab: MoveDestinationTab, targetFolderId: String?) -> Unit,
) {
    val validTabs = remember(itemKind) { MoveDestinationResolver.validTabsFor(itemKind) }
    var selectedTab by remember(itemKind, initialTab) {
        mutableStateOf(if (initialTab in validTabs) initialTab else validTabs.first())
    }
    var selectedFolderId by remember(itemKind, initialTab, initialFolderId) {
        mutableStateOf(initialFolderId)
    }
    var showNewFolderRow by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    val folderTargets = remember(itemKind, selectedTab, videoFolders, podcastFolders, movingFolderId) {
        MoveDestinationResolver.validFolderTargets(
            kind = itemKind,
            tab = selectedTab,
            videoFolders = videoFolders,
            podcastFolders = podcastFolders,
            movingFolderId = movingFolderId,
        )
    }
    val activePool = when (selectedTab) {
        MoveDestinationTab.VIDEOS -> videoFolders
        MoveDestinationTab.PODCASTS -> podcastFolders
        MoveDestinationTab.AUDIO, MoveDestinationTab.AUDIOBOOKS -> emptyList()
    }
    val showFoldersSection = selectedTab == MoveDestinationTab.VIDEOS || selectedTab == MoveDestinationTab.PODCASTS

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SubcolabColors.SurfaceDark,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (validTabs.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        validTabs.forEach { tab ->
                            val selected = selectedTab == tab
                            val chipAccent = when (tab) {
                                MoveDestinationTab.AUDIO -> SubcolabColors.SagePrimary
                                MoveDestinationTab.AUDIOBOOKS -> SubcolabColors.AccentAudiobooks
                                MoveDestinationTab.VIDEOS -> SubcolabColors.GpuCyan
                                MoveDestinationTab.PODCASTS -> accentColor
                            }
                            val icon = when (tab) {
                                MoveDestinationTab.AUDIO -> Icons.Default.MusicNote
                                MoveDestinationTab.AUDIOBOOKS -> Icons.AutoMirrored.Rounded.MenuBook
                                MoveDestinationTab.VIDEOS -> Icons.Default.Videocam
                                MoveDestinationTab.PODCASTS -> Icons.Rounded.Podcasts
                            }
                            Surface(
                                onClick = {
                                    if (selectedTab != tab) {
                                        selectedTab = tab
                                        selectedFolderId = null
                                        showNewFolderRow = false
                                        newFolderName = ""
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) chipAccent.copy(alpha = 0.2f) else SubcolabColors.SurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) chipAccent else SubcolabColors.BorderSubtle.copy(alpha = 0.6f),
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) chipAccent else SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = tab.label,
                                        color = if (selected) chipAccent else SubcolabColors.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                if (showFoldersSection) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${selectedTab.label} location",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(
                            onClick = { showNewFolderRow = !showNewFolderRow },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "New Folder",
                                color = accentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    if (showNewFolderRow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = newFolderName,
                                onValueChange = { newFolderName = it },
                                placeholder = { Text("Folder name", fontSize = 11.5.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                enabled = newFolderName.trim().isNotEmpty(),
                                onClick = {
                                    val parentId = selectedFolderId?.takeIf { pid ->
                                        activePool.any { it.id == pid } &&
                                            (movingFolderId == null || MediaFolderTree.canMoveFolderTo(activePool, movingFolderId, pid))
                                    }
                                    val created = onCreateFolder(selectedTab, newFolderName.trim(), parentId)
                                    if (created != null) {
                                        selectedFolderId = created.id
                                        newFolderName = ""
                                        showNewFolderRow = false
                                    }
                                },
                            ) {
                                Text("Add", color = accentColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val isRootSelected = selectedFolderId == null
                        Surface(
                            onClick = { selectedFolderId = null },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isRootSelected) accentColor.copy(alpha = 0.14f) else Color.Transparent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = if (isRootSelected) accentColor else SubcolabColors.TextSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = "Root (${selectedTab.label})",
                                    color = if (isRootSelected) accentColor else SubcolabColors.TextPrimary,
                                    fontWeight = if (isRootSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        folderTargets.forEach { folder ->
                            val chain = MediaFolderTree.breadcrumbPath(activePool, folder.id)
                            val depth = (chain.size - 1).coerceIn(0, 4)
                            val label = MediaFolderTree.breadcrumbLabel(activePool, folder.id)
                            val isSelected = selectedFolderId == folder.id
                            Surface(
                                onClick = { selectedFolderId = folder.id },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) accentColor.copy(alpha = 0.14f) else Color.Transparent,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        start = (8 + depth * 12).dp,
                                        end = 8.dp,
                                        top = 7.dp,
                                        bottom = 7.dp,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = if (isSelected) accentColor else SubcolabColors.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = label,
                                        color = if (isSelected) accentColor else SubcolabColors.TextPrimary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(
                            text = "Moves this item to ${selectedTab.label} library (virtual move — no file changes).",
                            color = SubcolabColors.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedTab, if (showFoldersSection) selectedFolderId else null) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = SubcolabColors.Obsidian,
                ),
            ) {
                Text("Move", fontWeight = FontWeight.Bold)
            }
        },
    )
}
