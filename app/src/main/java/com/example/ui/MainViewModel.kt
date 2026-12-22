package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.LocalHistoryStore
import com.example.data.models.GenerationStatus
import com.example.data.models.LanguageChoice
import com.example.data.models.LocalAudioItem
import com.example.data.models.TonePreset
import com.example.data.models.TonePresets
import com.example.data.models.TtsEngine
import com.example.data.models.VoicePreset
import com.example.data.models.VoicePresets
import com.example.data.tts.AudioFileManager
import com.example.data.tts.AudioPlayerController
import com.example.data.tts.DeviceTtsEngine
import com.example.data.tts.DirectorMode
import com.example.data.tts.GeminiAiEngine
import com.example.data.tts.LanguageAndTextUtils
import com.example.data.tts.PlayerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "MogapStudioVM"

data class StudioUiState(
    val scriptText: String = "",
    val languageChoice: LanguageChoice = LanguageChoice.AUTO,
    val selectedVoice: VoicePreset = VoicePresets.first(),
    val selectedTone: TonePreset = TonePresets.first(),
    val selectedEngine: TtsEngine = TtsEngine.GEMINI_AI,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val volume: Float = 1.0f,
    val pauseMs: Int = 350,
    val splitLongText: Boolean = true,
    val isDirectorRunning: Boolean = false,
    val generationStatus: GenerationStatus = GenerationStatus.Idle,
    val latestItem: LocalAudioItem? = null
) {
    val detectedLanguage: String
        get() = when (languageChoice) {
            LanguageChoice.FA -> "fa"
            LanguageChoice.EN -> "en"
            LanguageChoice.AUTO -> LanguageAndTextUtils.detectLanguage(scriptText)
        }
    val previewChunks: List<String>
        get() = LanguageAndTextUtils.splitIntoSmartChunks(
            rawText = scriptText,
            maxCharsPerChunk = 380,
            enableSplit = splitLongText
        )
}

