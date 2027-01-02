package com.example.engine

import com.example.domain.model.CellSelectionRange
import java.util.Locale

/**
 * Parses and formats user-entered Excel print areas (e.g. "A1:F20", "$B$2:$D$10", "C5")
 * and Word/PDF page range selections (e.g. "1-3, 5").
 */
object PrintRangeParser {

    private val CELL_REF_REGEX = Regex("^\\$?([A-Za-z]+)\\$?(\\d+)$")

    fun parseExcelRange(input: String): CellSelectionRange? {
        val cleaned = input.trim().uppercase(Locale.US).replace(" ", "")
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split(":")
        if (parts.size > 2) return null
        val start = parseCellRef(parts[0]) ?: return null
        val end = if (parts.size == 2) parseCellRef(parts[1]) ?: return null else start
        return CellSelectionRange(
            startRow = start.first,
            startCol = start.second,
            endRow = end.first,
            endCol = end.second
        ).normalized()
    }

    private fun parseCellRef(ref: String): Pair<Int, Int>? {
        val m = CELL_REF_REGEX.matchEntire(ref.trim()) ?: return null
        val colLetters = m.groupValues[1]
        val rowNum = m.groupValues[2].toIntOrNull() ?: return null
        if (rowNum < 1) return null
        var col = 0
        for (ch in colLetters) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return (rowNum - 1) to (col - 1)
    }

    fun formatExcelRange(range: CellSelectionRange): String {
        val n = range.normalized()
        val start = FormulaEvaluator.formatAddress(n.startRow, n.startCol)
        val end = FormulaEvaluator.formatAddress(n.endRow, n.endCol)
        return if (n.isSingleCell) start else "$start:$end"
    }

    /**
     * Parses a 1-based page range string such as "1-3, 5".
     * Returns null when input is blank (meaning "all pages").
     * Returns an empty set when input is invalid or out of range.
     */
    fun parsePageRanges(input: String, totalPages: Int = Int.MAX_VALUE): Set<Int>? {
        val cleaned = input.trim().replace(" ", "")
        if (cleaned.isEmpty()) return null
        val result = linkedSetOf<Int>()
        val tokens = cleaned.split(",").filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        for (token in tokens) {
            if (token.contains("-")) {
                val bounds = token.split("-")
                if (bounds.size != 2) return emptySet()
                val start = bounds[0].toIntOrNull() ?: return emptySet()
                val end = bounds[1].toIntOrNull() ?: return emptySet()
                if (start < 1 || end < 1) return emptySet()
                val lo = minOf(start, end)
                val hi = maxOf(start, end).coerceAtMost(totalPages)
                for (p in lo..hi) {
                    if (p <= totalPages) result.add(p - 1)
                }
            } else {
                val p = token.toIntOrNull() ?: return emptySet()
                if (p < 1) return emptySet()
                if (p <= totalPages) result.add(p - 1)
            }
        }
        return result
    }

    fun isValidPageRangeSyntax(input: String): Boolean {
        if (input.isBlank()) return true
        val parsed = parsePageRanges(input)
        return parsed != null && parsed.isNotEmpty()
    }
}
