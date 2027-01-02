package com.example

import com.example.domain.model.CellSelectionRange
import com.example.domain.model.ExcelPrintScaleMode
import com.example.domain.model.PrintOptions
import com.example.engine.PrintRangeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintRangeParserTest {

    @Test
    fun `parseExcelRange handles normal dollar reversed single and invalid inputs`() {
        assertEquals(CellSelectionRange(0, 0, 19, 5), PrintRangeParser.parseExcelRange("A1:F20"))
        assertEquals(CellSelectionRange(1, 1, 9, 3), PrintRangeParser.parseExcelRange("\$b\$2 : \$d\$10"))
        assertEquals(CellSelectionRange(2, 1, 5, 4), PrintRangeParser.parseExcelRange("E6:B3"))
        assertEquals(CellSelectionRange(4, 2, 4, 2), PrintRangeParser.parseExcelRange("C5"))
        assertEquals(CellSelectionRange(0, 26, 0, 27), PrintRangeParser.parseExcelRange("AA1:AB1"))

        assertNull(PrintRangeParser.parseExcelRange(""))
        assertNull(PrintRangeParser.parseExcelRange("A0:B5"))
        assertNull(PrintRangeParser.parseExcelRange("A1:B2:C3"))
        assertNull(PrintRangeParser.parseExcelRange("INVALID"))
    }

    @Test
    fun `formatExcelRange formats single and multi-cell ranges`() {
        assertEquals("C5", PrintRangeParser.formatExcelRange(CellSelectionRange(4, 2, 4, 2)))
        assertEquals("B3:E6", PrintRangeParser.formatExcelRange(CellSelectionRange(5, 4, 2, 1)))
    }

    @Test
    fun `parsePageRanges handles single ranges reversed bounds duplicates and clamping`() {
        assertNull(PrintRangeParser.parsePageRanges("   "))
        assertEquals(setOf(0, 1, 2, 4), PrintRangeParser.parsePageRanges("1-3, 5", totalPages = 10))
        assertEquals(setOf(1, 2, 3), PrintRangeParser.parsePageRanges("4-2", totalPages = 5))
        assertEquals(setOf(0, 1, 2), PrintRangeParser.parsePageRanges("1-99", totalPages = 3))
        assertTrue(PrintRangeParser.parsePageRanges("0-2", totalPages = 5)!!.isEmpty())
        assertTrue(PrintRangeParser.parsePageRanges("abc", totalPages = 5)!!.isEmpty())
        assertTrue(PrintRangeParser.isValidPageRangeSyntax("1-3, 5"))
        assertFalse(PrintRangeParser.isValidPageRangeSyntax("1--3"))
    }

    @Test
    fun `PrintOptions effectiveScaleMode preserves backward compatibility`() {
        assertEquals(ExcelPrintScaleMode.NORMAL, PrintOptions().effectiveScaleMode)
        assertEquals(ExcelPrintScaleMode.FIT_ONE_PAGE, PrintOptions(fitToOnePage = true).effectiveScaleMode)
        assertEquals(
            ExcelPrintScaleMode.FIT_WIDTH,
            PrintOptions(excelScaleMode = ExcelPrintScaleMode.FIT_WIDTH).effectiveScaleMode
        )
    }
}
