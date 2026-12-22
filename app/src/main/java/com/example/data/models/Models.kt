package com.example.data.models

enum class TtsEngine(val id: String, val labelFa: String, val labelEn: String) {
    GEMINI_AI("gemini_ai", "هوش مصنوعی Gemini (طبیعی)", "Gemini AI (Natural)"),
    DEVICE_OFFLINE("device_offline", "موتور دستگاه (آفلاین و نامحدود)", "Device TTS (Unlimited Offline)");

    companion object {
        fun fromId(raw: String): TtsEngine =
            entries.firstOrNull { it.id == raw } ?: GEMINI_AI
    }
}

enum class LanguageChoice(val id: String, val labelFa: String, val labelEn: String) {
    AUTO("auto", "تشخیص خودکار", "Auto Detect"),
    FA("fa", "فارسی", "Persian"),
    EN("en", "انگلیسی", "English")
}

data class VoicePreset(
    val id: String,
    val labelFa: String,
    val labelEn: String,
    val descFa: String,
    val descEn: String,
    val geminiVoiceName: String,
    val styleHint: String,
    val defaultPitch: Float = 1.0f,
    val defaultSpeed: Float = 1.0f,
    val categoryTagFa: String,
    val categoryTagEn: String
)

val VoicePresets = listOf(
    VoicePreset(
        id = "male_natural",
        labelFa = "صدای مردانه",
        labelEn = "Male Voice",
        descFa = "گرم، واضح و کاملاً طبیعی",
        descEn = "Warm, clear & natural",
        geminiVoiceName = "Puck",
        styleHint = "natural adult male speaker with a bright, clear, realistic human voice",
        defaultPitch = 1.0f,
        defaultSpeed = 1.0f,
        categoryTagFa = "مردانه",
        categoryTagEn = "Male"
    ),
    VoicePreset(
        id = "female_natural",
        labelFa = "صدای زنانه",
        labelEn = "Female Voice",
        descFa = "لطیف، گویا و دلنشین",
        descEn = "Smooth, crisp & expressive",
        geminiVoiceName = "Kore",
        styleHint = "natural adult female speaker with a warm, modern, crisp human voice",
        defaultPitch = 1.02f,
        defaultSpeed = 1.0f,
        categoryTagFa = "زنانه",
        categoryTagEn = "Female"
    ),
    VoicePreset(
        id = "storyteller",
        labelFa = "راوی داستان",
        labelEn = "Storyteller",
        descFa = "خیال‌انگیز، عمیق و پرحس",
        descEn = "Warm, immersive & narrative",
        geminiVoiceName = "Leda",
        styleHint = "captivating audiobook storyteller with warm emotional nuance and natural cinematic pauses",
        defaultPitch = 0.99f,
        defaultSpeed = 0.94f,
        categoryTagFa = "داستان",
        categoryTagEn = "Story"
    ),
    VoicePreset(
        id = "news_anchor",
        labelFa = "گوینده خبری",
        labelEn = "News Anchor",
        descFa = "رسمی، دقیق و حرفه‌ای",
        descEn = "Crisp, broadcast & poised",
        geminiVoiceName = "Charon",
        styleHint = "broadcast news anchor delivering crisp, authoritative, articulate journalism",
        defaultPitch = 0.96f,
        defaultSpeed = 1.03f,
        categoryTagFa = "خبری",
        categoryTagEn = "News"
    ),
    VoicePreset(
        id = "youtube_creator",
        labelFa = "ویدیوهای یوتیوب",
        labelEn = "YouTube & Reels",
        descFa = "پویا، پرانرژی و جذاب",
        descEn = "Dynamic, lively & engaging",
        geminiVoiceName = "Zephyr",
        styleHint = "engaging YouTube creator and podcast host with dynamic energy and friendly delivery",
        defaultPitch = 1.04f,
        defaultSpeed = 1.07f,
        categoryTagFa = "یوتیوب",
        categoryTagEn = "Creator"
    ),
    VoicePreset(
        id = "documentary",
        labelFa = "راوی مستند",
        labelEn = "Documentary",
        descFa = "بم، سینمایی و باشکوه",
        descEn = "Deep, rich & atmospheric",
        geminiVoiceName = "Orus",
        styleHint = "authoritative documentary narrator with rich baritone tone and deliberate pacing",
        defaultPitch = 0.93f,
        defaultSpeed = 0.92f,
        categoryTagFa = "مستند",
        categoryTagEn = "Cinema"
    )
)

data class TonePreset(
    val id: String,
    val labelFa: String,
    val labelEn: String,
    val promptDirective: String
)

val TonePresets = listOf(
    TonePreset(
        id = "natural",
        labelFa = "طبیعی",
        labelEn = "Natural",
        promptDirective = "in a completely natural, balanced, lifelike speaking tone"
    ),
    TonePreset(
        id = "formal",
        labelFa = "رسمی",
        labelEn = "Formal",
        promptDirective = "in a formal, polite, articulate, and composed tone"
    ),
    TonePreset(
        id = "friendly",
        labelFa = "دوستانه",
        labelEn = "Friendly",
        promptDirective = "in a warm, friendly, conversational, approachable tone"
    ),
    TonePreset(
        id = "emotional",
        labelFa = "احساسی",
        labelEn = "Emotional",
        promptDirective = "with heartfelt emotional depth, gentle warmth, and expressive feeling"
    )
)

data class LocalAudioItem(
    val id: String,
    val title: String,
    val text: String,
    val detectedLanguage: String,
    val voiceId: String,
    val voiceLabel: String,
    val toneId: String,
    val speed: Float,
    val pitch: Float,
    val volume: Float,
    val pauseMs: Int,
    val engineId: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val format: String,
    val localFileName: String,
    val createdAtMs: Long
)

sealed interface GenerationStatus {
    data object Idle : GenerationStatus
    data class Running(
        val currentChunk: Int,
        val totalChunks: Int,
        val progress: Float,
        val engineLabel: String
    ) : GenerationStatus
    data class Paused(
        val currentChunk: Int,
        val totalChunks: Int,
        val progress: Float
    ) : GenerationStatus
    data class Completed(val item: LocalAudioItem) : GenerationStatus
    data class Failed(val message: String, val suggestOfflineFallback: Boolean = false) : GenerationStatus
}
