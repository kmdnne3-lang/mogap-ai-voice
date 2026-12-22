package com.example.data.local

import android.content.Context
import com.example.data.models.LocalAudioItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LocalHistoryStore(private val context: Context) {
    private val manifestFile: File
        get() = File(context.filesDir, "mogap_history_v1.json")

    suspend fun loadAll(): List<LocalAudioItem> = withContext(Dispatchers.IO) {
        val file = manifestFile
        if (!file.exists()) return@withContext emptyList()
        runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        LocalAudioItem(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            text = o.optString("text"),
                            detectedLanguage = o.optString("detectedLanguage", "fa"),
                            voiceId = o.optString("voiceId", "male_natural"),
                            voiceLabel = o.optString("voiceLabel"),
                            toneId = o.optString("toneId", "natural"),
                            speed = o.optDouble("speed", 1.0).toFloat(),
                            pitch = o.optDouble("pitch", 1.0).toFloat(),
                            volume = o.optDouble("volume", 1.0).toFloat(),
                            pauseMs = o.optInt("pauseMs", 350),
                            engineId = o.optString("engineId", "gemini_ai"),
                            durationMs = o.optLong("durationMs", 0L),
                            fileSizeBytes = o.optLong("fileSizeBytes", 0L),
                            format = o.optString("format", "wav"),
                            localFileName = o.optString("localFileName"),
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun saveAll(items: List<LocalAudioItem>) = withContext(Dispatchers.IO) {
        runCatching {
            val arr = JSONArray()
            items.sortedByDescending { it.createdAtMs }.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("text", item.text)
                        put("detectedLanguage", item.detectedLanguage)
                        put("voiceId", item.voiceId)
                        put("voiceLabel", item.voiceLabel)
                        put("toneId", item.toneId)
                        put("speed", item.speed.toDouble())
                        put("pitch", item.pitch.toDouble())
                        put("volume", item.volume.toDouble())
                        put("pauseMs", item.pauseMs)
                        put("engineId", item.engineId)
                        put("durationMs", item.durationMs)
                        put("fileSizeBytes", item.fileSizeBytes)
                        put("format", item.format)
                        put("localFileName", item.localFileName)
                        put("createdAtMs", item.createdAtMs)
                    }
                )
            }
            manifestFile.writeText(arr.toString(), Charsets.UTF_8)
        }
    }
}
