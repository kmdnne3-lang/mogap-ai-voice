package com.example.data.tts

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

data class SavedAudioFile(
    val file: File,
    val fileName: String,
    val format: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val peaks: List<Float>
)

class AudioFileManager(private val context: Context) {

    private val audioDir: File
        get() = File(context.filesDir, "generated_audio").apply { if (!exists()) mkdirs() }

    private val exportCacheDir: File
        get() = File(context.cacheDir, "audio_exports").apply { if (!exists()) mkdirs() }

    fun resolveLocalFile(fileName: String): File? {
        if (fileName.isBlank()) return null
        val file = File(audioDir, fileName)
        return if (file.exists() && file.length() > 0L) file else null
    }

    fun deleteLocalFile(fileName: String) {
        if (fileName.isBlank()) return
        runCatching {
            val file = File(audioDir, fileName)
            if (file.exists()) file.delete()
        }
    }

    suspend fun savePcmChunksAsWav(
        chunksPcm16: List<ByteArray>,
        sampleRateHz: Int = 24000,
        pauseMs: Int = 350,
        volumeGain: Float = 1.0f,
        baseName: String
    ): SavedAudioFile = withContext(Dispatchers.IO) {
        val out = ByteArrayOutputStream()
        val silenceSamples = (sampleRateHz * pauseMs.coerceIn(0, 3000)) / 1000
        val silenceBytes = ByteArray(silenceSamples * 2)

        chunksPcm16.forEachIndexed { index, raw ->
            val adjusted = if (abs(volumeGain - 1.0f) > 0.02f) applyGainPcm16(raw, volumeGain) else raw
            out.write(adjusted)
            if (index < chunksPcm16.lastIndex && silenceBytes.isNotEmpty()) {
                out.write(silenceBytes)
            }
        }

        val pcmBytes = out.toByteArray()
        val wavBytes = wrapPcm16InWav(pcmBytes, sampleRateHz, channels = 1)
        val safeBase = baseName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val fileName = "${safeBase}_${System.currentTimeMillis()}.wav"
        val file = File(audioDir, fileName)
        FileOutputStream(file).use { it.write(wavBytes) }

        val durationMs = (pcmBytes.size.toLong() * 1000L) / (sampleRateHz.toLong() * 2L)
        SavedAudioFile(
            file = file,
            fileName = fileName,
            format = "wav",
            durationMs = durationMs.coerceAtLeast(100L),
            sizeBytes = file.length(),
            peaks = extractPeaksFromPcm16(pcmBytes, bars = 44)
        )
    }

    suspend fun saveMp3Chunks(
        chunksMp3: List<ByteArray>,
        baseName: String
    ): SavedAudioFile = withContext(Dispatchers.IO) {
        val safeBase = baseName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(40)
        val fileName = "${safeBase}_${System.currentTimeMillis()}.mp3"
        val file = File(audioDir, fileName)
        FileOutputStream(file).use { fos ->
            chunksMp3.forEach { fos.write(it) }
        }
        val size = file.length()
        val estimatedDurationMs = ((size * 8L) / 128L).coerceAtLeast(500L)
        SavedAudioFile(
            file = file,
            fileName = fileName,
            format = "mp3",
            durationMs = estimatedDurationMs,
            sizeBytes = size,
            peaks = extractPeaksFromRawBytes(file.readBytes(), bars = 44)
        )
    }

    fun extractPeaksFromFile(file: File, bars: Int = 44): List<Float> {
        return runCatching {
            val bytes = file.readBytes()
            if (file.extension.equals("wav", ignoreCase = true) && bytes.size > 44) {
                extractPeaksFromPcm16(bytes.copyOfRange(44, bytes.size), bars)
            } else {
                extractPeaksFromRawBytes(bytes, bars)
            }
        }.getOrDefault(List(bars) { 0.35f })
    }

    private fun applyGainPcm16(pcm: ByteArray, gain: Float): ByteArray {
        val result = ByteArray(pcm.size)
        val g = gain.coerceIn(0.1f, 1.5f)
        var i = 0
        while (i + 1 < pcm.size) {
            val low = pcm[i].toInt() and 0xFF
            val high = pcm[i + 1].toInt()
            val sample = (high shl 8) or low
            val scaled = (sample * g).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            result[i] = (scaled and 0xFF).toByte()
            result[i + 1] = ((scaled shr 8) and 0xFF).toByte()
            i += 2
        }
        return result
    }

