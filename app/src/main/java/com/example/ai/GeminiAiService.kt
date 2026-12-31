package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeout

private const val TAG = "GeminiAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class GeminiDocumentTask(val label: String) {
    TRANSLATE("Dịch thông minh (Gemini AI)"),
    SUMMARIZE("Tóm tắt tài liệu (Gemini AI)"),
    POLISH("Chuẩn hóa văn phong (Gemini AI)"),
    EXPLAIN("Giải thích / Phân tích (Gemini AI)")
}

object GeminiAiService {

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content { text(systemInstructionText) }
    )

    private val officeSystemPrompt =
        "Bạn là trợ lý tài liệu văn phòng chuyên nghiệp trong ứng dụng Office HD. " +
            "Hãy trả lời chính xác, rõ ràng, giữ nguyên cấu trúc đoạn văn và số liệu khi dịch hoặc biên tập. " +
            "Không thêm lời chào hay giải thích thừa trừ khi được yêu cầu phân tích."

    private val primaryModel by lazy {
        createModel(
            modelName = PRIMARY_MODEL,
            level = ThinkingLevel.LOW,
            systemInstructionText = officeSystemPrompt
        )
    }

    private val fallbackModel by lazy {
        createModel(
            modelName = FALLBACK_MODEL,
            level = ThinkingLevel.MINIMAL,
            systemInstructionText = officeSystemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    fun translateTextStream(
        sourceText: String,
        target: TargetLanguage
    ): Flow<AiTaskState> {
        val trimmed = sourceText.trim()
        if (trimmed.isEmpty()) {
            return flow { emit(AiTaskState.Error("Không có nội dung để dịch.")) }
        }
        val targetLangName = if (target == TargetLanguage.VIETNAMESE) "Tiếng Việt" else "English"
        val prompt = content {
            text(
                "Dịch đoạn văn bản sau sang $targetLangName một cách tự nhiên, chuẩn xác về thuật ngữ văn phòng và giữ nguyên xuống dòng:\n\n$trimmed"
            )
        }
        return streamContent(prompt)
    }

    fun runDocumentTaskStream(
        task: GeminiDocumentTask,
        text: String,
        target: TargetLanguage = TargetLanguage.VIETNAMESE
    ): Flow<AiTaskState> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return flow { emit(AiTaskState.Error("Tài liệu chưa có nội dung để xử lý.")) }
        }
        return when (task) {
            GeminiDocumentTask.TRANSLATE -> translateTextStream(trimmed, target)
            GeminiDocumentTask.SUMMARIZE -> streamContent(
                content {
                    text(
                        "Hãy tóm tắt ngắn gọn, rõ ràng các ý chính và hành động quan trọng (nếu có) từ nội dung tài liệu sau bằng tiếng Việt:\n\n$trimmed"
                    )
                }
            )
            GeminiDocumentTask.POLISH -> streamContent(
                content {
                    text(
                        "Hãy sửa lỗi chính tả, ngữ pháp và chuẩn hóa văn phong chuyên nghiệp cho văn bản sau (giữ nguyên ngôn ngữ gốc và cấu trúc đoạn):\n\n$trimmed"
                    )
                }
            )
            GeminiDocumentTask.EXPLAIN -> streamContent(
                content {
                    text(
                        "Hãy giải thích ngắn gọn ý nghĩa, thuật ngữ và các điểm cần lưu ý trong đoạn nội dung sau bằng tiếng Việt:\n\n$trimmed"
                    )
                }
            )
        }
    }

    fun analyzeBitmapStream(
        bitmap: Bitmap,
        task: GeminiDocumentTask,
        target: TargetLanguage = TargetLanguage.VIETNAMESE
    ): Flow<AiTaskState> {
        val scaled = scaleBitmapForUpload(bitmap, maxDim = 1600)
        val targetLangName = if (target == TargetLanguage.VIETNAMESE) "Tiếng Việt" else "English"
        val instruction = when (task) {
            GeminiDocumentTask.TRANSLATE ->
                "Đọc toàn bộ văn bản trong trang/vùng tài liệu này và dịch sang $targetLangName, giữ nguyên bố cục đoạn và bảng biểu nếu có."
            GeminiDocumentTask.SUMMARIZE ->
                "Đọc trang/vùng tài liệu trong ảnh và tóm tắt các ý chính, số liệu quan trọng bằng tiếng Việt."
            GeminiDocumentTask.POLISH ->
                "Trích xuất chính xác toàn bộ văn bản trong ảnh và chuẩn hóa lại định dạng đoạn văn rõ ràng."
            GeminiDocumentTask.EXPLAIN ->
                "Phân tích và giải thích nội dung, biểu đồ hoặc bảng số liệu trong ảnh bằng tiếng Việt."
        }
        val prompt = content {
            image(scaled)
            text(instruction)
        }
        return streamContent(prompt, bitmapToRecycle = if (scaled !== bitmap) scaled else null)
    }

    private fun streamContent(
        prompt: Content,
        bitmapToRecycle: Bitmap? = null
    ): Flow<AiTaskState> = flow {
        emit(AiTaskState.Loading)
        try {
            val fullText = runWithFallback { model ->
                val accumulated = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        emit(AiTaskState.Streaming(accumulated.toString()))
                    }
                }
                accumulated.toString()
            }
            if (fullText.isNotBlank()) {
                emit(AiTaskState.Success(fullText))
            } else {
                emit(AiTaskState.Error("Gemini không trả về nội dung nào."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini streaming timed out after fallback attempt", e)
            emit(AiTaskState.Error("Yêu cầu Gemini quá thời gian chờ. Vui lòng kiểm tra mạng và thử lại."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini AI generation failed", e)
            emit(
                AiTaskState.Error(
                    e.localizedMessage ?: "Không thể kết nối Gemini AI. Vui lòng thử lại."
                )
            )
        } finally {
            if (bitmapToRecycle != null && !bitmapToRecycle.isRecycled) {
                bitmapToRecycle.recycle()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun scaleBitmapForUpload(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val scale = maxDim.toFloat() / maxOf(w, h).coerceAtLeast(1)
        val nw = (w * scale).toInt().coerceAtLeast(1)
        val nh = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }
}
