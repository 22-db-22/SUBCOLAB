package com.subcolab.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subcolab.android.model.MediaClipDraftState
import com.subcolab.android.ui.theme.SubcolabColors

@Composable
fun ClipSectionSelector(
    draft: MediaClipDraftState,
    onDraftChange: ((MediaClipDraftState) -> MediaClipDraftState) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val (resolvedSection, validationError) = draft.resolve()
    val hasAnyInput = draft.startH.isNotBlank() ||
        draft.startM.isNotBlank() ||
        draft.startS.isNotBlank() ||
        draft.endH.isNotBlank() ||
        draft.endM.isNotBlank() ||
        draft.endS.isNotBlank()

    Surface(
        color = SubcolabColors.SurfaceElevated.copy(alpha = 0.72f),
        shape = RoundedCornerShape(if (compact) 11.dp else 13.dp),
        border = BorderStroke(
            1.dp,
            when {
                validationError != null -> SubcolabColors.DangerRed.copy(alpha = 0.75f)
                draft.enabled && resolvedSection != null -> SubcolabColors.GpuCyan.copy(alpha = 0.7f)
                else -> SubcolabColors.BorderSubtle.copy(alpha = 0.55f)
            },
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 6.dp else 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDraftChange { cur -> cur.copy(enabled = !cur.enabled) }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCut,
                        contentDescription = null,
                        tint = if (draft.enabled) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                        modifier = Modifier.size(if (compact) 15.dp else 17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Clip Start & End Time",
                            color = SubcolabColors.TextPrimary,
                            fontSize = if (compact) 12.sp else 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (draft.enabled && resolvedSection != null) {
                            Text(
                                text = resolvedSection.displaySummary(),
                                color = SubcolabColors.GpuCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (!compact) {
                            Text(
                                text = "Optional: download or translate only a section",
                                color = SubcolabColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Switch(
                    checked = draft.enabled,
                    onCheckedChange = { checked ->
                        onDraftChange { cur -> cur.copy(enabled = checked) }
                    },
                    modifier = Modifier.scale(if (compact) 0.78f else 0.86f),
                    colors = SwitchDefaults.colors(checkedTrackColor = SubcolabColors.GpuCyan),
                )
            }

            AnimatedVisibility(visible = draft.enabled) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                ) {
                    ClipTimeRow(
                        label = "Start",
                        hr = draft.startH,
                        min = draft.startM,
                        sec = draft.startS,
                        compact = compact,
                        onHrChange = { v -> onDraftChange { it.copy(startH = v) } },
                        onMinChange = { v -> onDraftChange { it.copy(startM = v) } },
                        onSecChange = { v -> onDraftChange { it.copy(startS = v) } },
                    )
                    ClipTimeRow(
                        label = "End",
                        hr = draft.endH,
                        min = draft.endM,
                        sec = draft.endS,
                        compact = compact,
                        onHrChange = { v -> onDraftChange { it.copy(endH = v) } },
                        onMinChange = { v -> onDraftChange { it.copy(endM = v) } },
                        onSecChange = { v -> onDraftChange { it.copy(endS = v) } },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                validationError != null -> validationError
                                resolvedSection != null -> "Section active: ${resolvedSection.displaySummary()}"
                                else -> "Leave Start blank for beginning, or End blank for end."
                            },
                            color = when {
                                validationError != null -> SubcolabColors.DangerRed
                                resolvedSection != null -> SubcolabColors.GpuCyan
                                else -> SubcolabColors.TextSecondary
                            },
                            fontSize = 10.sp,
                            fontWeight = if (validationError != null || resolvedSection != null) FontWeight.SemiBold else FontWeight.Normal,
                            lineHeight = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (hasAnyInput) {
                            TextButton(
                                onClick = {
                                    onDraftChange {
                                        MediaClipDraftState(enabled = it.enabled)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(24.dp),
                            ) {
                                Text("Clear", color = SubcolabColors.TextSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipTimeRow(
    label: String,
    hr: String,
    min: String,
    sec: String,
    compact: Boolean,
    onHrChange: (String) -> Unit,
    onMinChange: (String) -> Unit,
    onSecChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            color = SubcolabColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 11.sp else 12.sp,
            modifier = Modifier.width(if (compact) 36.dp else 42.dp),
        )
        ClipNumberField(
            value = hr,
            label = "Hr",
            maxLen = 3,
            compact = compact,
            onValueChange = onHrChange,
            modifier = Modifier.weight(1f),
        )
        ClipNumberField(
            value = min,
            label = "Min",
            maxLen = 2,
            compact = compact,
            onValueChange = onMinChange,
            modifier = Modifier.weight(1f),
        )
        ClipNumberField(
            value = sec,
            label = "Sec",
            maxLen = 2,
            compact = compact,
            onValueChange = onSecChange,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ClipNumberField(
    value: String,
    label: String,
    maxLen: Int,
    compact: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(maxLen)
            onValueChange(digits)
        },
        modifier = modifier,
        singleLine = true,
        label = { Text(label, fontSize = if (compact) 9.sp else 10.sp) },
        placeholder = { Text("00", fontSize = if (compact) 11.sp else 12.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(
            fontSize = if (compact) 12.sp else 13.sp,
            textAlign = TextAlign.Center,
            color = SubcolabColors.TextPrimary,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(8.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = SubcolabColors.GpuCyan,
            unfocusedBorderColor = SubcolabColors.BorderSubtle,
            focusedTextColor = SubcolabColors.TextPrimary,
            unfocusedTextColor = SubcolabColors.TextPrimary,
        ),
    )
}
