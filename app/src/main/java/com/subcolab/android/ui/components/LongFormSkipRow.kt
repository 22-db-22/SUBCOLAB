package com.subcolab.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subcolab.android.model.EbookSyncHelpers
import com.subcolab.android.ui.theme.SubcolabColors

/**
 * Dedicated long-form skip row for main Audiobook and Podcast player screens ONLY:
 *   [ -5m ]  [ -1m ]  [ -10s ]  [ +10s ]  [ +1m ]  [ +5m ]
 *
 * Fits comfortably on 360dp-wide phones (~52dp per pill, single-line labels, >= 40dp height).
 * Intentionally NOT added to FloatingMusicOverlay or Notification Bar.
 */
@Composable
fun LongFormSkipRow(
    accentColor: Color,
    onSeekBy: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EbookSyncHelpers.SKIP_ROW_DELTAS_MS.forEachIndexed { idx, deltaMs ->
            val label = EbookSyncHelpers.SKIP_ROW_LABELS[idx]
            val isPrimaryStep = deltaMs == -10_000L || deltaMs == 10_000L
            val spokenDesc = if (deltaMs < 0L) "Skip back ${label.removePrefix("-")}" else "Skip forward ${label.removePrefix("+")}"
            Surface(
                onClick = { onSeekBy(deltaMs) },
                shape = RoundedCornerShape(10.dp),
                color = if (isPrimaryStep) accentColor.copy(alpha = 0.16f) else SubcolabColors.SurfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (isPrimaryStep) accentColor.copy(alpha = 0.55f) else SubcolabColors.BorderSubtle.copy(alpha = 0.8f),
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .semantics { contentDescription = spokenDesc },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = label,
                        color = if (isPrimaryStep) accentColor else SubcolabColors.TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
