package com.example.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs
import kotlin.math.roundToInt

data class FocalZoomTransform(
    val previewScale: Float = 1f,
    val tx: Float = 0f,
    val ty: Float = 0f
) {
    companion object {
        val Identity = FocalZoomTransform()
    }
}

data class VisibleListItemSpan(
    val index: Int,
    val offsetPx: Int,
    val sizePx: Int
)

data class ListScrollAnchor(
    val index: Int,
    val offsetPx: Int,
    val residualDeltaPx: Float = 0f
)

object ZoomMath {
    fun stepFocalPreview(
        current: FocalZoomTransform,
        baseZoom: Float,
        zoomFactor: Float,
        centroid: Offset,
        panDelta: Offset,
        minZoom: Float,
        maxZoom: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float
    ): FocalZoomTransform {
        if (baseZoom <= 0f || zoomFactor <= 0f || zoomFactor.isNaN() || zoomFactor.isInfinite()) {
            return current
        }
        val currentEffective = (baseZoom * current.previewScale).coerceIn(minZoom, maxZoom)
        val nextEffective = (currentEffective * zoomFactor).coerceIn(minZoom, maxZoom)
        val nextPreviewScale = (nextEffective / baseZoom).coerceIn(0.12f, 8.0f)
        val ratio = if (current.previewScale > 0f) nextPreviewScale / current.previewScale else 1f

        val cx = if (centroid.x.isFinite()) centroid.x else viewportWidthPx * 0.5f
        val cy = if (centroid.y.isFinite()) centroid.y else viewportHeightPx * 0.5f
        val dx = if (panDelta.x.isFinite()) panDelta.x else 0f
        val dy = if (panDelta.y.isFinite()) panDelta.y else 0f

        val maxTx = (viewportWidthPx * 0.85f).coerceAtLeast(240f)
        val maxTy = (viewportHeightPx * 0.85f).coerceAtLeast(240f)
        val rawTx = cx + (current.tx - cx) * ratio + dx
        val rawTy = cy + (current.ty - cy) * ratio + dy

        return FocalZoomTransform(
            previewScale = nextPreviewScale,
            tx = rawTx.coerceIn(-maxTx, maxTx),
            ty = rawTy.coerceIn(-maxTy, maxTy)
        )
    }

    fun settleScrollOffset(
        oldScrollPx: Float,
        scaleFactor: Float,
        translationPx: Float,
        stickyHeaderCorrectionPx: Float = 0f
    ): Float = (oldScrollPx * scaleFactor - translationPx + stickyHeaderCorrectionPx).coerceAtLeast(0f)

    fun settleCenteredHorizontalScrollPx(
        oldScrollPx: Float,
        viewportWidthPx: Float,
        oldContentWidthPx: Float,
        newContentWidthPx: Float,
        scaleFactor: Float,
        translationXPx: Float
    ): Int {
        val oldCenter = ((viewportWidthPx - oldContentWidthPx) * 0.5f).coerceAtLeast(0f)
        val newCenter = ((viewportWidthPx - newContentWidthPx) * 0.5f).coerceAtLeast(0f)
        return (newCenter - oldCenter * scaleFactor + oldScrollPx * scaleFactor - translationXPx)
            .roundToInt()
            .coerceAtLeast(0)
    }

    fun settleVerticalListAnchor(
        visibleItems: List<VisibleListItemSpan>,
        fallbackIndex: Int,
        fallbackOffsetPx: Int,
        scaleFactor: Float,
        translationYPx: Float
    ): ListScrollAnchor {
        val safeScale = scaleFactor.coerceAtLeast(0.05f)
        if (visibleItems.isEmpty()) {
            val raw = (fallbackOffsetPx * safeScale - translationYPx).roundToInt()
            return if (raw >= 0) ListScrollAnchor(fallbackIndex, raw)
            else ListScrollAnchor(fallbackIndex, 0, raw.toFloat())
        }
        val targetPreY = -translationYPx / safeScale
        val hit = visibleItems.firstOrNull { item ->
            targetPreY >= item.offsetPx && targetPreY <= (item.offsetPx + item.sizePx)
        }
        if (hit != null) {
            val relNew = ((targetPreY - hit.offsetPx) * safeScale).roundToInt().coerceAtLeast(0)
            return ListScrollAnchor(hit.index, relNew)
        }
        val first = visibleItems.first()
        if (targetPreY < first.offsetPx) {
            return ListScrollAnchor(first.index, 0, (targetPreY - first.offsetPx) * safeScale)
        }
        val last = visibleItems.last()
        return ListScrollAnchor(last.index, 0, (targetPreY - last.offsetPx) * safeScale)
    }
}

/**
 * Isolated leaf composable so zoom % updates only recompose this tiny Text node instead of the whole editor.
 */
@Composable
fun ZoomPercentReadout(
    zoomPercentProvider: () -> Int,
    color: Color,
    prefix: String = "",
    modifier: Modifier = Modifier
) {
    Text(
        text = "$prefix${zoomPercentProvider()}%",
        color = color,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
    )
}

/**
 * Multi-touch two-finger pinch-to-zoom detector that leaves single-finger scrolling,
 * handle drags, and taps untouched. Reports zoom factor, two-finger focal centroid, and pan delta.
 */
@Composable
fun Modifier.twoFingerPinchZoom(
    onZoomChange: (zoomFactor: Float, centroid: Offset, panDelta: Offset) -> Unit,
    onPinchEnd: () -> Unit = {}
): Modifier {
    val latestOnZoomChange by rememberUpdatedState(onZoomChange)
    val latestOnPinchEnd by rememberUpdatedState(onPinchEnd)
    return this.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var wasPinching = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressedCount = event.changes.count { it.pressed }
                if (pressedCount >= 2) {
                    wasPinching = true
                    val zoomChange = event.calculateZoom()
                    val centroid = event.calculateCentroid(useCurrent = true)
                    val panChange = event.calculatePan()
                    if (
                        zoomChange.isFinite() && zoomChange > 0f &&
                        (abs(zoomChange - 1f) > 0.001f || panChange != Offset.Zero)
                    ) {
                        latestOnZoomChange(zoomChange, centroid, panChange)
                    }
                    event.changes.forEach { it.consume() }
                } else if (wasPinching) {
                    wasPinching = false
                    latestOnPinchEnd()
                }
            } while (event.changes.any { it.pressed })
            if (wasPinching) {
                latestOnPinchEnd()
            }
        }
    }
}
