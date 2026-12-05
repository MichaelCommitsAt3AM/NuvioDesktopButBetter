package com.nuvio.app.features.downloads

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.themePalette
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.release_summary_hevc
import nuvio.composeapp.generated.resources.release_summary_keeps
import nuvio.composeapp.generated.resources.release_summary_keeps_all
import nuvio.composeapp.generated.resources.release_summary_larger
import nuvio.composeapp.generated.resources.release_summary_lighter
import nuvio.composeapp.generated.resources.release_summary_list_and
import nuvio.composeapp.generated.resources.release_summary_skips
import nuvio.composeapp.generated.resources.release_summary_skips_all
import nuvio.composeapp.generated.resources.release_type_bluray_encode
import nuvio.composeapp.generated.resources.release_type_bluray_encode_files
import nuvio.composeapp.generated.resources.release_type_compact
import nuvio.composeapp.generated.resources.release_type_compact_files
import nuvio.composeapp.generated.resources.release_type_remux
import nuvio.composeapp.generated.resources.release_type_remux_files
import nuvio.composeapp.generated.resources.release_type_streaming
import nuvio.composeapp.generated.resources.release_type_streaming_files
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The bitrate limit drawn over the release types it keeps and skips: one band per
 * [ReleaseType], filled up to [keptKbps]. The solid marker is the H.264 limit
 * ([limitKbps]); the hollow one, shown when [hevcLimitKbps] is set, is the lower HEVC / AV1 limit.
 */
@Composable
internal fun ReleaseTypeScale(
    bands: ReleaseTypeBands,
    limitKbps: Double,
    hevcLimitKbps: Double?,
    keptKbps: Double,
) {
    val tokens = MaterialTheme.nuvio
    val accent = MaterialTheme.themePalette.accentBrush()
    val trackColor = tokens.colors.borderStrong
    val markerColor = tokens.colors.textPrimary
    val outlineColor = MaterialTheme.colorScheme.surface
    val limitPosition by animateFloatAsState(bands.position(limitKbps))
    val hevcPosition by animateFloatAsState(bands.position(hevcLimitKbps ?: limitKbps))
    val keptPosition by animateFloatAsState(bands.position(keptKbps))
    val split = bands.split(keptKbps)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(24.dp)) {
            val rtl = layoutDirection == LayoutDirection.Rtl
            fun x(fraction: Float) = if (rtl) size.width * (1f - fraction) else size.width * fraction
            val gap = BandGap.toPx()
            val barHeight = 10.dp.toPx()
            val top = (size.height - barHeight) / 2
            val bandCount = ReleaseType.entries.size
            val bandWidth = (size.width - gap * (bandCount - 1)) / bandCount
            ReleaseType.entries.forEach { type ->
                val start = type.ordinal * (bandWidth + gap)
                val left = if (rtl) size.width - start - bandWidth else start
                // Only the bar's two outer ends are rounded; the ends facing a gap are square.
                val outer = CornerRadius(barHeight / 2)
                val roundLeft = left <= 0f
                val roundRight = left + bandWidth >= size.width - 0.5f
                val band = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(left, top, left + bandWidth, top + barHeight),
                            topLeft = if (roundLeft) outer else CornerRadius.Zero,
                            topRight = if (roundRight) outer else CornerRadius.Zero,
                            bottomRight = if (roundRight) outer else CornerRadius.Zero,
                            bottomLeft = if (roundLeft) outer else CornerRadius.Zero,
                        ),
                    )
                }
                drawPath(band, color = trackColor)
                // The kept part of this band, in the accent.
                val keptX = x(keptPosition)
                val clip = if (rtl) Rect(keptX, 0f, size.width, size.height) else Rect(0f, 0f, keptX, size.height)
                clipRect(clip.left, clip.top, clip.right, clip.bottom) {
                    drawPath(band, brush = accent)
                }
            }
            val markerWidth = 4.dp.toPx()
            val markerRadius = CornerRadius(markerWidth / 2)
            if (hevcLimitKbps != null) {
                // Hollow, so it reads apart from the solid H.264 marker without relying on colour.
                val left = (x(hevcPosition) - markerWidth / 2).coerceIn(0f, size.width - markerWidth)
                drawRoundRect(
                    color = outlineColor,
                    topLeft = Offset(left, 0f),
                    size = Size(markerWidth, size.height),
                    cornerRadius = markerRadius,
                )
                drawRoundRect(
                    color = markerColor,
                    topLeft = Offset(left, 0f),
                    size = Size(markerWidth, size.height),
                    cornerRadius = markerRadius,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
            val left = (x(limitPosition) - markerWidth / 2).coerceIn(0f, size.width - markerWidth)
            drawRoundRect(
                color = markerColor,
                topLeft = Offset(left, 0f),
                size = Size(markerWidth, size.height),
                cornerRadius = markerRadius,
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BandGap)) {
            ReleaseType.entries.forEach { type ->
                val included = type in split.kept || type == split.partial
                Text(
                    text = stringResource(releaseTypeLabel(type)),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (included) tokens.colors.textPrimary else tokens.colors.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private val BandGap = 1.5.dp

/** "Keeps compact and lighter streaming files · skips larger streaming files, Blu-ray encodes and remuxes." */
@Composable
internal fun releaseTypeSummary(split: ReleaseTypeSplit, describesHevc: Boolean): String {
    val keptItems = split.kept.map { stringResource(releaseTypeFiles(it)) } +
        listOfNotNull(split.partial?.let { stringResource(Res.string.release_summary_lighter, stringResource(releaseTypeFiles(it))) })
    val skippedItems = listOfNotNull(split.partial?.let { stringResource(Res.string.release_summary_larger, stringResource(releaseTypeFiles(it))) }) +
        split.skipped.map { stringResource(releaseTypeFiles(it)) }
    val keeps = if (skippedItems.isEmpty()) {
        stringResource(Res.string.release_summary_keeps_all)
    } else if (keptItems.isEmpty()) {
        null
    } else {
        stringResource(Res.string.release_summary_keeps, joinWithAnd(keptItems))
    }
    val skips = when {
        skippedItems.isEmpty() -> null
        keptItems.isEmpty() -> stringResource(Res.string.release_summary_skips_all)
        else -> stringResource(Res.string.release_summary_skips, joinWithAnd(skippedItems))
    }
    val sentence = listOfNotNull(keeps, skips).joinToString(" · ") + "."
    return if (describesHevc) stringResource(Res.string.release_summary_hevc, sentence) else sentence
}

@Composable
private fun joinWithAnd(items: List<String>): String =
    if (items.size == 1) {
        items.single()
    } else {
        stringResource(Res.string.release_summary_list_and, items.dropLast(1).joinToString(", "), items.last())
    }

private fun releaseTypeLabel(type: ReleaseType): StringResource = when (type) {
    ReleaseType.COMPACT -> Res.string.release_type_compact
    ReleaseType.STREAMING -> Res.string.release_type_streaming
    ReleaseType.BLURAY_ENCODE -> Res.string.release_type_bluray_encode
    ReleaseType.REMUX -> Res.string.release_type_remux
}

private fun releaseTypeFiles(type: ReleaseType): StringResource = when (type) {
    ReleaseType.COMPACT -> Res.string.release_type_compact_files
    ReleaseType.STREAMING -> Res.string.release_type_streaming_files
    ReleaseType.BLURAY_ENCODE -> Res.string.release_type_bluray_encode_files
    ReleaseType.REMUX -> Res.string.release_type_remux_files
}
