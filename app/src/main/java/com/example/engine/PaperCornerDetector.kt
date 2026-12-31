package com.example.engine

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class CornerPoint(val x: Float, val y: Float)

/**
 * Result containing ordered normalized corners [TL, TR, BR, BL] and analyzed frame aspect ratio.
 */
data class LiveCornerResult(
    val corners: List<PointF>,
    val frameWidth: Int,
    val frameHeight: Int
)

/**
 * 100% offline paper corner detector combining:
 * 1. 3x3 Gaussian smoothing + Sobel gradient magnitude
 * 2. Otsu luminance segmentation + morphological closing + center-weighted component selection
 * 3. Convex hull reduction -> max-area quadrilateral -> Sobel edge-snapped RANSAC 4-line intersection
 * 4. Multi-ray gradient barrier fallback for low-contrast backgrounds
 */
object PaperCornerDetector {

    val DEFAULT_CORNERS: List<CornerPoint> = listOf(
        CornerPoint(0.08f, 0.08f),
        CornerPoint(0.92f, 0.08f),
        CornerPoint(0.92f, 0.92f),
        CornerPoint(0.08f, 0.92f)
    )

    fun defaultPointFs(): List<PointF> = DEFAULT_CORNERS.map { PointF(it.x, it.y) }

    fun detectPaperCorners(bitmap: Bitmap): List<PointF> {
        if (bitmap.width < 16 || bitmap.height < 16) return defaultPointFs()
        val maxDim = 220
        val scale = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height)
        val w = (bitmap.width * scale).toInt().coerceIn(32, maxDim)
        val h = (bitmap.height * scale).toInt().coerceIn(32, maxDim)

        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } else {
            bitmap
        }
        return try {
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            val luma = IntArray(w * h) { idx ->
                val c = pixels[idx]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                (r * 77 + g * 150 + b * 29) ushr 8
            }
            detectCornersFromLuma(luma, w, h).map { PointF(it.x, it.y) }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    fun detectPaperCornersFromYPlane(
        yBytes: ByteArray,
        rowStride: Int,
        srcWidth: Int,
        srcHeight: Int,
        rotationDegrees: Int
    ): LiveCornerResult {
        if (srcWidth < 32 || srcHeight < 32 || yBytes.isEmpty()) {
            return LiveCornerResult(defaultPointFs(), 3, 4)
        }
        val rot = ((rotationDegrees % 360) + 360) % 360
        val targetLongSide = 180
        val s = (maxOf(srcWidth, srcHeight) / targetLongSide).coerceAtLeast(1)

        val outW: Int
        val outH: Int
        if (rot == 90 || rot == 270) {
            outW = (srcHeight / s).coerceAtLeast(24)
            outH = (srcWidth / s).coerceAtLeast(24)
        } else {
            outW = (srcWidth / s).coerceAtLeast(24)
            outH = (srcHeight / s).coerceAtLeast(24)
        }

        val luma = IntArray(outW * outH)
        for (oy in 0 until outH) {
            for (ox in 0 until outW) {
                val sx: Int
                val sy: Int
                when (rot) {
                    90 -> {
                        sx = (oy * s).coerceIn(0, srcWidth - 1)
                        sy = (srcHeight - 1 - ox * s).coerceIn(0, srcHeight - 1)
                    }
                    180 -> {
                        sx = (srcWidth - 1 - ox * s).coerceIn(0, srcWidth - 1)
                        sy = (srcHeight - 1 - oy * s).coerceIn(0, srcHeight - 1)
                    }
                    270 -> {
                        sx = (srcWidth - 1 - oy * s).coerceIn(0, srcWidth - 1)
                        sy = (ox * s).coerceIn(0, srcHeight - 1)
                    }
                    else -> {
                        sx = (ox * s).coerceIn(0, srcWidth - 1)
                        sy = (oy * s).coerceIn(0, srcHeight - 1)
                    }
                }
                val idx = sy * rowStride + sx
                luma[oy * outW + ox] = if (idx in yBytes.indices) (yBytes[idx].toInt() and 0xFF) else 0
            }
        }
        val pts = detectCornersFromLuma(luma, outW, outH).map { PointF(it.x, it.y) }
        return LiveCornerResult(pts, outW, outH)
    }

    fun detectCornersFromLuma(luma: IntArray, width: Int, height: Int): List<CornerPoint> {
        if (width < 24 || height < 24 || luma.size < width * height) {
            return DEFAULT_CORNERS
        }

        // 1. 3x3 Gaussian smoothing
        val smooth = IntArray(width * height)
        for (y in 0 until height) {
            val row = y * width
            val ym = (y - 1).coerceAtLeast(0) * width
            val yp = (y + 1).coerceAtMost(height - 1) * width
            for (x in 0 until width) {
                val xm = (x - 1).coerceAtLeast(0)
                val xp = (x + 1).coerceAtMost(width - 1)
                val sum = luma[ym + xm] + luma[ym + x] * 2 + luma[ym + xp] +
                    luma[row + xm] * 2 + luma[row + x] * 4 + luma[row + xp] * 2 +
                    luma[yp + xm] + luma[yp + x] * 2 + luma[yp + xp]
                smooth[row + x] = sum ushr 4
            }
        }

        // 2. Sobel gradient magnitude
        val grad = IntArray(width * height)
        var gradSum = 0L
        var gradCount = 0
        var maxGrad = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val tl = smooth[row - width + x - 1]
                val tc = smooth[row - width + x]
                val tr = smooth[row - width + x + 1]
                val ml = smooth[row + x - 1]
                val mr = smooth[row + x + 1]
                val bl = smooth[row + width + x - 1]
                val bc = smooth[row + width + x]
                val br = smooth[row + width + x + 1]

                val gx = -tl - 2 * ml - bl + tr + 2 * mr + br
                val gy = -tl - 2 * tc - tr + bl + 2 * bc + br
                val g = abs(gx) + abs(gy)
                grad[row + x] = g
                gradSum += g
                gradCount++
                if (g > maxGrad) maxGrad = g
            }
        }

        if (gradCount == 0 || maxGrad < 36) return DEFAULT_CORNERS

        // 3. Stage A: Illumination-normalized Otsu segmentation + Largest Center-Weighted Component + Hull + RANSAC
        detectViaSegmentedQuad(smooth, grad, width, height)?.let { return it }

        // 4. Stage B: Gradient-ray fallback when background & paper brightness are close
        detectViaGradientRays(grad, width, height, gradSum, gradCount, maxGrad)?.let { return it }

        return DEFAULT_CORNERS
    }

    private fun detectViaSegmentedQuad(
        smooth: IntArray,
        grad: IntArray,
        width: Int,
        height: Int
    ): List<CornerPoint>? {
        val total = width * height
        // Compute Otsu threshold on smoothed luminance
        val hist = IntArray(256)
        for (i in 0 until total) hist[smooth[i].coerceIn(0, 255)]++

        var sumAll = 0.0
        for (t in 0..255) sumAll += t.toDouble() * hist[t]
        var sumB = 0.0
        var wB = 0
        var maxVar = -1.0
        var otsuThresh = 128
        var meanLow = 0.0
        var meanHigh = 0.0

        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val diff = mB - mF
            val betweenVar = wB.toDouble() * wF.toDouble() * diff * diff
            if (betweenVar > maxVar) {
                maxVar = betweenVar
                otsuThresh = t
                meanLow = mB
                meanHigh = mF
            }
        }

        // Require meaningful separation between dark surface & bright paper
        if (meanHigh - meanLow < 18.0) return null

        val rawMask = BooleanArray(total) { smooth[it] >= otsuThresh }
        // Morphological closing (dilate -> erode with radius 2) fills text/tables inside the paper!
        val dilated = morphOp(rawMask, width, height, radius = 2, isDilate = true)
        val closed = morphOp(dilated, width, height, radius = 2, isDilate = false)

        // Connected component labeling; choose the strongest component near the frame center
        val labels = IntArray(total)
        val queue = IntArray(total)
        var currentLabel = 0
        var bestScore = -1f
        var bestLabel = 0
        var bestArea = 0

        val cxTarget = width * 0.5f
        val cyTarget = height * 0.5f

        for (startIdx in 0 until total) {
            if (!closed[startIdx] || labels[startIdx] != 0) continue
            currentLabel++
            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            labels[startIdx] = currentLabel

            var sumX = 0L
            var sumY = 0L
            var area = 0
            var borderTouch = 0

            while (head < tail) {
                val idx = queue[head++]
                val y = idx / width
                val x = idx - y * width
                area++
                sumX += x
                sumY += y
                if (x <= 1 || x >= width - 2 || y <= 1 || y >= height - 2) borderTouch++

                if (x > 0 && closed[idx - 1] && labels[idx - 1] == 0) {
                    labels[idx - 1] = currentLabel; queue[tail++] = idx - 1
                }
                if (x + 1 < width && closed[idx + 1] && labels[idx + 1] == 0) {
                    labels[idx + 1] = currentLabel; queue[tail++] = idx + 1
                }
                if (y > 0 && closed[idx - width] && labels[idx - width] == 0) {
                    labels[idx - width] = currentLabel; queue[tail++] = idx - width
                }
                if (y + 1 < height && closed[idx + width] && labels[idx + width] == 0) {
                    labels[idx + width] = currentLabel; queue[tail++] = idx + width
                }
            }

            val areaRatio = area.toFloat() / total
            if (areaRatio < 0.09f || areaRatio > 0.94f) continue
            // Reject background frames mostly glued to all borders
            if (borderTouch > (width + height) * 1.45f) continue

            val mx = sumX.toFloat() / area
            val my = sumY.toFloat() / area
            val distNorm = hypot((mx - cxTarget) / width, (my - cyTarget) / height)
            val centerWeight = (1.35f - distNorm).coerceAtLeast(0.2f)
            val score = areaRatio * centerWeight
            if (score > bestScore) {
                bestScore = score
                bestLabel = currentLabel
                bestArea = area
            }
        }

        if (bestLabel == 0 || bestArea < 40) return null

        // Collect outer boundary pixels of the chosen paper component and snap each to local Sobel peak
        val boundaryPts = ArrayList<CornerPoint>(512)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                if (labels[idx] != bestLabel) continue
                val isBoundary = labels[idx - 1] != bestLabel ||
                    labels[idx + 1] != bestLabel ||
                    labels[idx - width] != bestLabel ||
                    labels[idx + width] != bestLabel
                if (!isBoundary) continue

                // Refine pixel position within 3x3 neighborhood to peak gradient edge
                var bestX = x
                var bestY = y
                var bestG = grad[idx]
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        val ng = grad[ny * width + nx]
                        if (ng > bestG) {
                            bestG = ng
                            bestX = nx
                            bestY = ny
                        }
                    }
                }
                boundaryPts.add(CornerPoint(bestX.toFloat(), bestY.toFloat()))
            }
        }

        if (boundaryPts.size < 16) return null

        // Compute 2D Convex Hull -> find 4 corners forming largest quadrilateral
        val hull = convexHull(boundaryPts)
        if (hull.size < 4) return null
        val reducedHull = simplifyHull(hull, maxVertices = 14)
        val approxCorners = findMaxAreaQuad(reducedHull) ?: return null

        // Partition boundary points to each of the 4 edges & fit RANSAC lines
        val sideBuckets = Array(4) { ArrayList<CornerPoint>() }
        val maxSideDist = maxOf(width, height) * 0.055f
        for (pt in boundaryPts) {
            var bestSide = -1
            var bestDist = maxSideDist
            for (s in 0 until 4) {
                val a = approxCorners[s]
                val b = approxCorners[(s + 1) % 4]
                val d = pointToSegmentDistance(pt, a, b)
                if (d < bestDist) {
                    bestDist = d
                    bestSide = s
                }
            }
            if (bestSide >= 0) sideBuckets[bestSide].add(pt)
        }

        val tol = maxOf(width, height) * 0.022f
        val lines = Array<Line2D?>(4) { null }
        for (s in 0 until 4) {
            lines[s] = if (sideBuckets[s].size >= 6) {
                fitLineRansac(sideBuckets[s], tol)
            } else {
                lineThrough(approxCorners[s], approxCorners[(s + 1) % 4])
            }
        }

        val cornersPx = ArrayList<CornerPoint>(4)
        for (s in 0 until 4) {
            val lPrev = lines[(s + 3) % 4] ?: return null
            val lCurr = lines[s] ?: return null
            val inter = intersectLines(lPrev, lCurr)
            val fallback = approxCorners[s]
            val chosen = if (inter != null && hypot(inter.x - fallback.x, inter.y - fallback.y) < maxOf(width, height) * 0.15f) {
                inter
            } else {
                fallback
            }
            cornersPx.add(chosen)
        }

        val orderedNormalized = orderNormalizedClockwise(cornersPx, width, height)
        return if (isValidQuad(orderedNormalized)) orderedNormalized else null
    }

    private fun detectViaGradientRays(
        grad: IntArray,
        width: Int,
        height: Int,
        gradSum: Long,
        gradCount: Int,
        maxGrad: Int
    ): List<CornerPoint>? {
        val meanGrad = (gradSum / gradCount).toFloat()
        val edgeThresh = max(48, min((meanGrad * 2.4f).toInt(), (maxGrad * 0.35f).toInt()))

        val stripCount = 24
        val margin = 3
        val halfY = (height * 0.56f).toInt()
        val halfX = (width * 0.56f).toInt()

        val topPts = ArrayList<CornerPoint>(stripCount)
        val bottomPts = ArrayList<CornerPoint>(stripCount)
        val leftPts = ArrayList<CornerPoint>(stripCount)
        val rightPts = ArrayList<CornerPoint>(stripCount)

        for (i in 0 until stripCount) {
            val frac = 0.14f + 0.72f * (i.toFloat() / (stripCount - 1))
            val x = (frac * (width - 1)).toInt().coerceIn(margin, width - margin - 1)

            findStrongestInRange(margin, halfY, edgeThresh) { y -> grad[y * width + x] }?.let { y ->
                topPts.add(CornerPoint(x.toFloat(), y.toFloat()))
            }
            findStrongestInRange(height - halfY, height - 1 - margin, edgeThresh) { y -> grad[y * width + x] }?.let { y ->
                bottomPts.add(CornerPoint(x.toFloat(), y.toFloat()))
            }
        }

        for (i in 0 until stripCount) {
            val frac = 0.14f + 0.72f * (i.toFloat() / (stripCount - 1))
            val y = (frac * (height - 1)).toInt().coerceIn(margin, height - margin - 1)

            findStrongestInRange(margin, halfX, edgeThresh) { x -> grad[y * width + x] }?.let { x ->
                leftPts.add(CornerPoint(x.toFloat(), y.toFloat()))
            }
            findStrongestInRange(width - halfX, width - 1 - margin, edgeThresh) { x -> grad[y * width + x] }?.let { x ->
                rightPts.add(CornerPoint(x.toFloat(), y.toFloat()))
            }
        }

        if (topPts.size < 5 || bottomPts.size < 5 || leftPts.size < 5 || rightPts.size < 5) return null

        val tol = maxOf(width, height) * 0.024f
        val topLine = fitLineRansac(topPts, tol) ?: return null
        val bottomLine = fitLineRansac(bottomPts, tol) ?: return null
        val leftLine = fitLineRansac(leftPts, tol) ?: return null
        val rightLine = fitLineRansac(rightPts, tol) ?: return null

        val tl = intersectLines(topLine, leftLine) ?: return null
        val tr = intersectLines(topLine, rightLine) ?: return null
        val br = intersectLines(bottomLine, rightLine) ?: return null
        val bl = intersectLines(bottomLine, leftLine) ?: return null

        val ordered = orderNormalizedClockwise(listOf(tl, tr, br, bl), width, height)
        return if (isValidQuad(ordered)) ordered else null
    }

    private inline fun findStrongestInRange(
        start: Int,
        endInclusive: Int,
        threshold: Int,
        score: (Int) -> Int
    ): Int? {
        var bestPos = -1
        var bestVal = threshold - 1
        for (p in start..endInclusive) {
            val v = score(p)
            if (v > bestVal) {
                bestVal = v
                bestPos = p
            }
        }
        return if (bestPos >= 0) bestPos else null
    }

    private fun morphOp(
        src: BooleanArray,
        width: Int,
        height: Int,
        radius: Int,
        isDilate: Boolean
    ): BooleanArray {
        val temp = BooleanArray(width * height)
        val out = BooleanArray(width * height)
        // Separable horizontal pass
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var res = !isDilate
                val x0 = (x - radius).coerceAtLeast(0)
                val x1 = (x + radius).coerceAtMost(width - 1)
                for (kx in x0..x1) {
                    val v = src[row + kx]
                    if (isDilate && v) { res = true; break }
                    if (!isDilate && !v) { res = false; break }
                }
                temp[row + x] = res
            }
        }
        // Separable vertical pass
        for (y in 0 until height) {
            val y0 = (y - radius).coerceAtLeast(0)
            val y1 = (y + radius).coerceAtMost(height - 1)
            for (x in 0 until width) {
                var res = !isDilate
                for (ky in y0..y1) {
                    val v = temp[ky * width + x]
                    if (isDilate && v) { res = true; break }
                    if (!isDilate && !v) { res = false; break }
                }
                out[y * width + x] = res
            }
        }
        return out
    }

    private fun convexHull(pts: List<CornerPoint>): List<CornerPoint> {
        val sorted = pts.sortedWith(compareBy<CornerPoint> { it.x }.thenBy { it.y })
        if (sorted.size < 3) return sorted

        val lower = ArrayList<CornerPoint>(sorted.size)
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<CornerPoint>(sorted.size)
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    private fun simplifyHull(hull: List<CornerPoint>, maxVertices: Int): List<CornerPoint> {
        if (hull.size <= maxVertices) return hull
        val list = hull.toMutableList()
        while (list.size > maxVertices) {
            var minArea = Float.MAX_VALUE
            var minIdx = 0
            val n = list.size
            for (i in 0 until n) {
                val prev = list[(i + n - 1) % n]
                val curr = list[i]
                val next = list[(i + 1) % n]
                val area = abs(cross(prev, curr, next)) * 0.5f
                if (area < minArea) {
                    minArea = area
                    minIdx = i
                }
            }
            list.removeAt(minIdx)
        }
        return list
    }

    private fun findMaxAreaQuad(hull: List<CornerPoint>): List<CornerPoint>? {
        val n = hull.size
        if (n < 4) return null
        if (n == 4) return hull
        var bestArea = -1f
        var bestQuad: List<CornerPoint>? = null
        for (a in 0 until n - 3) {
            for (b in a + 1 until n - 2) {
                for (c in b + 1 until n - 1) {
                    for (d in c + 1 until n) {
                        val q = listOf(hull[a], hull[b], hull[c], hull[d])
                        val area = polygonArea(q)
                        if (area > bestArea) {
                            bestArea = area
                            bestQuad = q
                        }
                    }
                }
            }
        }
        return bestQuad
    }

    private fun orderNormalizedClockwise(pts: List<CornerPoint>, width: Int, height: Int): List<CornerPoint> {
        val norm = pts.map {
            CornerPoint(
                (it.x / (width - 1)).coerceIn(0.01f, 0.99f),
                (it.y / (height - 1)).coerceIn(0.01f, 0.99f)
            )
        }
        // Sort angularly around centroid, then rotate so Top-Left (min x+y) is index 0 & order is clockwise (screen Y down)
        val cx = norm.sumOf { it.x.toDouble() }.toFloat() / norm.size
        val cy = norm.sumOf { it.y.toDouble() }.toFloat() / norm.size
        val angular = norm.sortedBy { kotlin.math.atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        val tlIdx = angular.indices.minByOrNull { angular[it].x + angular[it].y } ?: 0
        val rotated = List(angular.size) { i -> angular[(tlIdx + i) % angular.size] }
        return rotated
    }

    private fun cross(o: CornerPoint, a: CornerPoint, b: CornerPoint): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun pointToSegmentDistance(p: CornerPoint, a: CornerPoint, b: CornerPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-4f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private data class Line2D(val a: Float, val b: Float, val c: Float)

    private fun lineThrough(p1: CornerPoint, p2: CornerPoint): Line2D? {
        val dx = p2.x - p1.x
        val dy = p2.y - p1.y
        val len = sqrt(dx * dx + dy * dy)
        if (len < 1e-3f) return null
        val a = -dy / len
        val b = dx / len
        val c = -(a * p1.x + b * p1.y)
        return Line2D(a, b, c)
    }

    private fun fitLineRansac(points: List<CornerPoint>, tolerance: Float): Line2D? {
        if (points.size < 2) return null
        val step = (points.size / 18).coerceAtLeast(1)
        val sample = points.filterIndexed { idx, _ -> idx % step == 0 }.ifEmpty { points }

        var bestInliers = emptyList<CornerPoint>()
        for (i in 0 until sample.size - 1) {
            for (j in i + 1 until sample.size) {
                val p1 = sample[i]
                val p2 = sample[j]
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                val len = sqrt(dx * dx + dy * dy)
                if (len < 3f) continue
                val a = -dy / len
                val b = dx / len
                val c = -(a * p1.x + b * p1.y)

                val inliers = points.filter { pt -> abs(a * pt.x + b * pt.y + c) <= tolerance }
                if (inliers.size > bestInliers.size) {
                    bestInliers = inliers
                }
            }
        }

        val used = if (bestInliers.size >= 3) bestInliers else points
        if (used.size < 2) return null

        var mx = 0f
        var my = 0f
        used.forEach { mx += it.x; my += it.y }
        mx /= used.size
        my /= used.size

        var sxx = 0f
        var syy = 0f
        var sxy = 0f
        used.forEach {
            val ux = it.x - mx
            val uy = it.y - my
            sxx += ux * ux
            syy += uy * uy
            sxy += ux * uy
        }

        return if (sxx >= syy) {
            val slope = if (sxx > 1e-4f) sxy / sxx else 0f
            Line2D(-slope, 1f, slope * mx - my)
        } else {
            val invSlope = if (syy > 1e-4f) sxy / syy else 0f
            Line2D(1f, -invSlope, invSlope * my - mx)
        }
    }

    private fun intersectLines(l1: Line2D, l2: Line2D): CornerPoint? {
        val det = l1.a * l2.b - l2.a * l1.b
        if (abs(det) < 1e-4f) return null
        val x = (l1.b * l2.c - l2.b * l1.c) / det
        val y = (l2.a * l1.c - l1.a * l2.c) / det
        return CornerPoint(x, y)
    }

    fun isValidQuad(corners: List<CornerPoint>): Boolean {
        if (corners.size != 4) return false
        val area = polygonArea(corners)
        if (area < 0.08f || area > 0.96f) return false

        for (i in 0 until 4) {
            val p0 = corners[i]
            val p1 = corners[(i + 1) % 4]
            val p2 = corners[(i + 2) % 4]
            val sideLen = hypot(p1.x - p0.x, p1.y - p0.y)
            if (sideLen < 0.14f) return false
            val crossVal = (p1.x - p0.x) * (p2.y - p1.y) - (p1.y - p0.y) * (p2.x - p1.x)
            if (crossVal <= 0.002f) return false
        }
        return true
    }

    private fun polygonArea(pts: List<CornerPoint>): Float {
        var sum = 0f
        for (i in pts.indices) {
            val j = (i + 1) % pts.size
            sum += pts[i].x * pts[j].y - pts[j].x * pts[i].y
        }
        return abs(sum) * 0.5f
    }

    private fun hypot(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)
}
