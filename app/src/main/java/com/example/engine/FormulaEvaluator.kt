package com.example.engine

import com.example.domain.model.CellFormatType
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

object FormulaEvaluator {

    private val cellRefRegex = Regex("""^\$?([A-Za-z]+)\$?([1-9][0-9]*)$""")

    private data class SheetCellKey(val sheetIdx: Int, val row: Int, val col: Int)

    fun colIndexToName(col: Int): String {
        var c = col
        val sb = StringBuilder()
        while (c >= 0) {
            sb.append(('A' + (c % 26)))
            c = c / 26 - 1
        }
        return sb.reverse().toString()
    }

    fun colNameToIndex(name: String): Int {
        var result = 0
        for (ch in name.uppercase(Locale.US)) {
            if (ch in 'A'..'Z') {
                result = result * 26 + (ch - 'A' + 1)
            }
        }
        return result - 1
    }

    fun parseCellAddress(ref: String): Pair<Int, Int>? {
        val match = cellRefRegex.matchEntire(ref.trim()) ?: return null
        val colName = match.groupValues[1]
        val rowNum = match.groupValues[2].toIntOrNull() ?: return null
        return (rowNum - 1) to colNameToIndex(colName)
    }

    private fun parseSheetAndCellAddress(
        ref: String,
        currentSheetIdx: Int,
        sheetLookup: Map<String, Int>
    ): Pair<Int, Pair<Int, Int>>? {
        val trimmed = ref.trim()
        if (trimmed.isEmpty()) return null
        val bangIdx = findBangOutsideQuotes(trimmed)
        if (bangIdx < 0) {
            val addr = parseCellAddress(trimmed) ?: return null
            return currentSheetIdx to addr
        }
        val rawSheetPart = trimmed.substring(0, bangIdx).trim()
        val cellPart = trimmed.substring(bangIdx + 1).trim()
        val addr = parseCellAddress(cellPart) ?: return null
        val sheetName = unquoteSheetName(rawSheetPart)
        val targetSheetIdx = sheetLookup[sheetName.trim().lowercase(Locale.US)] ?: return null
        return targetSheetIdx to addr
    }