    private fun wrapPcm16InWav(pcmData: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val byteRate = sampleRate * channels * 2
        val totalDataLen = pcmData.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1.toShort()) // AudioFormat = 1 (PCM)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * 2).toShort()) // block align
        header.putShort(16.toShort()) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmData.size)

        return ByteArrayOutputStream(44 + pcmData.size).apply {
            write(header.array())
            write(pcmData)
        }.toByteArray()
    }

    fun extractWavBytesToPcm(wavBytes: ByteArray): Pair<ByteArray, Int> {
        if (wavBytes.size <= 44) return wavBytes to 24000
        val riff = String(wavBytes, 0, 4, Charsets.US_ASCII)
        if (riff != "RIFF") return wavBytes to 24000
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        val sampleRate = buf.getInt(24).takeIf { it in 8000..48000 } ?: 24000
        // Locate "data" subchunk safely
        var pos = 12
        while (pos + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            if (chunkId == "data") {
                val start = pos + 8
                val end = min(wavBytes.size, start + chunkSize.coerceAtLeast(0))
                return wavBytes.copyOfRange(start, end) to sampleRate
            }
            pos += 8 + chunkSize.coerceAtLeast(0)
        }
        return wavBytes.copyOfRange(44, wavBytes.size) to sampleRate
    }

    private fun extractPeaksFromPcm16(pcm: ByteArray, bars: Int): List<Float> {
        val sampleCount = pcm.size / 2
        if (sampleCount < bars) return List(bars) { 0.25f }
        val step = (sampleCount / bars).coerceAtLeast(1)
        val peaks = MutableList(bars) { 0.1f }
        var maxPeak = 1f
        for (b in 0 until bars) {
            var localMax = 0
            val start = b * step
            val end = min(sampleCount, start + step)
            val stride = ((end - start) / 40).coerceAtLeast(1)
            var s = start
            while (s < end) {
                val idx = s * 2
                if (idx + 1 < pcm.size) {
                    val sample = ((pcm[idx + 1].toInt() shl 8) or (pcm[idx].toInt() and 0xFF)).toShort().toInt()
                    val v = abs(sample)
                    if (v > localMax) localMax = v
                }
                s += stride
            }
            peaks[b] = localMax.toFloat()
            if (localMax > maxPeak) maxPeak = localMax.toFloat()
        }
        return peaks.map { (it / maxPeak).coerceIn(0.12f, 1.0f) }
    }

    private fun extractPeaksFromRawBytes(bytes: ByteArray, bars: Int): List<Float> {
        if (bytes.size < bars) return List(bars) { 0.3f }
        val step = (bytes.size / bars).coerceAtLeast(1)
        return List(bars) { i ->
            val start = i * step
            val end = min(bytes.size, start + step)
            var sum = 0f
            var count = 0
            val stride = ((end - start) / 24).coerceAtLeast(1)
            var j = start
            while (j < end) {
                sum += abs(bytes[j].toInt())
                count++
                j += stride
            }
            val avg = if (count > 0) sum / count else 20f
            (avg / 96f).coerceIn(0.15f, 0.98f)
        }
    }

    suspend fun exportToDownloads(
        sourceFile: File,
        displayTitle: String,
        targetFormat: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val safeTitle = displayTitle
                .replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_\\- ]"), "")
                .trim()
                .replace(" ", "_")
                .take(40)
                .ifBlank { "mogap_voice" }

            val fileToExport: File
            val finalExt: String
            val mimeType: String

            if (targetFormat.equals("mp3", ignoreCase = true) && sourceFile.extension.equals("wav", ignoreCase = true)) {
                // Encode genuine compressed AAC/M4A via Android MediaCodec + MediaMuxer
                val encoded = encodeWavToM4a(sourceFile, "${safeTitle}_${System.currentTimeMillis()}.m4a")
                fileToExport = encoded
                finalExt = "m4a"
                mimeType = "audio/mp4"
            } else if (sourceFile.extension.equals("mp3", ignoreCase = true)) {
                fileToExport = sourceFile
                finalExt = "mp3"
                mimeType = "audio/mpeg"
            } else {
                fileToExport = sourceFile
                finalExt = "wav"
                mimeType = "audio/wav"
            }

            val outputName = "${safeTitle}_${System.currentTimeMillis()}.$finalExt"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, outputName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MogapAIVoice")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Unable to create Downloads entry")
                resolver.openOutputStream(uri)?.use { out ->
                    fileToExport.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "MogapAIVoice"
                ).apply { mkdirs() }
                val dest = File(downloadsDir, outputName)
                fileToExport.copyTo(dest, overwrite = true)
            }
            Result.success(outputName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun encodeWavToM4a(wavFile: File, outputFileName: String): File {
        val (pcmBytes, sampleRate) = extractWavBytesToPcm(wavFile.readBytes())
        val outFile = File(exportCacheDir, outputFileName)
        if (outFile.exists()) outFile.delete()

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()
        var offset = 0
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex) ?: continue
                        inBuf.clear()
                        if (offset >= pcmBytes.size) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val chunkLen = min(inBuf.remaining(), pcmBytes.size - offset)
                            inBuf.put(pcmBytes, offset, chunkLen)
                            val ptsUs = (offset.toLong() * 1_000_000L) / (sampleRate.toLong() * 2L)
                            codec.queueInputBuffer(inIndex, 0, chunkLen, ptsUs, 0)
                            offset += chunkLen
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIndex >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0 && muxerStarted && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
        return outFile
    }

    fun buildShareIntent(file: File, title: String): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = when (file.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            else -> "audio/wav"
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
