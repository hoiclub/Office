package com.example.ui.components

import androidx.compose.ui.geometry.Rect
import com.example.domain.model.CellSelectionRange
import kotlin.math.hypot

enum class SelectionHandleKind {
    TOP_LEFT,
    BOTTOM_RIGHT
}

data class GridViewportRectPx(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

object ExcelGridMath {

    /**
     * Binary searches prefix boundary array [0, bound_0, bound_1, ...] to find index i
     * such that prefixBounds[i] <= coord < prefixBounds[i + 1].
     */
    fun findIndexForCoord(prefixBounds: FloatArray, coord: Float): Int {
        val maxIdx = (prefixBounds.size - 2).coerceAtLeast(0)
        if (maxIdx == 0) return 0
        if (coord <= prefixBounds[0]) return 0
        if (coord >= prefixBounds[maxIdx + 1]) return maxIdx
        var lo = 0
        var hi = maxIdx
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val start = prefixBounds[mid]
            val end = prefixBounds[mid + 1]
            when {
                coord < start -> hi = mid - 1
                coord >= end -> lo = mid + 1
                else -> return mid
            }
        }
        return lo.coerceIn(0, maxIdx)
    }

    fun computeSelectionViewportRectPx(
        sel: CellSelectionRange,
        colStartXFloat: FloatArray,
        rowTopYFloat: FloatArray,
        zoomScale: Float,
        densityPx: Float,
        scrollXPx: Float,
        scrollYPx: Float
    ): GridViewportRectPx {
        val scalePx = zoomScale * densityPx
        val n = sel.normalized()
        val c0 = n.startCol.coerceIn(0, (colStartXFloat.size - 2).coerceAtLeast(0))
        val c1 = (n.endCol + 1).coerceIn(c0 + 1, (colStartXFloat.size - 1).coerceAtLeast(1))
        val r0 = n.startRow.coerceIn(0, (rowTopYFloat.size - 2).coerceAtLeast(0))
        val r1 = (n.endRow + 1).coerceIn(r0 + 1, (rowTopYFloat.size - 1).coerceAtLeast(1))
        return GridViewportRectPx(
            left = colStartXFloat[c0] * scalePx - scrollXPx,
            top = rowTopYFloat[r0] * scalePx - scrollYPx,
            right = colStartXFloat[c1] * scalePx - scrollXPx,
            bottom = rowTopYFloat[r1] * scalePx - scrollYPx
        )
    }

    /**
     * Picks whether a touch down landed inside the hit radius of the TL or BR corner handle.
     * Gives a slight preference to BOTTOM_RIGHT when both overlap on small/single cells.
     */
    fun pickNearestHandle(
        tapX: Float,
        tapY: Float,
        rect: GridViewportRectPx,
        hitRadiusPx: Float
    ): SelectionHandleKind? {
        val distTl = hypot((tapX - rect.left).toDouble(), (tapY - rect.top).toDouble()).toFloat()
        val distBr = hypot((tapX - rect.right).toDouble(), (tapY - rect.bottom).toDouble()).toFloat()
        val hitTl = distTl <= hitRadiusPx
        val hitBr = distBr <= hitRadiusPx
        return when {
            hitTl && hitBr -> if (distBr <= distTl + 6f) SelectionHandleKind.BOTTOM_RIGHT else SelectionHandleKind.TOP_LEFT
            hitBr -> SelectionHandleKind.BOTTOM_RIGHT
            hitTl -> SelectionHandleKind.TOP_LEFT
            else -> null
        }
    }

    /**
     * Progressive edge auto-scroll speed (px per ~16ms tick) when dragging near grid viewport edges.
     */
    fun computeEdgeAutoScrollDelta(
        pointerCoordPx: Float,
        viewportLengthPx: Float,
        edgeThresholdPx: Float,
        maxStepPx: Float
    ): Float {
        if (viewportLengthPx <= edgeThresholdPx * 2f || edgeThresholdPx <= 1f) return 0f
        return when {
            pointerCoordPx < edgeThresholdPx -> {
                val t = ((edgeThresholdPx - pointerCoordPx) / edgeThresholdPx).coerceIn(0f, 1.35f)
                -(maxStepPx * (0.25f + 0.75f * t))
            }
            pointerCoordPx > viewportLengthPx - edgeThresholdPx -> {
                val t = ((pointerCoordPx - (viewportLengthPx - edgeThresholdPx)) / edgeThresholdPx).coerceIn(0f, 1.35f)
                maxStepPx * (0.25f + 0.75f * t)
            }
            else -> 0f
        }
    }

    fun computeAnchorRectInRoot(
        cellViewportRect: GridViewportRectPx,
        gridOriginInRootX: Float,
        gridOriginInRootY: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float
    ): Rect {
        val l = (gridOriginInRootX + cellViewportRect.left.coerceIn(0f, viewportWidthPx))
        val t = (gridOriginInRootY + cellViewportRect.top.coerceIn(0f, viewportHeightPx))
        val r = (gridOriginInRootX + cellViewportRect.right.coerceIn(0f, viewportWidthPx)).coerceAtLeast(l + 24f)
        val b = (gridOriginInRootY + cellViewportRect.bottom.coerceIn(0f, viewportHeightPx)).coerceAtLeast(t + 20f)
        return Rect(l, t, r, b)
    }
}
