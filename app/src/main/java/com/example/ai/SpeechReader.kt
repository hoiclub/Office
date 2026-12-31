package com.example.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class SpeechReader(context: Context) {
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var pendingText: String? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            isReady = status == TextToSpeech.SUCCESS
            if (isReady) {
                pendingText?.let { text ->
                    pendingText = null
                    speak(text)
                }
            }
        }
    }

    fun speak(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (!isReady) {
            pendingText = trimmed
            return
        }
        val engine = tts ?: return
        val hasVietnameseChars = trimmed.any {
            it in "ăâđêôơưĂÂĐÊÔƠƯáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ"
        }
        val locale = if (hasVietnameseChars) Locale.forLanguageTag("vi-VN") else Locale.US
        engine.language = locale
        engine.speak(trimmed, TextToSpeech.QUEUE_FLUSH, null, "office_tts_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