    private fun findBangOutsideQuotes(s: String): Int {
        var inSingle = false
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\'') {
                if (inSingle && i + 1 < s.length && s[i + 1] == '\'') {
                    i += 2
                    continue
                }
                inSingle = !inSingle
            } else if (!inSingle && ch == '!') {
                return i
            }
            i++
        }
        return -1
    }

    private fun unquoteSheetName(raw: String): String {
        val t = raw.trim()
        return if (t.length >= 2 && t.startsWith("'") && t.endsWith("'")) {
            t.substring(1, t.length - 1).replace("''", "'")
        } else {
            t
        }
    }

    fun formatAddress(row: Int, col: Int): String = "${colIndexToName(col)}${row + 1}"

    fun evaluateSheet(sheet: ExcelSheet): ExcelSheet =
        evaluateWorkbook(ExcelWorkbookModel(title = "", sheets = listOf(sheet))).sheets.first()

    fun evaluateWorkbook(workbook: ExcelWorkbookModel): ExcelWorkbookModel {
        if (workbook.sheets.isEmpty()) return workbook
        val sheetLookup = HashMap<String, Int>(workbook.sheets.size)
        workbook.sheets.forEachIndexed { index, sheet ->
            sheetLookup[sheet.name.trim().lowercase(Locale.US)] = index
        }
        val cache = HashMap<SheetCellKey, ExcelCell>()
        val visiting = HashSet<SheetCellKey>()

        val updatedSheets = workbook.sheets.mapIndexed { sheetIdx, sheet ->
            val evaluated = LinkedHashMap<Pair<Int, Int>, ExcelCell>(sheet.cells.size)
            for ((coord, _) in sheet.cells) {
                val result = evaluateCellInWorkbook(
                    key = SheetCellKey(sheetIdx, coord.first, coord.second),
                    sheets = workbook.sheets,
                    sheetLookup = sheetLookup,
                    cache = cache,
                    visiting = visiting
                )
                evaluated[coord] = result
            }
            sheet.copy(cells = evaluated)
        }
        return workbook.copy(sheets = updatedSheets)
    }

    private fun evaluateCellInWorkbook(
        key: SheetCellKey,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): ExcelCell {
        cache[key]?.let { return it }
        val sheet = sheets.getOrNull(key.sheetIdx)
        val cell = sheet?.cells?.get(key.row to key.col) ?: ExcelCell(row = key.row, col = key.col)
        val raw = cell.rawInput.trim()

        if (!raw.startsWith("=")) {
            val formatted = formatDisplayValue(raw, cell.formatType, cell.numberFormatCode)
            val updated = cell.copy(evaluatedValue = formatted, hasError = false)
            cache[key] = updated
            return updated
        }

        if (!visiting.add(key)) {
            val cycleErr = cell.copy(evaluatedValue = "#CYCLE!", hasError = true)
            cache[key] = cycleErr
            return cycleErr
        }

        val updated = try {
            val expr = raw.substring(1).trim()
            val value = evalExpression(expr, key.sheetIdx, sheets, sheetLookup, cache, visiting)
            val display = formatEvalResult(value, cell.formatType, cell.numberFormatCode)
            cell.copy(evaluatedValue = display, hasError = false)
        } catch (e: CycleException) {
            cell.copy(evaluatedValue = "#CYCLE!", hasError = true)
        } catch (e: UnsupportedFormulaException) {
            val cached = cell.cachedFormulaValue
            if (cached != null) {
                val formatted = formatDisplayValue(cached, cell.formatType, cell.numberFormatCode)
                cell.copy(evaluatedValue = formatted, hasError = false)
            } else {
                cell.copy(evaluatedValue = "#ERR", hasError = true)
            }
        } catch (e: Exception) {
            cell.copy(evaluatedValue = "#ERR", hasError = true)
        } finally {
            visiting.remove(key)
        }

        cache[key] = updated
        return updated
    }

    private class CycleException : RuntimeException()
    private class UnsupportedFormulaException(msg: String) : RuntimeException(msg)

    private sealed interface EvalVal {
        data class Num(val v: Double) : EvalVal
        data class Str(val v: String) : EvalVal
    }

    private fun evalExpression(
        expr: String,
        currentSheetIdx: Int,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): EvalVal {
        val trimmed = expr.trim()
        if (trimmed.isEmpty()) return EvalVal.Str("")
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2 &&
            findClosingQuote(trimmed, 0) == trimmed.length - 1
        ) {
            return EvalVal.Str(trimmed.substring(1, trimmed.length - 1).replace("\"\"", "\""))
        }

        // String concatenation (&) at top level
        val concatParts = splitTopLevelByChar(trimmed, '&')
        if (concatParts.size > 1) {
            val sb = StringBuilder()
            for (part in concatParts) {
                val v = evalExpression(part, currentSheetIdx, sheets, sheetLookup, cache, visiting)
                sb.append(evalToString(v))
            }
            return EvalVal.Str(sb.toString())
        }

        // Direct single-cell or cross-sheet reference (preserves string / formatted values cleanly!)
        parseSheetAndCellAddress(trimmed, currentSheetIdx, sheetLookup)?.let { (targetSheetIdx, coord) ->
            val targetCell = evaluateCellInWorkbook(
                key = SheetCellKey(targetSheetIdx, coord.first, coord.second),
                sheets = sheets,
                sheetLookup = sheetLookup,
                cache = cache,
                visiting = visiting
            )
            if (targetCell.hasError) {
                if (targetCell.evaluatedValue == "#CYCLE!") throw CycleException()
                throw IllegalStateException("Ref error")
            }
            val rawNum = targetCell.rawInput.trim().toDoubleOrNull()
            if (rawNum != null) {
                val targetHasCustomFmt = targetCell.formatType != CellFormatType.GENERAL ||
                    !targetCell.numberFormatCode.isNullOrBlank()
                return if (targetHasCustomFmt) {
                    EvalVal.Str(targetCell.evaluatedValue)
                } else {
                    EvalVal.Num(rawNum)
                }
            }
            return EvalVal.Str(targetCell.evaluatedValue)
        }

        val upper = trimmed.uppercase(Locale.US)
        // IF(cond, trueExpr, falseExpr)
        if (upper.startsWith("IF(") && findMatchingParen(trimmed, 2) == trimmed.length - 1) {
            val inner = trimmed.substring(3, trimmed.length - 1)
            val parts = splitTopLevelArgs(inner)
            if (parts.size >= 2) {
                val cond = evalCondition(parts[0], currentSheetIdx, sheets, sheetLookup, cache, visiting)
                val branch = if (cond) parts[1] else parts.getOrElse(2) { "FALSE" }
                return evalExpression(branch, currentSheetIdx, sheets, sheetLookup, cache, visiting)
            }
        }

        // IFERROR(value, valueIfError)
        if (upper.startsWith("IFERROR(") && findMatchingParen(trimmed, 7) == trimmed.length - 1) {
            val inner = trimmed.substring(8, trimmed.length - 1)
            val parts = splitTopLevelArgs(inner)
            if (parts.size == 2) {
                return try {
                    evalExpression(parts[0], currentSheetIdx, sheets, sheetLookup, cache, visiting)
                } catch (e: CycleException) {
                    throw e
                } catch (_: Exception) {
                    evalExpression(parts[1], currentSheetIdx, sheets, sheetLookup, cache, visiting)
                }
            }
        }

        // CONCAT / CONCATENATE(...)
        if ((upper.startsWith("CONCAT(") || upper.startsWith("CONCATENATE(")) &&
            findMatchingParen(trimmed, trimmed.indexOf('(')) == trimmed.length - 1
        ) {
            val inner = trimmed.substringAfter('(').dropLast(1)
            val parts = splitTopLevelArgs(inner)
            val sb = StringBuilder()
            for (part in parts) {
                val pTrim = part.trim()
                val rangeVals = tryExpandRangeStrings(pTrim, currentSheetIdx, sheets, sheetLookup, cache, visiting)
                if (rangeVals != null) {
                    rangeVals.forEach { sb.append(it) }
                } else {
                    sb.append(evalToString(evalExpression(pTrim, currentSheetIdx, sheets, sheetLookup, cache, visiting)))
                }
            }
            return EvalVal.Str(sb.toString())
        }

        val parser = ExprParser(trimmed) { token ->
            resolveTokenOrFunction(token, currentSheetIdx, sheets, sheetLookup, cache, visiting)
        }
        return parser.parse()
    }

    private fun evalCondition(
        condExpr: String,
        currentSheetIdx: Int,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): Boolean {
        val ops = listOf(">=", "<=", "<>", "!=", "=", ">", "<")
        for (op in ops) {
            val idx = findOperatorOutsideQuotesAndParens(condExpr, op)
            if (idx > 0) {
                val left = evalExpression(condExpr.substring(0, idx), currentSheetIdx, sheets, sheetLookup, cache, visiting)
                val right = evalExpression(condExpr.substring(idx + op.length), currentSheetIdx, sheets, sheetLookup, cache, visiting)
                val lNum = (left as? EvalVal.Num)?.v
                val rNum = (right as? EvalVal.Num)?.v
                if (lNum != null && rNum != null) {
                    return when (op) {
                        ">=" -> lNum >= rNum
                        "<=" -> lNum <= rNum
                        "<>", "!=" -> abs(lNum - rNum) > 1e-9
                        "=" -> abs(lNum - rNum) <= 1e-9
                        ">" -> lNum > rNum
                        "<" -> lNum < rNum
                        else -> false
                    }
                } else {
                    val lStr = evalToString(left)
                    val rStr = evalToString(right)
                    return when (op) {
                        "=" -> lStr == rStr
                        "<>", "!=" -> lStr != rStr
                        else -> lStr.compareTo(rStr).let { cmp ->
                            when (op) {
                                ">=" -> cmp >= 0
                                "<=" -> cmp <= 0
                                ">" -> cmp > 0
                                "<" -> cmp < 0
                                else -> false
                            }
                        }
                    }
                }
            }
        }
        return (evalExpression(condExpr, currentSheetIdx, sheets, sheetLookup, cache, visiting) as? EvalVal.Num)?.v?.let { it != 0.0 } ?: false
    }

    private fun resolveTokenOrFunction(
        token: String,
        currentSheetIdx: Int,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): Double {
        val upper = token.uppercase(Locale.US)
        val parenIdx = upper.indexOf('(')
        if (parenIdx > 0 && upper.endsWith(")")) {
            val funcName = upper.substring(0, parenIdx).trim()
            val argStr = token.substring(parenIdx + 1, token.length - 1)
            return when (funcName) {
                "TODAY" -> if (argStr.isBlank()) currentExcelSerial(includeTime = false) else throw UnsupportedFormulaException("TODAY args")
                "NOW" -> if (argStr.isBlank()) currentExcelSerial(includeTime = true) else throw UnsupportedFormulaException("NOW args")
                "COUNTA" -> countNonEmptyArgs(argStr, currentSheetIdx, sheets, sheetLookup, cache, visiting).toDouble()
                "SUM", "AVERAGE", "AVG", "MIN", "MAX", "COUNT", "ABS", "INT", "ROUND" -> {
                    val numbers = expandFunctionArgs(argStr, currentSheetIdx, sheets, sheetLookup, cache, visiting)
                    when (funcName) {
                        "SUM" -> numbers.sum()
                        "AVERAGE", "AVG" -> if (numbers.isEmpty()) 0.0 else numbers.sum() / numbers.size
                        "MIN" -> numbers.minOrNull() ?: 0.0
                        "MAX" -> numbers.maxOrNull() ?: 0.0
                        "COUNT" -> numbers.size.toDouble()
                        "ABS" -> kotlin.math.abs(numbers.firstOrNull() ?: 0.0)
                        "INT" -> kotlin.math.floor(numbers.firstOrNull() ?: 0.0)
                        "ROUND" -> {
                            val v = numbers.getOrElse(0) { 0.0 }
                            val digits = numbers.getOrElse(1) { 0.0 }.toInt().coerceIn(-6, 8)
                            val factor = Math.pow(10.0, digits.toDouble())
                            kotlin.math.round(v * factor) / factor
                        }
                        else -> 0.0
                    }
                }
                "IF", "IFERROR" -> {
                    val v = evalExpression(token, currentSheetIdx, sheets, sheetLookup, cache, visiting)
                    (v as? EvalVal.Num)?.v ?: parseNumeric(evalToString(v)) ?: 0.0
                }
                else -> throw UnsupportedFormulaException("Unknown function: $funcName")
            }
        }

        val target = parseSheetAndCellAddress(token, currentSheetIdx, sheetLookup)
        if (target != null) {
            val (targetSheetIdx, addr) = target
            val cell = evaluateCellInWorkbook(
                key = SheetCellKey(targetSheetIdx, addr.first, addr.second),
                sheets = sheets,
                sheetLookup = sheetLookup,
                cache = cache,
                visiting = visiting
            )
            if (cell.hasError) {
                if (cell.evaluatedValue == "#CYCLE!") throw CycleException()
                throw IllegalStateException("Ref error")
            }
            return parseNumeric(cell.evaluatedValue) ?: 0.0
        }

        return token.toDoubleOrNull() ?: throw IllegalArgumentException("Bad token: $token")
    }

    private fun currentExcelSerial(includeTime: Boolean): Double {
        val cal = java.util.Calendar.getInstance()
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val hour = if (includeTime) cal.get(java.util.Calendar.HOUR_OF_DAY) else 0
        val minute = if (includeTime) cal.get(java.util.Calendar.MINUTE) else 0
        val second = if (includeTime) cal.get(java.util.Calendar.SECOND) else 0
        return ymdHmsToExcelSerial(year, month, day, hour, minute, second)
    }

    private fun parseRange(
        trimmed: String,
        currentSheetIdx: Int,
        sheetLookup: Map<String, Int>
    ): Pair<Int, Pair<Pair<Int, Int>, Pair<Int, Int>>>? {
        if (!trimmed.contains(":")) return null
        val colonIdx = findColonOutsideQuotes(trimmed)
        if (colonIdx <= 0) return null
        val leftPart = trimmed.substring(0, colonIdx).trim()
        val rightPart = trimmed.substring(colonIdx + 1).trim()
        val start = parseSheetAndCellAddress(leftPart, currentSheetIdx, sheetLookup) ?: return null
        val end = if (findBangOutsideQuotes(rightPart) >= 0) {
            parseSheetAndCellAddress(rightPart, currentSheetIdx, sheetLookup) ?: return null
        } else {
            val endAddr = parseCellAddress(rightPart) ?: return null
            start.first to endAddr
        }
        return start.first to (start.second to end.second)
    }

    private fun tryExpandRangeStrings(
        trimmed: String,
        currentSheetIdx: Int,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): List<String>? {
        val parsed = parseRange(trimmed, currentSheetIdx, sheetLookup) ?: return null
        val (sheetIdx, coords) = parsed
        val (start, end) = coords
        val rMin = minOf(start.first, end.first)
        val rMax = maxOf(start.first, end.first)
        val cMin = minOf(start.second, end.second)
        val cMax = maxOf(start.second, end.second)
        val out = ArrayList<String>()
        for (r in rMin..rMax) {
            for (c in cMin..cMax) {
                val cell = evaluateCellInWorkbook(SheetCellKey(sheetIdx, r, c), sheets, sheetLookup, cache, visiting)
                out.add(cell.evaluatedValue)
            }
        }
        return out
    }

    private fun countNonEmptyArgs(
        argStr: String,
        currentSheetIdx: Int,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): Int {
        var count = 0
        for (part in splitTopLevelArgs(argStr)) {
            val trimmed = part.trim()
            val rangeStrings = tryExpandRangeStrings(trimmed, currentSheetIdx, sheets, sheetLookup, cache, visiting)
            if (rangeStrings != null) {
                count += rangeStrings.count { it.isNotEmpty() }
            } else {
                val target = parseSheetAndCellAddress(trimmed, currentSheetIdx, sheetLookup)
                if (target != null) {
                    val cell = evaluateCellInWorkbook(
                        SheetCellKey(target.first, target.second.first, target.second.second),
                        sheets, sheetLookup, cache, visiting
                    )
                    if (cell.evaluatedValue.isNotEmpty()) count++
                } else if (trimmed.isNotEmpty()) {
                    count++
                }
            }
        }
        return count
    }

    private fun expandFunctionArgs(
        argStr: String,
        currentSheetIdx: Int,
        sheets: List<ExcelSheet>,
        sheetLookup: Map<String, Int>,
        cache: MutableMap<SheetCellKey, ExcelCell>,
        visiting: MutableSet<SheetCellKey>
    ): List<Double> {
        val results = mutableListOf<Double>()
        for (part in splitTopLevelArgs(argStr)) {
            val trimmed = part.trim()
            val range = parseRange(trimmed, currentSheetIdx, sheetLookup)
            if (range != null) {
                val (sheetIdx, coords) = range
                val (start, end) = coords
                val rMin = minOf(start.first, end.first)
                val rMax = maxOf(start.first, end.first)
                val cMin = minOf(start.second, end.second)
                val cMax = maxOf(start.second, end.second)
                for (r in rMin..rMax) {
                    for (c in cMin..cMax) {
                        val cell = evaluateCellInWorkbook(
                            SheetCellKey(sheetIdx, r, c),
                            sheets, sheetLookup, cache, visiting
                        )
                        parseNumeric(cell.evaluatedValue)?.let { results.add(it) }
                    }
                }
            } else {
                val target = parseSheetAndCellAddress(trimmed, currentSheetIdx, sheetLookup)
                if (target != null) {
                    val cell = evaluateCellInWorkbook(
                        SheetCellKey(target.first, target.second.first, target.second.second),
                        sheets, sheetLookup, cache, visiting
                    )
                    parseNumeric(cell.evaluatedValue)?.let { results.add(it) }
                } else {
                    val v = (evalExpression(trimmed, currentSheetIdx, sheets, sheetLookup, cache, visiting) as? EvalVal.Num)?.v
                    if (v != null) results.add(v)
                }
            }
        }
        return results
    }

    private fun splitTopLevelArgs(input: String): List<String> {
        val result = mutableListOf<String>()
        var depth = 0
        var inDouble = false
        var inSingle = false
        var start = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch == '\'' && !inDouble -> inSingle = !inSingle
                !inDouble && !inSingle && ch == '(' -> depth++
                !inDouble && !inSingle && ch == ')' -> depth--
                !inDouble && !inSingle && depth == 0 && (ch == ',' || ch == ';') -> {
                    result.add(input.substring(start, i))
                    start = i + 1
                }
            }
            i++
        }
        result.add(input.substring(start))
        return result
    }

    private fun splitTopLevelByChar(input: String, sep: Char): List<String> {
        val result = mutableListOf<String>()
        var depth = 0
        var inDouble = false
        var inSingle = false
        var start = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch == '\'' && !inDouble -> inSingle = !inSingle
                !inDouble && !inSingle && ch == '(' -> depth++
                !inDouble && !inSingle && ch == ')' -> depth--
                !inDouble && !inSingle && depth == 0 && ch == sep -> {
                    result.add(input.substring(start, i))
                    start = i + 1
                }
            }
            i++
        }
        result.add(input.substring(start))
        return result
    }

    private fun findMatchingParen(s: String, openIdx: Int): Int {
        if (openIdx !in s.indices || s[openIdx] != '(') return -1
        var depth = 0
        var inDouble = false
        var inSingle = false
        var i = openIdx
        while (i < s.length) {
            val ch = s[i]
            when {
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch == '\'' && !inDouble -> inSingle = !inSingle
                !inDouble && !inSingle && ch == '(' -> depth++
                !inDouble && !inSingle && ch == ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findClosingQuote(s: String, openIdx: Int): Int {
        var i = openIdx + 1
        while (i < s.length) {
            if (s[i] == '"') {
                if (i + 1 < s.length && s[i + 1] == '"') {
                    i += 2
                    continue
                }
                return i
            }
            i++
        }
        return -1
    }

    private fun findColonOutsideQuotes(s: String): Int {
        var inSingle = false
        for (i in s.indices) {
            val ch = s[i]
            if (ch == '\'') inSingle = !inSingle
            else if (!inSingle && ch == ':') return i
        }
        return -1
    }

    private fun findOperatorOutsideQuotesAndParens(s: String, op: String): Int {
        var depth = 0
        var inDouble = false
        var inSingle = false
        var i = 0
        while (i <= s.length - op.length) {
            val ch = s[i]
            when {
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch == '\'' && !inDouble -> inSingle = !inSingle
                !inDouble && !inSingle && ch == '(' -> depth++
                !inDouble && !inSingle && ch == ')' -> depth--
                !inDouble && !inSingle && depth == 0 && s.regionMatches(i, op, 0, op.length) -> return i
            }
            i++
        }
        return -1
    }

    private fun parseNumeric(raw: String): Double? {
        val cleaned = raw.trim()
            .replace("₫", "")
            .replace("$", "")
            .replace("€", "")
            .replace("¥", "")
            .replace("VND", "", ignoreCase = true)
            .replace("%", "")
            .replace(" ", "")
            .replace(",", "")
        if (cleaned.isEmpty()) return null
        val d = cleaned.toDoubleOrNull() ?: return null
        return if (raw.trim().endsWith("%")) d / 100.0 else d
    }

    private fun evalToString(v: EvalVal): String = when (v) {
        is EvalVal.Num -> formatPlainNumber(v.v)
        is EvalVal.Str -> v.v
    }

    fun formatDisplayValue(
        raw: String,
        formatType: CellFormatType,
        numberFormatCode: String? = null
    ): String {
        if (raw.isEmpty()) return ""
        val num = raw.toDoubleOrNull()
        if (num != null) {
            return formatNumber(num, formatType, numberFormatCode)
        }
        // If user entered a date/time string & picked a date/time format, convert to target format
        if (formatType.isDateOrTime()) {
            parseDateOrTimeToExcelSerial(raw)?.let { serial ->
                return formatNumber(serial, formatType, numberFormatCode)
            }
        }
        return raw
    }

    fun CellFormatType.isDateOrTime(): Boolean = when (this) {
        CellFormatType.DATE_DMY,
        CellFormatType.DATE_MDY,
        CellFormatType.DATE_YMD,
        CellFormatType.DATETIME_DMY,
        CellFormatType.TIME_HM,
        CellFormatType.TIME_HMS -> true
        else -> false
    }

    private fun formatEvalResult(
        v: EvalVal,
        formatType: CellFormatType,
        numberFormatCode: String? = null
    ): String = when (v) {
        is EvalVal.Str -> v.v
        is EvalVal.Num -> formatNumber(v.v, formatType, numberFormatCode)
    }

    private fun cleanExcelDatePattern(raw: String): String = raw
        .lowercase(Locale.US)
        .replace(Regex("""\[[^\]]*]"""), "")
        .replace("\\", "")
        .replace("\"", "")
        .substringBefore(';')
        .trim()

    private fun isDatePattern(cleanLower: String): Boolean {
        if (cleanLower.isEmpty() || cleanLower.contains("#")) return false
        return cleanLower.contains("yy") || cleanLower.contains("dd") ||
            (cleanLower.contains("mm") && (cleanLower.contains("/") || cleanLower.contains("-") || cleanLower.contains(".")))
    }

    private fun isTimePattern(cleanLower: String): Boolean {
        if (cleanLower.isEmpty() || cleanLower.contains("#")) return false
        return cleanLower.contains("hh") || cleanLower.contains("h:") || cleanLower.contains(":mm") || cleanLower.contains(":ss")
    }

    private fun formatNumber(
        num: Double,
        formatType: CellFormatType,
        numberFormatCode: String? = null
    ): String {
        if (num.isNaN() || num.isInfinite()) return "#NUM!"
        val symbols = DecimalFormatSymbols(Locale.US)
        if (formatType != CellFormatType.GENERAL) {
            if (formatType.isDateOrTime() && !numberFormatCode.isNullOrBlank()) {
                val cleanedCustom = cleanExcelDatePattern(numberFormatCode)
                if ((isDatePattern(cleanedCustom) || isTimePattern(cleanedCustom)) &&
                    num >= 0.0 && num < 100000.0
                ) {
                    return formatExcelSerialDateTime(num, cleanedCustom)
                }
            }
            return when (formatType) {
                CellFormatType.NUMBER -> DecimalFormat("#,##0.##", symbols).format(num)
                CellFormatType.CURRENCY_VND -> "${DecimalFormat("#,##0", symbols).format(num)} ₫"
                CellFormatType.CURRENCY_USD -> "$${DecimalFormat("#,##0.00", symbols).format(num)}"
                CellFormatType.CURRENCY_EUR -> "€${DecimalFormat("#,##0.00", symbols).format(num)}"
                CellFormatType.CURRENCY_JPY -> "¥${DecimalFormat("#,##0", symbols).format(num)}"
                CellFormatType.PERCENT -> "${DecimalFormat("0.##", symbols).format(num * 100.0)}%"
                CellFormatType.DATE_DMY -> formatExcelSerialDateTime(num, "dd/mm/yyyy")
                CellFormatType.DATE_MDY -> formatExcelSerialDateTime(num, "mm/dd/yyyy")
                CellFormatType.DATE_YMD -> formatExcelSerialDateTime(num, "yyyy-mm-dd")
                CellFormatType.DATETIME_DMY -> formatExcelSerialDateTime(num, "dd/mm/yyyy hh:mm")
                CellFormatType.TIME_HM -> formatExcelSerialDateTime(num, "hh:mm")
                CellFormatType.TIME_HMS -> formatExcelSerialDateTime(num, "hh:mm:ss")
                CellFormatType.GENERAL -> formatPlainNumber(num)
            }
        }
        val code = numberFormatCode?.trim().orEmpty()
        if (code.isNotEmpty() && !code.equals("General", true)) {
            val cleanLower = cleanExcelDatePattern(code)
            if ((isDatePattern(cleanLower) || isTimePattern(cleanLower)) && num >= 0.0 && num < 100000.0) {
                return formatExcelSerialDateTime(num, cleanLower)
            }
            val noBrackets = code.replace(Regex("""\[[^\]]*]"""), "")
            val lower = noBrackets.lowercase(Locale.US)
            if (noBrackets.contains("%")) {
                val decimals = noBrackets.substringAfter('.', "").takeWhile { it == '0' || it == '#' }.length
                val pattern = if (decimals > 0) "0.${"0".repeat(decimals.coerceAtMost(4))}" else "0"
                return "${DecimalFormat(pattern, symbols).format(num * 100.0)}%"
            }
            if (noBrackets.contains("₫") || lower.contains("vnd")) {
                return "${DecimalFormat("#,##0", symbols).format(num)} ₫"
            }
            if (noBrackets.contains("$")) {
                val decimals = noBrackets.substringAfter('.', "").takeWhile { it == '0' }.length
                val pattern = if (decimals > 0) "#,##0.${"0".repeat(decimals.coerceAtMost(4))}" else "#,##0"
                return "$${DecimalFormat(pattern, symbols).format(num)}"
            }
            if (noBrackets.contains("€") || lower.contains("eur")) {
                val decimals = noBrackets.substringAfter('.', "").takeWhile { it == '0' }.length
                val pattern = if (decimals > 0) "#,##0.${"0".repeat(decimals.coerceAtMost(4))}" else "#,##0"
                return "€${DecimalFormat(pattern, symbols).format(num)}"
            }
            if (noBrackets.contains("¥") || lower.contains("jpy")) {
                return "¥${DecimalFormat("#,##0", symbols).format(num)}"
            }
            val primarySection = code.split(";").firstOrNull().orEmpty()
            val cleaned = primarySection
                .replace(Regex("""\[[^\]]*]"""), "")
                .replace(Regex(""""[^"]*""""), "")
                .replace(Regex("""_."""), "")
                .replace(Regex("""\*."""), "")
                .replace("\\", "")
                .trim()
            // Zero-padded integer IDs such as account numbers "0000000000"
            if (cleaned.length >= 2 && cleaned.all { it == '0' }) {
                return DecimalFormat(cleaned, symbols).format(num)
            }
            val hasGrouping = cleaned.contains(",")
            val decPart = cleaned.substringAfter('.', "")
            val decZeros = decPart.takeWhile { it == '0' }.length
            val decHashes = decPart.takeWhile { it == '0' || it == '#' }.length
            if (hasGrouping || decZeros > 0 || decHashes > 0) {
                val frac = when {
                    decZeros > 0 -> ".${"0".repeat(decZeros.coerceAtMost(4))}"
                    decHashes > 0 -> ".${"#".repeat(decHashes.coerceAtMost(4))}"
                    else -> ""
                }
                val prefix = if (hasGrouping) "#,##0" else "0"
                return DecimalFormat("$prefix$frac", symbols).format(num)
            }
        }
        return formatPlainNumber(num)
    }

    private val shortMonths = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    private fun formatExcelSerialDateTime(serial: Double, rawPattern: String): String {
        val lowerPattern = cleanExcelDatePattern(rawPattern)
        val wholeDays = kotlin.math.floor(serial).toLong()
        val fracDay = (serial - wholeDays).coerceIn(0.0, 0.999999)
        val totalSeconds = kotlin.math.round(fracDay * 86400.0).toInt().coerceIn(0, 86399)
        val hour = totalSeconds / 3600
        val minute = (totalSeconds % 3600) / 60
        val second = totalSeconds % 60

        val timeOnly = !isDatePattern(lowerPattern)
        if (timeOnly) {
            return if (lowerPattern.contains("ss")) {
                "%02d:%02d:%02d".format(hour, minute, second)
            } else {
                "%02d:%02d".format(hour, minute)
            }
        }

        // Excel serial day 1 = 1900-01-01 with 1900 leap year bug (day 60 = Feb 29, 1900)
        val adjustedDays = if (wholeDays > 60) wholeDays - 2 else wholeDays - 1
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"), Locale.US).apply {
            clear()
            set(1900, java.util.Calendar.JANUARY, 1)
            add(java.util.Calendar.DAY_OF_YEAR, adjustedDays.toInt())
        }
        val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val year = cal.get(java.util.Calendar.YEAR)
        val datePart = lowerPattern.substringBefore(' ').trim()
        val sep = when {
            datePart.contains('.') -> "."
            datePart.contains('-') -> "-"
            else -> "/"
        }
        val useShortYear = datePart.contains("yy") && !datePart.contains("yyyy")
        val yearStr = if (useShortYear) "%02d".format(year % 100) else "%04d".format(year)
        val useMonthName = datePart.contains("mmm")
        val monthStr = if (useMonthName) shortMonths.getOrElse(month - 1) { "%02d".format(month) } else "%02d".format(month)

        val dateStr = when {
            datePart.startsWith("yyyy") || datePart.startsWith("yy") ->
                "$yearStr$sep$monthStr$sep%02d".format(day)
            datePart.startsWith("m/") || datePart.startsWith("mm/") ||
                datePart.startsWith("m-") || datePart.startsWith("mm-") ||
                datePart.startsWith("m.") || datePart.startsWith("mm.") ->
                "$monthStr$sep%02d$sep$yearStr".format(day)
            else ->
                "%02d$sep$monthStr$sep$yearStr".format(day)
        }
        val includesTime = isTimePattern(lowerPattern)
        return if (includesTime) {
            val timeStr = if (lowerPattern.contains("ss")) {
                "%02d:%02d:%02d".format(hour, minute, second)
            } else {
                "%02d:%02d".format(hour, minute)
            }
            "$dateStr $timeStr"
        } else {
            dateStr
        }
    }

    fun parseDateOrTimeToExcelSerial(raw: String): Double? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        // Time only: HH:mm or HH:mm:ss
        Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").matchEntire(text)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: return null
            val sec = m.groupValues[3].toIntOrNull() ?: 0
            if (h in 0..23 && min in 0..59 && sec in 0..59) {
                return (h * 3600 + min * 60 + sec) / 86400.0
            }
        }

        // yyyy-MM-dd or yyyy/MM/dd or yyyy.MM.dd [HH:mm[:ss]]
        Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?$""").matchEntire(text)?.let { m ->
            val y = m.groupValues[1].toInt()
            val mon = m.groupValues[2].toInt()
            val d = m.groupValues[3].toInt()
            val h = m.groupValues[4].toIntOrNull() ?: 0
            val min = m.groupValues[5].toIntOrNull() ?: 0
            val sec = m.groupValues[6].toIntOrNull() ?: 0
            if (mon in 1..12 && d in 1..31) {
                return ymdHmsToExcelSerial(y, mon, d, h, min, sec)
            }
        }

        // dd/MM/yyyy, dd-MM-yyyy, or dd.MM.yyyy [HH:mm[:ss]]
        Regex("""^(\d{1,2})[/.-](\d{1,2})[/.-](\d{4})(?:\s+(\d{1,2}):(\d{2})(?::(\d{2}))?)?$""").matchEntire(text)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            val y = m.groupValues[3].toInt()
            val h = m.groupValues[4].toIntOrNull() ?: 0
            val min = m.groupValues[5].toIntOrNull() ?: 0
            val sec = m.groupValues[6].toIntOrNull() ?: 0
            val day = if (b > 12) b else a
            val mon = if (b > 12) a else b
            if (mon in 1..12 && day in 1..31) {
                return ymdHmsToExcelSerial(y, mon, day, h, min, sec)
            }
        }
        return null
    }

    private fun ymdHmsToExcelSerial(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Double {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val epoch = java.util.Calendar.getInstance(utc, Locale.US).apply {
            clear()
            set(1900, java.util.Calendar.JANUARY, 1)
        }
        val target = java.util.Calendar.getInstance(utc, Locale.US).apply {
            clear()
            set(year, month - 1, day)
        }
        val diffDays = ((target.timeInMillis - epoch.timeInMillis) / 86_400_000L).toInt()
        val excelWholeDay = if (diffDays >= 59) diffDays + 2 else diffDays + 1
        val frac = (hour * 3600 + minute * 60 + second) / 86400.0
        return excelWholeDay + frac
    }

    private fun formatPlainNumber(num: Double): String {
        return if (abs(num - num.toLong()) < 1e-9 && abs(num) < 1e15) {
            num.toLong().toString()
        } else {
            DecimalFormat("0.####", DecimalFormatSymbols(Locale.US)).format(num)
        }
    }

    private class ExprParser(
        private val input: String,
        private val resolver: (String) -> Double
    ) {
        private var pos = 0

        fun parse(): EvalVal {
            val v = parseAddSub()
            skipSpaces()
            if (pos < input.length) {
                throw IllegalArgumentException("Unexpected char at $pos")
            }
            return EvalVal.Num(v)
        }

        private fun parseAddSub(): Double {
            var x = parseMulDiv()
            while (true) {
                skipSpaces()
                when {
                    match('+') -> x += parseMulDiv()
                    match('-') -> x -= parseMulDiv()
                    else -> return x
                }
            }
        }

        private fun parseMulDiv(): Double {
            var x = parseFactor()
            while (true) {
                skipSpaces()
                when {
                    match('*') -> x *= parseFactor()
                    match('/') -> {
                        val denom = parseFactor()
                        if (abs(denom) < 1e-12) throw ArithmeticException("Divide by zero")
                        x /= denom
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            skipSpaces()
            if (match('+')) return parseFactor()
            if (match('-')) return -parseFactor()
            if (match('(')) {
                val v = parseAddSub()
                skipSpaces()
                if (!match(')')) throw IllegalArgumentException("Missing )")
                return v
            }
            val start = pos
            if (pos < input.length && input[pos] == '\'') {
                // Consume quoted sheet name 'Sheet Name'!$A$1
                pos++
                while (pos < input.length) {
                    if (input[pos] == '\'') {
                        if (pos + 1 < input.length && input[pos + 1] == '\'') {
                            pos += 2
                            continue
                        }
                        pos++
                        break
                    }
                    pos++
                }
                if (pos < input.length && input[pos] == '!') {
                    pos++
                    while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '$')) {
                        pos++
                    }
                }
            } else {
                while (pos < input.length) {
                    val ch = input[pos]
                    if (ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '$' || ch == '!') {
                        pos++
                    } else if (ch == '(') {
                        // Function call: consume balanced parens
                        var depth = 0
                        var inDouble = false
                        var inSingle = false
                        while (pos < input.length) {
                            val c = input[pos++]
                            if (c == '"' && !inSingle) inDouble = !inDouble
                            else if (c == '\'' && !inDouble) inSingle = !inSingle
                            else if (!inDouble && !inSingle && c == '(') depth++
                            else if (!inDouble && !inSingle && c == ')') {
                                depth--
                                if (depth == 0) break
                            }
                        }
                        break
                    } else {
                        break
                    }
                }
            }
            val token = input.substring(start, pos).trim()
            if (token.isEmpty()) throw IllegalArgumentException("Empty token")
            return resolver(token)
        }

        private fun skipSpaces() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun match(ch: Char): Boolean {
            if (pos < input.length && input[pos] == ch) {
                pos++
                return true
            }
            return false
        }
    }
}
