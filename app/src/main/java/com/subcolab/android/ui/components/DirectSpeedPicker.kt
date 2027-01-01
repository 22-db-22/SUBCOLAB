package com.subcolab.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subcolab.android.model.PlaybackSpeedOptions
import com.subcolab.android.ui.theme.SubcolabColors
import kotlin.math.abs

/**
 * Reusable direct 7-speed dropdown pill (`0.5x · 0.75x · 1.0x · 1.25x · 1.5x · 1.75x · 2.0x`).
 * Replaces serial tap-to-cycle buttons across Podcasts, Audiobooks, and Audio Now Playing.
 */
@Composable
fun DirectSpeedPickerPill(
    playbackSpeed: Float,
    accentColor: Color,
    onSelectSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "Playback speed",
    showIcon: Boolean = true,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 5.dp,
    fontSize: TextUnit = 12.sp,
) {
    var expanded by remember { mutableStateOf(false) }
    val speedActive = abs(playbackSpeed - 1.0f) > 0.02f
    val label = PlaybackSpeedOptions.format(playbackSpeed)

    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            color = if (speedActive) accentColor.copy(alpha = 0.18f) else SubcolabColors.SurfaceElevated,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
                1.dp,
                if (speedActive) accentColor.copy(alpha = 0.65f) else SubcolabColors.BorderSubtle,
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (showIcon) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = contentDescription,
                        tint = if (speedActive) accentColor else SubcolabColors.TextPrimary,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = label,
                    color = if (speedActive) accentColor else SubcolabColors.TextPrimary,
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = SubcolabColors.SurfaceDark,
        ) {
            PlaybackSpeedOptions.ALL.forEach { spd ->
                val isSelected = abs(spd - playbackSpeed) < 0.02f
                DropdownMenuItem(
                    text = {
                        Text(
                            text = PlaybackSpeedOptions.format(spd),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) accentColor else SubcolabColors.TextPrimary,
                            fontSize = 13.sp,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectSpeed(spd)
                    },
                )
            }
        }
    }
}
