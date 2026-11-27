package com.example.data.remote

import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics

object LrcParser {
    private val timestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""(?i)\[offset:\s*([+-]?\d+)\s*]""")
    private val inlineWordTagRegex = Regex("""<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>""")
    private val metaTagRegex = Regex("""^\[[a-zA-Z]{2,8}:.*]$""")

    fun parse(raw: String?, sourceLabel: String = "本地歌词", isInstrumental: Boolean = false): ParsedLyrics {
        if (isInstrumental) {
            return ParsedLyrics(lines = emptyList(), isSynced = false, isInstrumental = true, sourceLabel = sourceLabel)
        }
        if (raw.isNullOrBlank()) {
            return ParsedLyrics()
        }

        // Honor LRC [offset:+/-ms] directive if present
        val offsetMs = offsetRegex.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

        val rawSyncedEntries = mutableListOf<Pair<Long, String>>()
        val plainLines = mutableListOf<LyricLine>()

        raw.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val lyricText = trimmed
                    .replace(timestampRegex, "")
                    .replace(inlineWordTagRegex, "")
                    .trim()
                if (lyricText.isNotEmpty()) {
                    for (match in matches) {
                        val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                        val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = match.groupValues[3]
                        val millis = when (fracStr.length) {
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            3 -> fracStr.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        val timeMs = (minutes * 60_000L + seconds * 1_000L + millis + offsetMs).coerceAtLeast(0L)
                        rawSyncedEntries.add(timeMs to lyricText)
                    }
                }
            } else if (!metaTagRegex.matches(trimmed)) {
                plainLines.add(LyricLine(timeMs = -1L, text = trimmed))
            }
        }

        if (rawSyncedEntries.isNotEmpty()) {
            // Merge identical timestamps into primary + bilingual translation line
            val grouped = linkedMapOf<Long, MutableList<String>>()
            rawSyncedEntries.sortedBy { it.first }.forEach { (timeMs, text) ->
                grouped.getOrPut(timeMs) { mutableListOf() }.add(text)
            }
            val merged = grouped.map { (timeMs, texts) ->
                LyricLine(
                    timeMs = timeMs,
                    text = texts.first(),
                    translation = texts.getOrNull(1)?.takeIf { it != texts.first() }
                )
            }
            return ParsedLyrics(
                lines = merged,
                isSynced = true,
                isInstrumental = false,
                sourceLabel = sourceLabel
            )
        }

        return if (plainLines.isNotEmpty()) {
            ParsedLyrics(
                lines = plainLines,
                isSynced = false,
                isInstrumental = false,
                sourceLabel = sourceLabel
            )
        } else {
            ParsedLyrics()
        }
    }

    /**
     * Binary search for O(log n) active lyric index lookup with optional lead-time compensation.
     */
    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long, leadTimeMs: Long = 180L): Int {
        if (lines.isEmpty()) return -1
        val target = positionMs + leadTimeMs
        if (target < lines.first().timeMs) return -1

        var low = 0
        var high = lines.lastIndex
        var result = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= target) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}
