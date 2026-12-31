package com.example.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.domain.model.CellBorderSide
import com.example.domain.model.CellBorders
import com.example.ui.theme.PlusJakartaSans
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val HexColorCache = ConcurrentHashMap<String, Color>()
private val InvalidColorSentinel = Color(0x00000001)
private val DefaultBorderInk = Color(0xFF1E293B)

fun parseHexColorOrNull(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    val cached = HexColorCache[hex]
    if (cached != null) {
        return if (cached == InvalidColorSentinel) null else cached
    }
    val cleaned = hex.trim().removePrefix("#")
    val parsed = runCatching {
        when (cleaned.length) {
            6 -> Color(("FF$cleaned").toLong(16))
            8 -> Color(cleaned.toLong(16))
            else -> null
        }
    }.getOrNull()
    if (HexColorCache.size < 512) {
        HexColorCache[hex] = parsed ?: InvalidColorSentinel
    }
    return parsed
}

fun mapPcFontFamily(fontName: String?): FontFamily {
    val lower = fontName?.trim()?.lowercase(Locale.US).orEmpty()
    return when {
        lower.contains("times") || lower.contains("georgia") || lower.contains("cambria") ||
            lower.contains("garamond") || lower.contains("palatino") ||
            (lower.contains("serif") && !lower.contains("sans")) ->
            FontFamily.Serif
        lower.contains("consolas") || lower.contains("courier") || lower.contains("mono") ||
            lower.contains("menlo") || lower.contains("fira code") ->
            FontFamily.Monospace
        else -> PlusJakartaSans
    }
}

fun Modifier.drawExcelCellBorders(
    borders: CellBorders,
    showDefaultGridline: Boolean,
    defaultGridColor: Color,
    isSelected: Boolean,
    selectedColor: Color
): Modifier = this.drawBehind {
    val w = size.width
    val h = size.height

    if (showDefaultGridline) {
        val gridStroke = 0.75.dp.toPx()
        drawLine(defaultGridColor, Offset(w, 0f), Offset(w, h), strokeWidth = gridStroke)
        drawLine(defaultGridColor, Offset(0f, h), Offset(w, h), strokeWidth = gridStroke)
    }

    fun strokeWidthFor(side: CellBorderSide): Float = when (side.style.lowercase(Locale.US)) {
        "thick" -> 2.4.dp.toPx()
        "medium", "mediumdashed" -> 1.7.dp.toPx()
        "double" -> 1.8.dp.toPx()
        else -> 1.0.dp.toPx()
    }

    if (borders.top.isVisible) {
        val col = parseHexColorOrNull(borders.top.colorHex) ?: DefaultBorderInk
        drawLine(col, Offset(0f, 0f), Offset(w, 0f), strokeWidth = strokeWidthFor(borders.top))
    }
    if (borders.bottom.isVisible) {
        val col = parseHexColorOrNull(borders.bottom.colorHex) ?: DefaultBorderInk
        val sw = strokeWidthFor(borders.bottom)
        drawLine(col, Offset(0f, h - sw / 2f), Offset(w, h - sw / 2f), strokeWidth = sw)
    }
    if (borders.left.isVisible) {
        val col = parseHexColorOrNull(borders.left.colorHex) ?: DefaultBorderInk
        drawLine(col, Offset(0f, 0f), Offset(0f, h), strokeWidth = strokeWidthFor(borders.left))
    }
    if (borders.right.isVisible) {
        val col = parseHexColorOrNull(borders.right.colorHex) ?: DefaultBorderInk
        val sw = strokeWidthFor(borders.right)
        drawLine(col, Offset(w - sw / 2f, 0f), Offset(w - sw / 2f, h), strokeWidth = sw)
    }

    if (isSelected) {
        val sw = 2.dp.toPx()
        drawLine(selectedColor, Offset(0f, sw / 2f), Offset(w, sw / 2f), strokeWidth = sw)
        drawLine(selectedColor, Offset(0f, h - sw / 2f), Offset(w, h - sw / 2f), strokeWidth = sw)
        drawLine(selectedColor, Offset(sw / 2f, 0f), Offset(sw / 2f, h), strokeWidth = sw)
        drawLine(selectedColor, Offset(w - sw / 2f, 0f), Offset(w - sw / 2f, h), strokeWidth = sw)
    }
}
