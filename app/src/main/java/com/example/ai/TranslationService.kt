package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

enum class TargetLanguage(val code: String, val label: String, val mlKitCode: String) {
    VIETNAMESE("vi", "Tiếng Việt", TranslateLanguage.VIETNAMESE),
    ENGLISH("en", "English", TranslateLanguage.ENGLISH)
}

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data object Loading : AiTaskState
    data class Streaming(val text: String) : AiTaskState
    data class Success(val text: String) : AiTaskState
    data class Error(val message: String) : AiTaskState
}

object TranslationService {

    private const val VIET_CHARS =
        "ăâđêôơưĂÂĐÊÔƠƯáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ"

    private val VIET_STOPWORDS = setOf(
        "của", "và", "là", "trong", "không", "được", "các", "cho", "với",
        "này", "tôi", "bạn", "tài", "liệu", "trang", "bảng", "hàng", "cột",
        "công", "việc", "kế", "hoạch", "tháng", "năm", "ngày", "người"
    )

    private val enToViTranslator: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.VIETNAMESE)
                .build()
        )
    }

    private val viToEnTranslator: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.VIETNAMESE)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()
        )
    }

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun detectSourceLanguage(text: String): TargetLanguage {
        if (text.any { it in VIET_CHARS }) return TargetLanguage.VIETNAMESE
        val words = text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        val vietHits = words.count { it in VIET_STOPWORDS }
        return if (vietHits >= 2) TargetLanguage.VIETNAMESE else TargetLanguage.ENGLISH
    }

    fun suggestedTargetFor(text: String): TargetLanguage =
        if (detectSourceLanguage(text) == TargetLanguage.VIETNAMESE) TargetLanguage.ENGLISH
        else TargetLanguage.VIETNAMESE

    suspend fun areOfflineModelsDownloaded(): Boolean = runCatching {
        val manager = RemoteModelManager.getInstance()
        val enReady = manager.isModelDownloaded(TranslateRemoteModel.Builder(TranslateLanguage.ENGLISH).build()).await()
        val viReady = manager.isModelDownloaded(TranslateRemoteModel.Builder(TranslateLanguage.VIETNAMESE).build()).await()
        enReady && viReady
    }.getOrDefault(false)

    private suspend fun ensureTranslatorReady(translator: Translator): Boolean {
        if (areOfflineModelsDownloaded()) return true
        return withTimeoutOrNull(12_000L) {
            runCatching {
                val conditions = DownloadConditions.Builder().build()
                translator.downloadModelIfNeeded(conditions).await()
                true
            }.getOrDefault(false)
        } ?: false
    }

    fun translateTextStream(
        sourceText: String,
        target: TargetLanguage
    ): Flow<AiTaskState> = flow {
        val trimmed = sourceText.trim()
        if (trimmed.isEmpty()) {
            emit(AiTaskState.Error("Không có nội dung để dịch."))
            return@flow
        }
        emit(AiTaskState.Loading)

        val sourceLang = detectSourceLanguage(trimmed)
        if (sourceLang == target) {
            emit(AiTaskState.Success(trimmed))
            return@flow
        }

        val translator = if (sourceLang == TargetLanguage.ENGLISH) enToViTranslator else viToEnTranslator
        val mlKitReady = ensureTranslatorReady(translator)

        val lines = trimmed.lines()
        val output = StringBuilder()

        if (mlKitReady) {
            for (i in lines.indices) {
                coroutineContext.ensureActive()
                val line = lines[i]
                val translatedLine = if (line.isBlank()) {
                    ""
                } else {
                    runCatching { translator.translate(line).await() }
                        .getOrElse { OfflineEnViFallbackTranslator.translate(line, sourceLang, target) }
                }
                if (i > 0) output.append('\n')
                output.append(translatedLine)
                if (i % 4 == 3 || i == lines.lastIndex) {
                    emit(AiTaskState.Streaming(output.toString()))
                }
            }
            emit(AiTaskState.Success(output.toString()))
        } else {
            val fallback = OfflineEnViFallbackTranslator.translate(trimmed, sourceLang, target)
            emit(
                AiTaskState.Success(
                    "[Chế độ dịch ngoại tuyến cơ bản — chạm 'Thử lại' khi có mạng 1 lần để tải gói Anh↔Việt đầy đủ]\n\n$fallback"
                )
            )
        }
    }.flowOn(Dispatchers.Default)

    fun translateImageRegionStream(
        bitmap: Bitmap,
        target: TargetLanguage
    ): Flow<AiTaskState> = flow {
        emit(AiTaskState.Loading)
        val extracted = extractTextFromBitmap(bitmap)
        if (extracted.isBlank()) {
            emit(AiTaskState.Error("Không nhận diện được chữ tiếng Anh/Việt trong vùng đã chọn."))
            return@flow
        }
        translateTextStream(extracted, target).collect { emit(it) }
    }

    fun extractTextFromImageStream(bitmap: Bitmap): Flow<AiTaskState> = flow {
        emit(AiTaskState.Loading)
        try {
            val extracted = extractTextFromBitmap(bitmap)
            if (extracted.isBlank()) {
                emit(AiTaskState.Error("Không tìm thấy văn bản rõ nét trong trang/vùng này."))
            } else {
                emit(AiTaskState.Success(extracted))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(AiTaskState.Error("Không thể trích xuất chữ ngoại tuyến: ${e.localizedMessage ?: "Lỗi OCR"}"))
        }
    }

    fun translatePdfFileStream(
        pdfFile: File,
        target: TargetLanguage,
        maxPages: Int = 20
    ): Flow<AiTaskState> = flow {
        if (!pdfFile.exists()) {
            emit(AiTaskState.Error("Không tìm thấy tệp PDF trên thiết bị."))
            return@flow
        }
        emit(AiTaskState.Loading)

        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        try {
            val total = renderer.pageCount.coerceAtMost(maxPages)
            if (total <= 0) {
                emit(AiTaskState.Error("Tệp PDF không có trang nào."))
                return@flow
            }
            val acc = StringBuilder()
            for (idx in 0 until total) {
                coroutineContext.ensureActive()
                val bmp = renderer.openPage(idx).use { page ->
                    val aspect = page.height.toFloat() / page.width.coerceAtLeast(1)
                    val w = 1240
                    val h = (w * aspect).roundToInt().coerceAtLeast(100)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                        eraseColor(AndroidColor.WHITE)
                        page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
                val pageText = try {
                    extractTextFromBitmap(bmp)
                } finally {
                    bmp.recycle()
                }
                if (pageText.isNotBlank()) {
                    var translatedPage = ""
                    translateTextStream(pageText, target).collect { st ->
                        if (st is AiTaskState.Success) translatedPage = st.text
                    }
                    if (acc.isNotEmpty()) acc.append("\n\n")
                    acc.append("--- Trang ${idx + 1} ---\n").append(translatedPage.ifBlank { pageText })
                    emit(AiTaskState.Streaming(acc.toString()))
                }
            }
            if (acc.isBlank()) {
                emit(AiTaskState.Error("Không nhận diện được chữ trong tài liệu PDF này."))
            } else {
                emit(AiTaskState.Success(acc.toString()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(AiTaskState.Error("Lỗi dịch PDF ngoại tuyến: ${e.localizedMessage ?: "Không xác định"}"))
        } finally {
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun extractTextFromBitmap(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val scaled = scaleBitmapIfNeeded(bitmap, maxDim = 1800)
        try {
            val inputImage = InputImage.fromBitmap(scaled, 0)
            val result = textRecognizer.process(inputImage).await()
            result.text.trim()
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val scale = maxDim.toFloat() / maxOf(w, h).coerceAtLeast(1)
        val nw = (w * scale).toInt().coerceAtLeast(1)
        val nh = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}

/**
 * Lightweight deterministic EN<->VI office/general glossary fallback used only when the device
 * is completely offline AND the ML Kit EN<->VI language pack (~30MB) has not been downloaded yet.
 */
internal object OfflineEnViFallbackTranslator {
    private val enToVi = mapOf(
        "document" to "tài liệu", "documents" to "các tài liệu", "file" to "tệp", "files" to "các tệp",
        "word" to "văn bản", "excel" to "bảng tính", "spreadsheet" to "bảng tính", "sheet" to "trang tính",
        "page" to "trang", "pages" to "các trang", "table" to "bảng", "row" to "hàng", "rows" to "các hàng",
        "column" to "cột", "columns" to "các cột", "cell" to "ô", "cells" to "các ô",
        "title" to "tiêu đề", "heading" to "tiêu đề mục", "paragraph" to "đoạn văn", "text" to "văn bản",
        "summary" to "tóm tắt", "report" to "báo cáo", "plan" to "kế hoạch", "work" to "công việc",
        "project" to "dự án", "meeting" to "cuộc họp", "agenda" to "chương trình họp", "notes" to "ghi chú",
        "budget" to "ngân sách", "cost" to "chi phí", "price" to "đơn giá", "amount" to "số tiền",
        "total" to "tổng cộng", "sum" to "tổng", "average" to "trung bình", "quantity" to "số lượng",
        "date" to "ngày", "time" to "thời gian", "month" to "tháng", "year" to "năm", "week" to "tuần",
        "name" to "tên", "status" to "trạng thái", "completed" to "hoàn thành", "pending" to "đang chờ",
        "in progress" to "đang thực hiện", "approved" to "đã duyệt", "draft" to "bản nháp",
        "contract" to "hợp đồng", "invoice" to "hóa đơn", "receipt" to "biên lai", "company" to "công ty",
        "department" to "phòng ban", "manager" to "quản lý", "employee" to "nhân viên", "client" to "khách hàng",
        "customer" to "khách hàng", "product" to "sản phẩm", "service" to "dịch vụ", "order" to "đơn hàng",
        "print" to "in", "export" to "xuất", "save" to "lưu", "delete" to "xóa", "edit" to "chỉnh sửa",
        "view" to "xem", "search" to "tìm kiếm", "translate" to "dịch", "copy" to "sao chép",
        "paste" to "dán", "share" to "chia sẻ", "offline" to "ngoại tuyến", "security" to "bảo mật",
        "the" to "", "a" to "một", "an" to "một", "and" to "và", "or" to "hoặc", "of" to "của",
        "in" to "trong", "on" to "trên", "for" to "cho", "to" to "đến", "with" to "với", "from" to "từ",
        "is" to "là", "are" to "là", "this" to "này", "that" to "đó", "hello" to "xin chào", "thank" to "cảm ơn"
    )

    private val viToEn: Map<String, String> by lazy {
        buildMap {
            enToVi.forEach { (en, vi) ->
                if (vi.isNotBlank() && !containsKey(vi)) put(vi, en)
            }
            put("kế hoạch công việc", "work plan")
            put("bảng tính ngân sách", "budget spreadsheet")
            put("tài liệu", "document")
            put("thành tiền", "amount")
            put("đơn giá", "unit price")
            put("số lượng", "quantity")
            put("tổng cộng", "total")
            put("hạng mục", "item")
            put("phụ trách", "assignee")
            put("trạng thái", "status")
            put("hoàn thành", "completed")
            put("đang thực hiện", "in progress")
            put("mục tiêu", "objective")
            put("nội dung", "content")
        }
    }

    fun translate(text: String, source: TargetLanguage, target: TargetLanguage): String {
        if (source == target) return text
        val dict = if (source == TargetLanguage.ENGLISH) enToVi else viToEn
        return text.lines().joinToString("\n") { line ->
            var working = line
            if (source == TargetLanguage.VIETNAMESE) {
                dict.entries.sortedByDescending { it.key.length }.forEach { (k, v) ->
                    if (k.contains(' ')) {
                        working = working.replace(Regex("(?i)\\b${Regex.escape(k)}\\b"), v)
                    }
                }
            }
            working.split(Regex("(\\s+)")).joinToString(" ") { token ->
                val clean = token.trim(',', '.', ';', ':', '!', '?', '(', ')', '"', '\'')
                val mapped = dict[clean.lowercase(Locale.ROOT)]
                if (mapped != null) {
                    if (mapped.isEmpty()) "" else token.replace(clean, mapped, ignoreCase = true)
                } else {
                    token
                }
            }.replace(Regex(" {2,}"), " ").trim()
        }
    }
}
