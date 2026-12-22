package com.example.data.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DeviceTtsEngine(
    private val context: Context,
    private val audioFileManager: AudioFileManager
) {
    private var tts: TextToSpeech? = null
    private var isReady = false

    private suspend fun ensureInitialized(): TextToSpeech = suspendCancellableCoroutine { cont ->
        val existing = tts
        if (existing != null && isReady) {
            cont.resume(existing)
            return@suspendCancellableCoroutine
        }
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS && instance != null) {
                tts = instance
                isReady = true
                if (cont.isActive) cont.resume(instance!!)
            } else {
                if (cont.isActive) {
                    cont.resumeWithException(
                        IllegalStateException("موتور صوتی داخلی دستگاه در دسترس نیست.")
                    )
                }
            }
        }
        cont.invokeOnCancellation {
            // Keep initialized engine alive for reuse
        }
    }

    suspend fun synthesizeChunkToPcm(
        chunkText: String,
        languageCode: String,
        speed: Float,
        pitch: Float
    ): Pair<ByteArray, Int> = withContext(Dispatchers.Main) {
        val engine = ensureInitialized()
        val targetLocale = when (languageCode) {
            "fa" -> Locale("fa", "IR")
            else -> Locale.US
        }
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (languageCode == "fa") {
                throw IllegalStateException(
                    "بسته زبان فارسی در تنظیمات Text-to-Speech دستگاه نصب نیست. لطفاً از موتور هوش مصنوعی Gemini استفاده کنید یا بسته فارسی Google Speech Services را نصب نمایید."
                )
            } else {
                engine.setLanguage(Locale.ENGLISH)
            }
        }

        engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

        val tempFile = File(context.cacheDir, "device_tts_${UUID.randomUUID()}.wav")
        val utteranceId = "utt_${UUID.randomUUID()}"

        try {
            suspendCancellableCoroutine<Unit> { cont ->
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        if (id == utteranceId && cont.isActive) {
                            cont.resume(Unit)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        if (id == utteranceId && cont.isActive) {
                            cont.resumeWithException(IllegalStateException("خطا در تولید صدا توسط موتور دستگاه."))
                        }
                    }

                    override fun onError(id: String?, errorCode: Int) {
                        if (id == utteranceId && cont.isActive) {
                            cont.resumeWithException(IllegalStateException("خطای موتور داخلی دستگاه (کد $errorCode)."))
                        }
                    }
                })
                val res = engine.synthesizeToFile(chunkText, null, tempFile, utteranceId)
                if (res != TextToSpeech.SUCCESS && cont.isActive) {
                    cont.resumeWithException(IllegalStateException("شروع تولید صدا در موتور دستگاه ناموفق بود."))
                }
                cont.invokeOnCancellation {
                    runCatching { engine.stop() }
                }
            }

            if (!tempFile.exists() || tempFile.length() <= 44L) {
                throw IllegalStateException("فایل صوتی تولیدشده توسط موتور دستگاه خالی است.")
            }
            val wavBytes = withContext(Dispatchers.IO) { tempFile.readBytes() }
            audioFileManager.extractWavBytesToPcm(wavBytes)
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
    }
}