class MainViewModel(
    private val geminiEngine: GeminiAiEngine,
    private val deviceTtsEngine: DeviceTtsEngine,
    val audioFileManager: AudioFileManager,
    private val historyStore: LocalHistoryStore
) : ViewModel() {

    val playerController = AudioPlayerController(viewModelScope)
    val playerState: StateFlow<PlayerState> = playerController.state

    private val _studioState = MutableStateFlow(StudioUiState())
    val studioState: StateFlow<StudioUiState> = _studioState.asStateFlow()

    private val _history = MutableStateFlow<List<LocalAudioItem>>(emptyList())
    val history: StateFlow<List<LocalAudioItem>> = _history.asStateFlow()

    private val _peaksCache = MutableStateFlow<Map<String, List<Float>>>(emptyMap())
    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val isPausedFlag = AtomicBoolean(false)
    private var generationJob: Job? = null

    init {
        viewModelScope.launch {
            val loaded = historyStore.loadAll()
            _history.value = loaded
            _studioState.update { it.copy(latestItem = loaded.firstOrNull()) }
        }
    }

    fun updateScriptText(text: String) {
        _studioState.update { it.copy(scriptText = text) }
    }

    fun selectLanguageChoice(choice: LanguageChoice) {
        _studioState.update { it.copy(languageChoice = choice) }
    }

    fun selectVoice(voice: VoicePreset) {
        _studioState.update {
            it.copy(
                selectedVoice = voice,
                speed = voice.defaultSpeed,
                pitch = voice.defaultPitch
            )
        }
    }

    fun selectTone(tone: TonePreset) {
        _studioState.update { it.copy(selectedTone = tone) }
    }

    fun selectEngine(engine: TtsEngine) {
        _studioState.update { it.copy(selectedEngine = engine) }
    }

    fun updateSpeed(value: Float) {
        val clamped = value.coerceIn(0.6f, 1.8f)
        _studioState.update { it.copy(speed = clamped) }
        playerController.updateLiveParams(clamped, _studioState.value.pitch, _studioState.value.volume)
    }

    fun updatePitch(value: Float) {
        val clamped = value.coerceIn(0.7f, 1.5f)
        _studioState.update { it.copy(pitch = clamped) }
        playerController.updateLiveParams(_studioState.value.speed, clamped, _studioState.value.volume)
    }

    fun updateVolume(value: Float) {
        val clamped = value.coerceIn(0.2f, 1.3f)
        _studioState.update { it.copy(volume = clamped) }
        playerController.updateLiveParams(_studioState.value.speed, _studioState.value.pitch, clamped)
    }

    fun updatePauseMs(value: Int) {
        _studioState.update { it.copy(pauseMs = value.coerceIn(0, 2000)) }
    }

    fun toggleSplitLongText(enabled: Boolean) {
        _studioState.update { it.copy(splitLongText = enabled) }
    }

    fun applySamplePersian() {
        updateScriptText(
            "به استودیوی رایگان و نامحدود موگپ خوش آمدید! بدون هیچ ثبت‌نام و بدون هیچ محدودیتی، متن‌های فارسی و انگلیسی خود را به صدای کاملاً طبیعی و انسانی تبدیل کنید و فایل صوتی را مستقیماً دانلود نمایید."
        )
    }

    fun applySampleEnglish() {
        updateScriptText(
            "Welcome to Mogap AI Voice. Convert any Persian or English text into lifelike, natural speech completely free with no login and no limits. Listen instantly and download your audio right away."
        )
    }

    fun loadItemIntoStudio(item: LocalAudioItem) {
        val voice = VoicePresets.firstOrNull { it.id == item.voiceId } ?: VoicePresets.first()
        val tone = TonePresets.firstOrNull { it.id == item.toneId } ?: TonePresets.first()
        val engine = TtsEngine.fromId(item.engineId)
        val langChoice = when (item.detectedLanguage) {
            "fa" -> LanguageChoice.FA
            "en" -> LanguageChoice.EN
            else -> LanguageChoice.AUTO
        }
        _studioState.update {
            it.copy(
                scriptText = item.text,
                languageChoice = langChoice,
                selectedVoice = voice,
                selectedTone = tone,
                selectedEngine = engine,
                speed = item.speed,
                pitch = item.pitch,
                volume = item.volume,
                pauseMs = item.pauseMs,
                latestItem = item
            )
        }
    }

    fun runSmartDirector(mode: DirectorMode, langCode: String) {
        val st = _studioState.value
        val text = st.scriptText.trim()
        if (text.isBlank() || st.isDirectorRunning) return
        viewModelScope.launch {
            _studioState.update { it.copy(isDirectorRunning = true) }
            geminiEngine.refineScript(text, mode, st.detectedLanguage)
                .onSuccess { improved ->
                    _studioState.update { it.copy(scriptText = improved, isDirectorRunning = false) }
                    emitToast(if (langCode == "fa") "متن با هوش مصنوعی بهینه شد." else "Script optimized.")
                }
                .onFailure { err ->
                    _studioState.update { it.copy(isDirectorRunning = false) }
                    emitToast(err.localizedMessage ?: "Optimization failed.")
                }
        }
    }

    fun startGeneration(uiLangCode: String, engineOverride: TtsEngine? = null) {
        val st = _studioState.value
        val chosenEngine = engineOverride ?: st.selectedEngine
        if (engineOverride != null) {
            _studioState.update { it.copy(selectedEngine = engineOverride) }
        }
        val raw = st.scriptText.trim()
        if (raw.isBlank()) {
            emitToast(if (uiLangCode == "fa") "لطفاً ابتدا متن را وارد کنید." else "Please enter text first.")
            return
        }

        val chunks = LanguageAndTextUtils.splitIntoSmartChunks(
            rawText = raw,
            maxCharsPerChunk = 380,
            enableSplit = st.splitLongText
        )
        if (chunks.isEmpty()) return

        generationJob?.cancel()
        isPausedFlag.set(false)

        generationJob = viewModelScope.launch {
            try {
                val pcmChunks = mutableListOf<ByteArray>()
                val mp3Chunks = mutableListOf<ByteArray>()
                var sampleRate = 24000
                var allPcm16 = true
                val engineLabel = if (uiLangCode == "fa") chosenEngine.labelFa else chosenEngine.labelEn
                val langToUse = st.detectedLanguage

                for ((idx, chunkText) in chunks.withIndex()) {
                    while (isPausedFlag.get()) {
                        _studioState.update {
                            it.copy(
                                generationStatus = GenerationStatus.Paused(
                                    currentChunk = idx + 1,
                                    totalChunks = chunks.size,
                                    progress = idx.toFloat() / chunks.size
                                )
                            )
                        }
                        delay(200L)
                    }

                    _studioState.update {
                        it.copy(
                            generationStatus = GenerationStatus.Running(
                                currentChunk = idx + 1,
                                totalChunks = chunks.size,
                                progress = idx.toFloat() / chunks.size,
                                engineLabel = engineLabel
                            )
                        )
                    }

                    if (chosenEngine == TtsEngine.GEMINI_AI) {
                        val res = geminiEngine.synthesizeSpeechChunk(
                            chunkText = chunkText,
                            voice = st.selectedVoice,
                            tone = st.selectedTone,
                            languageOverride = st.languageChoice.id,
                            speed = st.speed,
                            pitch = st.pitch
                        )
                        sampleRate = res.sampleRateHz
                        if (res.isRawPcm16) {
                            pcmChunks.add(res.bytes)
                        } else {
                            allPcm16 = false
                            mp3Chunks.add(res.bytes)
                        }
                    } else {
                        val (pcm, sr) = deviceTtsEngine.synthesizeChunkToPcm(
                            chunkText = chunkText,
                            languageCode = if (langToUse == "en") "en" else "fa",
                            speed = st.speed,
                            pitch = st.pitch
                        )
                        sampleRate = sr
                        pcmChunks.add(pcm)
                    }
                }

                val savedFile = if (allPcm16) {
                    audioFileManager.savePcmChunksAsWav(
                        chunksPcm16 = pcmChunks,
                        sampleRateHz = sampleRate,
                        pauseMs = st.pauseMs,
                        volumeGain = st.volume,
                        baseName = "mogap_voice"
                    )
                } else {
                    audioFileManager.saveMp3Chunks(
                        chunksMp3 = mp3Chunks,
                        baseName = "mogap_voice"
                    )
                }

                val item = LocalAudioItem(
                    id = "aud_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    title = LanguageAndTextUtils.generateClipTitle(raw, "Mogap Voice"),
                    text = raw,
                    detectedLanguage = langToUse,
                    voiceId = st.selectedVoice.id,
                    voiceLabel = if (uiLangCode == "fa") st.selectedVoice.labelFa else st.selectedVoice.labelEn,
                    toneId = st.selectedTone.id,
                    speed = st.speed,
                    pitch = st.pitch,
                    volume = st.volume,
                    pauseMs = st.pauseMs,
                    engineId = chosenEngine.id,
                    durationMs = savedFile.durationMs,
                    fileSizeBytes = savedFile.sizeBytes,
                    format = savedFile.format,
                    localFileName = savedFile.fileName,
                    createdAtMs = System.currentTimeMillis()
                )

                val updatedList = listOf(item) + _history.value
                _history.value = updatedList
                historyStore.saveAll(updatedList)
                _peaksCache.update { it + (item.id to savedFile.peaks) }
                _studioState.update {
                    it.copy(
                        generationStatus = GenerationStatus.Completed(item),
                        latestItem = item
                    )
                }
                playItem(item)
            } catch (e: CancellationException) {
                _studioState.update { it.copy(generationStatus = GenerationStatus.Idle) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Synthesis failed", e)
                val msg = if (chosenEngine == TtsEngine.GEMINI_AI) {
                    geminiEngine.describeError(e, uiLangCode == "fa")
                } else {
                    e.localizedMessage ?: if (uiLangCode == "fa") "خطا در تولید صدا" else "Audio synthesis failed"
                }
                _studioState.update {
                    it.copy(
                        generationStatus = GenerationStatus.Failed(
                            message = msg,
                            suggestOfflineFallback = chosenEngine == TtsEngine.GEMINI_AI
                        )
                    )
                }
                emitToast(msg)
            }
        }
    }

    fun pauseOrResumeGeneration() {
        val next = !isPausedFlag.get()
        isPausedFlag.set(next)
        if (next) {
            _studioState.update { st ->
                val cur = st.generationStatus
                if (cur is GenerationStatus.Running) {
                    st.copy(
                        generationStatus = GenerationStatus.Paused(
                            cur.currentChunk, cur.totalChunks, cur.progress
                        )
                    )
                } else st
            }
        }
    }

    fun cancelGeneration() {
        isPausedFlag.set(false)
        generationJob?.cancel()
        generationJob = null
        _studioState.update { it.copy(generationStatus = GenerationStatus.Idle) }
    }

    fun getPeaks(item: LocalAudioItem): List<Float> {
        _peaksCache.value[item.id]?.let { return it }
        val file = audioFileManager.resolveLocalFile(item.localFileName) ?: return emptyList()
        val computed = audioFileManager.extractPeaksFromFile(file, 44)
        _peaksCache.update { it + (item.id to computed) }
        return computed
    }

    fun hasLocalFile(item: LocalAudioItem): Boolean =
        audioFileManager.resolveLocalFile(item.localFileName) != null

    fun playItem(item: LocalAudioItem) {
        val file = audioFileManager.resolveLocalFile(item.localFileName) ?: return
        val peaks = getPeaks(item)
        playerController.playOrToggle(
            recordId = item.id,
            title = item.title,
            voiceLabel = item.voiceLabel,
            format = item.format,
            file = file,
            peaks = peaks,
            speed = 1.0f,
            pitch = 1.0f,
            volume = _studioState.value.volume.coerceIn(0.2f, 1.0f)
        )
    }

    fun exportItem(item: LocalAudioItem, format: String, uiLangCode: String) {
        val file = audioFileManager.resolveLocalFile(item.localFileName) ?: run {
            emitToast(if (uiLangCode == "fa") "فایل محلی یافت نشد." else "Local audio file not found.")
            return
        }
        viewModelScope.launch {
            audioFileManager.exportToDownloads(file, item.title, format)
                .onSuccess { fileName ->
                    emitToast(
                        if (uiLangCode == "fa") "ذخیره شد: Downloads/MogapAIVoice/$fileName"
                        else "Saved: Downloads/MogapAIVoice/$fileName"
                    )
                }
                .onFailure { err ->
                    emitToast(err.localizedMessage ?: "Export failed")
                }
        }
    }

    fun deleteItem(item: LocalAudioItem, uiLangCode: String) {
        if (playerState.value.activeRecordId == item.id) {
            playerController.stop()
        }
        audioFileManager.deleteLocalFile(item.localFileName)
        val updated = _history.value.filterNot { it.id == item.id }
        _history.value = updated
        _studioState.update { st ->
            st.copy(latestItem = if (st.latestItem?.id == item.id) updated.firstOrNull() else st.latestItem)
        }
        viewModelScope.launch {
            historyStore.saveAll(updated)
            emitToast(if (uiLangCode == "fa") "فایل صوتی حذف شد." else "Audio deleted.")
        }
    }

    private fun emitToast(msg: String) {
        _toastEvent.tryEmit(msg)
    }

    override fun onCleared() {
        super.onCleared()
        generationJob?.cancel()
        playerController.release()
        deviceTtsEngine.shutdown()
    }
}
