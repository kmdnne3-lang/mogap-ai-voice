package com.example.data.tts

object LanguageAndTextUtils {

    private val persianArabicRegex = Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")
    private val latinRegex = Regex("[A-Za-z]")

    fun detectLanguage(text: String): String {
        val faCount = persianArabicRegex.findAll(text).count()
        val enCount = latinRegex.findAll(text).count()
        return when {
            faCount == 0 && enCount == 0 -> "fa"
            faCount > 0 && enCount == 0 -> "fa"
            enCount > 0 && faCount == 0 -> "en"
            faCount >= enCount * 2 -> "fa"
            enCount >= faCount * 2 -> "en"
            else -> "mixed"
        }
    }

    fun normalizePersianForTts(input: String): String {
        return input
            .replace('\u064A', '\u06CC') // Arabic Yeh -> Persian Yeh
            .replace('\u0643', '\u06A9') // Arabic Kaf -> Persian Kaf
            .replace('\u0629', '\u0647') // Teh Marbuta -> Heh where misplaced
            .replace('\u06C0', '\u0647') // Heh with Yeh above normalized safely
            .replace("  ", " ")
            .replace(Regex("\\s+([،؛:.!؟])"), "$1")
            .replace(Regex("([،؛:.!؟])([^\\s\\n])"), "$1 $2")
            .trim()
    }

    fun splitIntoSmartChunks(
        rawText: String,
        maxCharsPerChunk: Int = 380,
        enableSplit: Boolean = true
    ): List<String> {
        val cleaned = normalizePersianForTts(rawText)
        if (cleaned.isBlank()) return emptyList()
        if (!enableSplit || cleaned.length <= maxCharsPerChunk) {
            return listOf(cleaned)
        }

        // Split primarily by sentence terminators (both Persian & English)
        val sentenceRegex = Regex("(?<=[.!؟!?\\n])\\s+")
        val sentences = cleaned.split(sentenceRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            if (sentence.length > maxCharsPerChunk) {
                // Flush existing buffer first
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                // Break long sentence along commas or words
                val subParts = sentence.split(Regex("(?<=[،,;:])\\s+"))
                val subBuf = StringBuilder()
                for (part in subParts) {
                    if (subBuf.length + part.length + 1 <= maxCharsPerChunk) {
                        if (subBuf.isNotEmpty()) subBuf.append(' ')
                        subBuf.append(part)
                    } else {
                        if (subBuf.isNotEmpty()) {
                            chunks.add(subBuf.toString().trim())
                            subBuf.clear()
                        }
                        if (part.length > maxCharsPerChunk) {
                            val words = part.split(' ')
                            for (w in words) {
                                if (subBuf.length + w.length + 1 <= maxCharsPerChunk) {
                                    if (subBuf.isNotEmpty()) subBuf.append(' ')
                                    subBuf.append(w)
                                } else {
                                    if (subBuf.isNotEmpty()) chunks.add(subBuf.toString().trim())
                                    subBuf.clear()
                                    subBuf.append(w)
                                }
                            }
                        } else {
                            subBuf.append(part)
                        }
                    }
                }
                if (subBuf.isNotEmpty()) {
                    chunks.add(subBuf.toString().trim())
                }
            } else if (current.length + sentence.length + 1 <= maxCharsPerChunk) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            } else {
                chunks.add(current.toString().trim())
                current.clear()
                current.append(sentence)
            }
        }
        if (current.isNotEmpty()) {
            chunks.add(current.toString().trim())
        }
        return chunks.ifEmpty { listOf(cleaned) }
    }

    fun generateClipTitle(text: String, fallback: String): String {
        val cleaned = text.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return fallback
        return if (cleaned.length <= 42) cleaned else cleaned.take(40).trimEnd() + "…"
    }
}
