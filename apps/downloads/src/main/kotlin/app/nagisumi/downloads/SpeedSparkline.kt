// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Pourya FA
package app.nagisumi.downloads

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nagisumi.core.design.theme.NgColors

/**
 * Zero-dependency Compose Canvas sparkline for live aggregate transfer speed.
 */
@Composable
internal fun SpeedSparkline(
    samples: List<Long>,
    currentSpeedBps: Long,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
) {
    val label = "Live download speed ${DownloadLogic.formatSpeed(currentSpeedBps)}"
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = label },
    ) {
        val count = samples.size.coerceAtLeast(2)
        val normalized = if (samples.size >= 2) samples else List(2) { samples.firstOrNull() ?: 0L }
        val peak = normalized.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val topPad = 4.dp.toPx()
        val bottomPad = 2.dp.toPx()
        val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val stepX = size.width / (count - 1).toFloat()

        val linePath = Path()
        val areaPath = Path()

        normalized.forEachIndexed { idx, value ->
            val x = idx * stepX
            val ratio = (value.toFloat() / peak.toFloat()).coerceIn(0f, 1f)
            val y = topPad + usableH * (1f - ratio)
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, size.height)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(size.width, size.height)
        areaPath.close()

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    NgColors.Accent.copy(alpha = 0.24f),
                    Color.Transparent,
                ),
            ),
        )
        drawPath(
            path = linePath,
            color = NgColors.Accent,
            style = Stroke(
                width = 1.75.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
