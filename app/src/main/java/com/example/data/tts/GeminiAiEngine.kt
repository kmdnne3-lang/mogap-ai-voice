package com.example.data.tts

import android.util.Log
import com.example.data.models.TonePreset
import com.example.data.models.VoicePreset
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "GeminiAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val TTS_TIMEOUT_MS = 45_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val SAMPLE_RATE_REGEX = Regex("rate=(\\d+)")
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

data class SynthesizedAudioBytes(
    val bytes: ByteArray,
    val mimeType: String,
    val sampleRateHz: Int = 24000,
    val isRawPcm16: Boolean = true
)

enum class DirectorMode {
    PERSIAN_PRONUNCIATION,
    EMOTIONAL,
    STORYTELLER,
    YOUTUBE_STYLE
}

class GeminiAiEngine(
    private val audioFileManager: AudioFileManager
) {
    private fun createDirectorModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
                maxOutputTokens = 4096
            }
        )

    private val primaryDirector by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW keeps latency low safely.
        createDirectorModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackDirector by lazy {
        createDirectorModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runDirectorWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryDirector) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary director timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary director transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackDirector) }
    }

    suspend fun refineScript(
        rawText: String,
        mode: DirectorMode,
        languageCode: String
    ): Result<String> {
        val isPersian = languageCode == "fa" || LanguageAndTextUtils.detectLanguage(rawText) == "fa"
        val prompt = when (mode) {
            DirectorMode.PERSIAN_PRONUNCIATION -> """
                You are a Persian & English broadcast voice director.
                Optimize the following text strictly for accurate, natural Text-to-Speech pronunciation.
                Keep the exact meaning and language (${if (isPersian) "Persian/Farsi" else "English"}).
                Fix spacing/ZWNJ (نیم‌فاصله), standardize Persian Yeh/Kaf, add subtle diacritics ONLY on ambiguous Persian words, and place natural punctuation pauses (، . …).
                Return ONLY the optimized spoken script with no explanations or markdown.

                Text:
                $rawText
            """.trimIndent()
            DirectorMode.EMOTIONAL -> """
                Rewrite the following script so it sounds warmly emotional and naturally human when read aloud.
                Keep the original language (${if (isPersian) "Persian/Farsi" else "English"}) and core meaning.
                Return ONLY the spoken script with no explanations or markdown.

                Text:
                $rawText
            """.trimIndent()
            DirectorMode.STORYTELLER -> """
                Transform the following text into a captivating storytelling narration script ready for voiceover.
                Keep the original language (${if (isPersian) "Persian/Farsi" else "English"}) and core meaning.
                Return ONLY the spoken script with no explanations or markdown.

                Text:
                $rawText
            """.trimIndent()
            DirectorMode.YOUTUBE_STYLE -> """
                Polish the following text into an engaging, rhythmic YouTube voiceover script.
                Keep the original language (${if (isPersian) "Persian/Farsi" else "English"}) and core message.
                Return ONLY the spoken script with no explanations or markdown.

                Text:
                $rawText
            """.trimIndent()
        }

        return try {
            val resultText = runDirectorWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString().trim()
            }
            if (resultText.isBlank()) {
                Result.failure(IllegalStateException("مدل هوش مصنوعی پاسخ خالی برگرداند."))
            } else {
                Result.success(resultText)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Director timed out", e)
            Result.failure(IllegalStateException("زمان پردازش به پایان رسید. دوباره تلاش کنید."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Director failed", e)
            Result.failure(IllegalStateException(describeError(e, languageCode == "fa")))
        }
    }

    fun describeError(e: Exception, isPersian: Boolean): String {
        val raw = e.message.orEmpty()
        val lower = raw.lowercase()
        return when {
            "app check" in lower || "403" in lower || "attestation" in lower || "unauthenticated" in lower -> {
                if (isPersian) {
                    "اعتبارسنجی Firebase App Check انجام نشد (کد ۴۰۳). در نسخه‌های Debug ساخته‌شده از گیت‌هاب، باید توکن Debug را در Firebase Console ثبت کنید یا از نسخه Release / موتور آفلاین دستگاه استفاده کنید."
                } else {
                    "Firebase App Check verification failed (403). For standalone GitHub Debug builds, register your App Check debug token in Firebase Console, build Release, or switch to Device Offline TTS."
                }
            }
            "default firebaseapp is not initialized" in lower || "firebaseapp" in lower && "not initialized" in lower -> {
                if (isPersian) {
                    "پیکربندی Firebase (فایل google-services.json) یافت نشد. می‌توانید هم‌اکنون از موتور آفلاین و نامحدود دستگاه استفاده کنید."
                } else {
                    "Firebase configuration (google-services.json) is missing. You can use the unlimited offline Device TTS engine right away."
                }
            }
            e is QuotaExceededException || "quota" in lower || "429" in lower || "resource_exhausted" in lower -> {
                if (isPersian) {
                    "سهمیه رایگان لحظه‌ای Gemini موقتاً پر شده است. چند لحظه صبر کنید یا از موتور آفلاین و نامحدود دستگاه استفاده کنید."
                } else {
                    "Gemini free-tier quota is temporarily exhausted. Wait a moment or switch to the unlimited offline Device TTS engine."
                }
            }
            e is RequestTimeoutException || e is TimeoutCancellationException || "timeout" in lower || "deadline" in lower -> {
                if (isPersian) {
                    "زمان پاسخ‌دهی سرور هوش مصنوعی به پایان رسید. اتصال اینترنت را بررسی کنید یا از موتور آفلاین دستگاه استفاده نمایید."
                } else {
                    "AI server request timed out. Check your connection or switch to the offline Device TTS engine."
                }
            }
            "unable to resolve host" in lower || "failed to connect" in lower || "network" in lower || "unknownhost" in lower -> {
                if (isPersian) {
                    "اتصال اینترنت برقرار نیست. می‌توانید از موتور آفلاین و نامحدود دستگاه استفاده کنید."
                } else {
                    "No internet connection. You can switch to the unlimited offline Device TTS engine."
                }
            }
            else -> raw.ifBlank {
                if (isPersian) "خطا در ارتباط با موتور هوش مصنوعی Gemini." else "Failed to reach Gemini AI engine."
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    suspend fun synthesizeSpeechChunk(
        chunkText: String,
        voice: VoicePreset,
        tone: TonePreset,
        languageOverride: String,
        speed: Float,
        pitch: Float
    ): SynthesizedAudioBytes {
        val paceDesc = when {
            speed < 0.85f -> "at a slow, deliberate pace"
            speed > 1.15f -> "at a brisk, lively pace"
            else -> "at a natural conversational pace"
        }
        val pitchDesc = when {
            pitch < 0.9f -> "with a slightly deeper, warmer register"
            pitch > 1.1f -> "with a slightly brighter, lighter register"
            else -> "with a balanced natural pitch"
        }

        val effectiveLang = when (languageOverride) {
            "fa", "en" -> languageOverride
            else -> LanguageAndTextUtils.detectLanguage(chunkText)
        }
        val langInstruction = when (effectiveLang) {
            "fa" -> "Speak in natural, native standard Persian (Farsi) with accurate pronunciation and authentic intonation."
            "mixed" -> "Speak naturally switching smoothly between native Persian (Farsi) and clear English terms."
            else -> "Speak in natural, native English with crisp articulation."
        }

        val directedPrompt = """
            Read the following script aloud as a ${voice.styleHint}, ${tone.promptDirective}, $paceDesc, $pitchDesc.
            $langInstruction
            Do not add commentary or extra words. Read only the script accurately:

            $chunkText
        """.trimIndent()

        val ttsModel = Firebase.ai.generativeModel(
            modelName = "gemini-3.1-flash-tts-preview",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                speechConfig = SpeechConfig(
                    voice = Voice(voice.geminiVoiceName)
                )
            }
        )

        return try {
            val response = withTimeout(TTS_TIMEOUT_MS) {
                ttsModel.generateContent(directedPrompt)
            }
            val audioPart = response.candidates
                .firstOrNull()
                ?.content
                ?.parts
                ?.filterIsInstance<InlineDataPart>()
                ?.firstOrNull { it.mimeType.startsWith("audio/", ignoreCase = true) }
                ?: throw IllegalStateException("موتور Gemini TTS داده صوتی برنگرداند. می‌توانید موتور آفلاین دستگاه را امتحان کنید.")

            val rawBytes = audioPart.inlineData
            val mime = audioPart.mimeType
            val sampleRateFromMime = SAMPLE_RATE_REGEX.find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 24000

            when {
                mime.contains("wav", ignoreCase = true) ||
                    (rawBytes.size > 4 && String(rawBytes, 0, 4, Charsets.US_ASCII) == "RIFF") -> {
                    val (pcm, sr) = audioFileManager.extractWavBytesToPcm(rawBytes)
                    SynthesizedAudioBytes(pcm, "audio/L16", sr, true)
                }
                mime.contains("mpeg", ignoreCase = true) || mime.contains("mp3", ignoreCase = true) -> {
                    SynthesizedAudioBytes(rawBytes, "audio/mpeg", sampleRateFromMime, false)
                }
                else -> {
                    SynthesizedAudioBytes(rawBytes, mime, sampleRateFromMime, true)
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "TTS chunk timed out", e)
            throw IllegalStateException("زمان تولید صدا به پایان رسید. اتصال اینترنت را بررسی کنید.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "TTS chunk failed: ${e.message}", e)
            throw e
        }
    }
}
