package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import com.example.domain.model.PaperSizeOption
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

enum class ScanFilterMode(val label: String) {
    ENHANCED("Tài liệu sáng"),
    BLACK_AND_WHITE("Đen trắng"),
    ORIGINAL("Màu gốc")
}

/**
 * Handles perspective correction (4-corner warp), document contrast enhancement,
 * EXIF-safe image loading, and multi-page PDF assembly from scanned pages.
 */
object DocumentScannerEngine {

    /**
     * Orders any 4 arbitrary points cleanly as [TopLeft, TopRight, BottomRight, BottomLeft].
     */
    fun orderCornersClockwise(corners: List<PointF>): List<PointF> {
        if (corners.size != 4) return PaperCornerDetector.defaultPointFs()
        val tl = corners.minBy { it.x + it.y }
        val br = corners.maxBy { it.x + it.y }
        val remaining = corners.filter { it !== tl && it !== br }
        val tr: PointF
        val bl: PointF
        if (remaining.size == 2) {
            if (remaining[0].x - remaining[0].y >= remaining[1].x - remaining[1].y) {
                tr = remaining[0]
                bl = remaining[1]
            } else {
                tr = remaining[1]
                bl = remaining[0]
            }
        } else {
            tr = corners.maxBy { it.x - it.y }
            bl = corners.minBy { it.x - it.y }
        }
        return listOf(
            PointF(tl.x.coerceIn(0f, 1f), tl.y.coerceIn(0f, 1f)),
            PointF(tr.x.coerceIn(0f, 1f), tr.y.coerceIn(0f, 1f)),
            PointF(br.x.coerceIn(0f, 1f), br.y.coerceIn(0f, 1f)),
            PointF(bl.x.coerceIn(0f, 1f), bl.y.coerceIn(0f, 1f))
        )
    }

    /**
     * Warps the quadrilateral specified by normalized [corners] ([0f..1f]) in [source] into a straight
     * upright document bitmap, optionally rotated by [rotationSteps90] * 90 deg and enhanced with [filter].
     */
    fun warpPerspectiveAndEnhance(
        source: Bitmap,
        corners: List<PointF>,
        filter: ScanFilterMode = ScanFilterMode.ENHANCED,
        rotationSteps90: Int = 0
    ): Bitmap {
        val ordered = orderCornersClockwise(corners)
        val w = source.width.toFloat().coerceAtLeast(16f)
        val h = source.height.toFloat().coerceAtLeast(16f)

        val tlX = ordered[0].x * w
        val tlY = ordered[0].y * h
        val trX = ordered[1].x * w
        val trY = ordered[1].y * h
        val brX = ordered[2].x * w
        val brY = ordered[2].y * h
        val blX = ordered[3].x * w
        val blY = ordered[3].y * h

        val topWidth = hypot(trX - tlX, trY - tlY)
        val bottomWidth = hypot(brX - blX, brY - blY)
        val leftHeight = hypot(blX - tlX, blY - tlY)
        val rightHeight = hypot(brX - trX, brY - trY)

        var outW = max(topWidth, bottomWidth).roundToInt().coerceAtLeast(120)
        var outH = max(leftHeight, rightHeight).roundToInt().coerceAtLeast(120)

        val maxSide = 1750
        if (outW > maxSide || outH > maxSide) {
            val scale = maxSide.toFloat() / max(outW, outH)
            outW = (outW * scale).roundToInt().coerceAtLeast(120)
            outH = (outH * scale).roundToInt().coerceAtLeast(120)
        }

        val srcPts = floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY)
        val dstPts = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())

        val matrix = Matrix().apply {
            setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        }

        val warped = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(warped)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = buildFilterColorMatrix(filter)?.let { ColorMatrixColorFilter(it) }
        }
        canvas.drawBitmap(source, matrix, paint)

        val rotSteps = ((rotationSteps90 % 4) + 4) % 4
        return if (rotSteps == 0) {
            warped
        } else {
            val rotMatrix = Matrix().apply { postRotate(rotSteps * 90f) }
            val rotated = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, rotMatrix, true)
            if (rotated !== warped) warped.recycle()
            rotated
        }
    }

    private fun buildFilterColorMatrix(mode: ScanFilterMode): ColorMatrix? = when (mode) {
        ScanFilterMode.ORIGINAL -> null
        ScanFilterMode.ENHANCED -> {
            // Boost paper brightness + crisp contrast for clear readable documents
            val contrast = 1.28f
            val translate = -20f
            val contrastCm = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val sat = ColorMatrix().apply { setSaturation(1.06f) }
            contrastCm.preConcat(sat)
            contrastCm
        }
        ScanFilterMode.BLACK_AND_WHITE -> {
            val gray = ColorMatrix().apply { setSaturation(0f) }
            val contrast = 1.65f
            val translate = -68f
            val bwCm = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            bwCm.preConcat(gray)
            bwCm
        }
    }

    /**
     * Generates a compact, multi-page PDF byte array from scanned page bitmaps.
     */
    fun createMultiPagePdfFromBitmaps(
        pages: List<Bitmap>,
        paperSize: PaperSizeOption = PaperSizeOption.A4
    ): ByteArray {
        require(pages.isNotEmpty()) { "Cần ít nhất 1 trang để tạo PDF" }
        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { idx, pageBmp ->
                val isWide = pageBmp.width > pageBmp.height * 1.15f
                val pageW = if (isWide) paperSize.heightPt else paperSize.widthPt
                val pageH = if (isWide) paperSize.widthPt else paperSize.heightPt
                val margin = 18f
                val availW = pageW - margin * 2
                val availH = pageH - margin * 2

                val scale = minOf(availW / pageBmp.width.coerceAtLeast(1), availH / pageBmp.height.coerceAtLeast(1))
                val drawW = pageBmp.width * scale
                val drawH = pageBmp.height * scale
                val left = margin + (availW - drawW) / 2f
                val top = margin + (availH - drawH) / 2f

                val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawBitmap(
                    pageBmp,
                    null,
                    RectF(left, top, left + drawW, top + drawH),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
                pdf.finishPage(page)
            }
            val out = ByteArrayOutputStream()
            pdf.writeTo(out)
            return out.toByteArray()
        } finally {
            pdf.close()
        }
    }

    /**
     * Decodes a captured image file safely within [maxDim] pixels while respecting EXIF orientation.
     */
    fun decodeOrientedBitmap(file: File, maxDim: Int = 2000): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sample = 1
        while ((rawW / sample) > maxDim || (rawH / sample) > maxDim) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val rawBmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val rotationDeg = runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        if (rotationDeg == 0f) return rawBmp
        val m = Matrix().apply { postRotate(rotationDeg) }
        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
        if (rotated !== rawBmp) rawBmp.recycle()
        return rotated
    }
}
