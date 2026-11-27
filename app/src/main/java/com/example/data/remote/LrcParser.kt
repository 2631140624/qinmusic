package com.example.data.remote

import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs

/**
 * High-precision LRC & bilingual lyrics parser supporting:
 * - Dual-track parallel parsing (`originalRaw` + `translationRaw`) with independent `[offset:]`
 *   and timestamp-jitter tolerance alignment
 * - Structured bilingual serialization via [BILINGUAL_TRACK_DELIMITER]
 * - Single-file bilingual detection (same-timestamp pairs, near-timestamp cross-script pairs,
 *   timestamp-rollback dual blocks, cross-script inline separators, and alternating plain lines)
 */
object LrcParser {
    const val BILINGUAL_TRACK_DELIMITER = "\n<<<QINGYIN_TRANSLATION_LRC>>>\n"

    private const val PARALLEL_SYNC_TOLERANCE_MS = 450L
    private const val NEAR_TIMESTAMP_CROSS_SCRIPT_MS = 250L
    private const val BLOCK_ROLLBACK_THRESHOLD_MS = 5_000L

    private val timestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""(?i)\[offset:\s*([+-]?\d+)\s*]""")
    private val inlineWordTagRegex = Regex("""<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>""")
    private val metaTagRegex = Regex("""^\[[a-zA-Z]{2,8}:.*]$""")
    private val inlineBilingualSeparators = listOf(" // ", " / ", " | ", "｜", "　/　")

    internal data class ScriptProfile(
        val hanCount: Int,
        val kanaCount: Int,
        val hangulCount: Int,
        val latinCount: Int
    ) {
        val isPredominantlyChinese: Boolean
            get() = hanCount >= 2 && kanaCount == 0 && hangulCount == 0 && hanCount >= latinCount

        val isForeignLanguage: Boolean
            get() = (kanaCount > 0 || hangulCount > 0 || latinCount >= 4) && !isPredominantlyChinese

        val hasChineseCharacters: Boolean
            get() = hanCount > 0 && kanaCount == 0
    }

    private data class TrackExtract(
        val syncedEntries: List<Pair<Long, String>>,
        val plainLines: List<String>
    )

    /**
     * Encodes separate original and translated LRC payloads into a single persistable string
     * so Room caching preserves independent track offsets and alignment fidelity.
     */
    fun encodeBilingualRaw(originalRaw: String?, translationRaw: String?): String? {
        val cleanOrig = originalRaw?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTrans = translationRaw?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            cleanOrig == null && cleanTrans == null -> null
            cleanOrig == null -> cleanTrans
            cleanTrans == null -> cleanOrig
            else -> "$cleanOrig$BILINGUAL_TRACK_DELIMITER$cleanTrans"
        }
    }

    /**
     * Parses original and translation LRC tracks concurrently on [Dispatchers.Default]
     * and aligns them with timestamp-jitter tolerance.
     */
    suspend fun parseBilingualParallel(
        originalRaw: String?,
        translationRaw: String?,
        sourceLabel: String = "LRCLIB 双语同步歌词",
        isInstrumental: Boolean = false
    ): ParsedLyrics {
        if (isInstrumental) {
            return ParsedLyrics(
                lines = emptyList(),
                isSynced = false,
                isInstrumental = true,
                sourceLabel = sourceLabel,
                hasTranslation = false
            )
        }
        if (originalRaw.isNullOrBlank() && translationRaw.isNullOrBlank()) {
            return ParsedLyrics()
        }
        if (translationRaw.isNullOrBlank()) {
            return parse(originalRaw, sourceLabel = sourceLabel)
        }
        if (originalRaw.isNullOrBlank()) {
            return parse(translationRaw, sourceLabel = sourceLabel)
        }

        return coroutineScope {
            val origDeferred = async(Dispatchers.Default) { extractSingleTrack(originalRaw) }
            val transDeferred = async(Dispatchers.Default) { extractSingleTrack(translationRaw) }
            mergeExtractedTracks(
                original = origDeferred.await(),
                translation = transDeferred.await(),
                sourceLabel = sourceLabel
            )
        }
    }

    /**
     * Synchronous dual-track bilingual parser for non-suspend contexts and structured raw caches.
     */
    fun parseBilingual(
        originalRaw: String?,
        translationRaw: String?,
        sourceLabel: String = "双语同步歌词",
        isInstrumental: Boolean = false
    ): ParsedLyrics {
        if (isInstrumental) {
            return ParsedLyrics(
                lines = emptyList(),
                isSynced = false,
                isInstrumental = true,
                sourceLabel = sourceLabel,
                hasTranslation = false
            )
        }
        if (originalRaw.isNullOrBlank() && translationRaw.isNullOrBlank()) {
            return ParsedLyrics()
        }
        if (translationRaw.isNullOrBlank()) {
            return parse(originalRaw, sourceLabel = sourceLabel)
        }
        if (originalRaw.isNullOrBlank()) {
            return parse(translationRaw, sourceLabel = sourceLabel)
        }

        return mergeExtractedTracks(
            original = extractSingleTrack(originalRaw),
            translation = extractSingleTrack(translationRaw),
            sourceLabel = sourceLabel
        )
    }

    fun parse(raw: String?, sourceLabel: String = "本地歌词", isInstrumental: Boolean = false): ParsedLyrics {
        if (isInstrumental) {
            return ParsedLyrics(
                lines = emptyList(),
                isSynced = false,
                isInstrumental = true,
                sourceLabel = sourceLabel,
                hasTranslation = false
            )
        }
        if (raw.isNullOrBlank()) {
            return ParsedLyrics()
        }

        // Fast-path structured bilingual payloads persisted via encodeBilingualRaw()
        if (raw.contains(BILINGUAL_TRACK_DELIMITER)) {
            val parts = raw.split(BILINGUAL_TRACK_DELIMITER, limit = 2)
            return parseBilingual(
                originalRaw = parts.getOrNull(0),
                translationRaw = parts.getOrNull(1),
                sourceLabel = sourceLabel
            )
        }

        val extracted = extractSingleTrack(raw)

        if (extracted.syncedEntries.isNotEmpty()) {
            // Detect sequential dual-block LRC (original track followed by translated track with timestamp rollback)
            val rollbackIdx = findBlockRollbackIndex(extracted.syncedEntries)
            if (rollbackIdx > 0) {
                val origBlock = extracted.syncedEntries.subList(0, rollbackIdx)
                val transBlock = extracted.syncedEntries.subList(rollbackIdx, extracted.syncedEntries.size)
                val aligned = alignSyncedTracks(origBlock, transBlock)
                if (aligned.isNotEmpty()) {
                    return ParsedLyrics(
                        lines = aligned,
                        isSynced = true,
                        isInstrumental = false,
                        sourceLabel = sourceLabel,
                        hasTranslation = aligned.any { !it.translation.isNullOrBlank() }
                    )
                }
            }

            val merged = mergeSingleStreamSynced(extracted.syncedEntries)
            return ParsedLyrics(
                lines = merged,
                isSynced = true,
                isInstrumental = false,
                sourceLabel = sourceLabel,
                hasTranslation = merged.any { !it.translation.isNullOrBlank() }
            )
        }

        if (extracted.plainLines.isNotEmpty()) {
            val plainParsed = parsePlainLinesWithBilingualDetection(extracted.plainLines)
            return ParsedLyrics(
                lines = plainParsed,
                isSynced = false,
                isInstrumental = false,
                sourceLabel = sourceLabel,
                hasTranslation = plainParsed.any { !it.translation.isNullOrBlank() }
            )
        }

        return ParsedLyrics()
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

    internal fun analyzeScript(text: String): ScriptProfile {
        var han = 0
        var kana = 0
        var hangul = 0
        var latin = 0
        for (ch in text) {
            val code = ch.code
            when {
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> han++
                code in 0x3040..0x309F || code in 0x30A0..0x30FF -> kana++
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF -> hangul++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            }
        }
        return ScriptProfile(hanCount = han, kanaCount = kana, hangulCount = hangul, latinCount = latin)
    }

    private fun extractSingleTrack(raw: String): TrackExtract {
        val offsetMs = offsetRegex.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val synced = mutableListOf<Pair<Long, String>>()
        val plain = mutableListOf<String>()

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
                        synced.add(timeMs to lyricText)
                    }
                }
            } else if (!metaTagRegex.matches(trimmed)) {
                plain.add(trimmed)
            }
        }

        return TrackExtract(syncedEntries = synced, plainLines = plain)
    }

    private fun mergeExtractedTracks(
        original: TrackExtract,
        translation: TrackExtract,
        sourceLabel: String
    ): ParsedLyrics {
        return when {
            original.syncedEntries.isNotEmpty() && translation.syncedEntries.isNotEmpty() -> {
                val aligned = alignSyncedTracks(original.syncedEntries, translation.syncedEntries)
                ParsedLyrics(
                    lines = aligned,
                    isSynced = true,
                    isInstrumental = false,
                    sourceLabel = sourceLabel,
                    hasTranslation = aligned.any { !it.translation.isNullOrBlank() }
                )
            }

            original.syncedEntries.isNotEmpty() -> {
                val merged = mergeSingleStreamSynced(original.syncedEntries)
                ParsedLyrics(
                    lines = merged,
                    isSynced = true,
                    isInstrumental = false,
                    sourceLabel = sourceLabel,
                    hasTranslation = merged.any { !it.translation.isNullOrBlank() }
                )
            }

            translation.syncedEntries.isNotEmpty() -> {
                val merged = mergeSingleStreamSynced(translation.syncedEntries)
                ParsedLyrics(
                    lines = merged,
                    isSynced = true,
                    isInstrumental = false,
                    sourceLabel = sourceLabel,
                    hasTranslation = merged.any { !it.translation.isNullOrBlank() }
                )
            }

            original.plainLines.isNotEmpty() -> {
                val paired = if (translation.plainLines.isNotEmpty() &&
                    abs(original.plainLines.size - translation.plainLines.size) <= 4
                ) {
                    original.plainLines.mapIndexed { idx, line ->
                        val trans = translation.plainLines.getOrNull(idx)
                            ?.takeIf { !isNoiseTranslation(it) && it != line }
                        LyricLine(timeMs = -1L, text = line, translation = trans)
                    }
                } else {
                    parsePlainLinesWithBilingualDetection(original.plainLines)
                }
                ParsedLyrics(
                    lines = paired,
                    isSynced = false,
                    isInstrumental = false,
                    sourceLabel = sourceLabel,
                    hasTranslation = paired.any { !it.translation.isNullOrBlank() }
                )
            }

            translation.plainLines.isNotEmpty() -> {
                val lines = parsePlainLinesWithBilingualDetection(translation.plainLines)
                ParsedLyrics(
                    lines = lines,
                    isSynced = false,
                    isInstrumental = false,
                    sourceLabel = sourceLabel,
                    hasTranslation = lines.any { !it.translation.isNullOrBlank() }
                )
            }

            else -> ParsedLyrics()
        }
    }

    /**
     * Aligns an original synced track and a translated synced track with ±450ms tolerance,
     * ensuring each translation line is matched to its closest original line without off-by-one drift.
     */
    private fun alignSyncedTracks(
        originalEntries: List<Pair<Long, String>>,
        translationEntries: List<Pair<Long, String>>
    ): List<LyricLine> {
        val sortedOrig = collapseDuplicateTimestamps(originalEntries)
        val sortedTrans = collapseDuplicateTimestamps(translationEntries)
            .filter { !isNoiseTranslation(it.second) }

        if (sortedOrig.isEmpty()) return emptyList()
        if (sortedTrans.isEmpty()) {
            return sortedOrig.map { (timeMs, text) -> splitInlineBilingual(timeMs, text) }
        }

        val usedTrans = BooleanArray(sortedTrans.size)
        var searchStart = 0

        return sortedOrig.mapIndexed { idx, (origTime, origText) ->
            while (searchStart < sortedTrans.size &&
                sortedTrans[searchStart].first < origTime - PARALLEL_SYNC_TOLERANCE_MS
            ) {
                searchStart++
            }

            var bestMatchIdx = -1
            var bestDelta = Long.MAX_VALUE
            val nextOrigTime = sortedOrig.getOrNull(idx + 1)?.first

            var j = searchStart
            while (j < sortedTrans.size && sortedTrans[j].first <= origTime + PARALLEL_SYNC_TOLERANCE_MS) {
                if (!usedTrans[j]) {
                    val transTime = sortedTrans[j].first
                    val delta = abs(transTime - origTime)
                    // Avoid stealing a translation line that belongs much closer to the next original line
                    val closerToNext = nextOrigTime != null && abs(transTime - nextOrigTime) < delta
                    if (!closerToNext && delta < bestDelta) {
                        bestDelta = delta
                        bestMatchIdx = j
                    }
                }
                j++
            }

            val matchedTranslation = if (bestMatchIdx >= 0) {
                usedTrans[bestMatchIdx] = true
                sortedTrans[bestMatchIdx].second
                    .takeIf { !isNoiseTranslation(it) && !it.equals(origText, ignoreCase = true) }
            } else {
                null
            }

            if (matchedTranslation != null) {
                LyricLine(timeMs = origTime, text = origText, translation = matchedTranslation)
            } else {
                splitInlineBilingual(origTime, origText)
            }
        }
    }

    private fun mergeSingleStreamSynced(entries: List<Pair<Long, String>>): List<LyricLine> {
        val sorted = entries.sortedBy { it.first }
        val result = mutableListOf<LyricLine>()

        var i = 0
        while (i < sorted.size) {
            val (timeMs, firstText) = sorted[i]
            val sameTimestampTexts = mutableListOf(firstText)
            var j = i + 1
            while (j < sorted.size && sorted[j].first == timeMs) {
                sameTimestampTexts.add(sorted[j].second)
                j++
            }

            if (sameTimestampTexts.size >= 2) {
                val primary = sameTimestampTexts.first()
                val secondary = sameTimestampTexts.drop(1)
                    .firstOrNull { !isNoiseTranslation(it) && !it.equals(primary, ignoreCase = true) }
                result.add(LyricLine(timeMs = timeMs, text = primary, translation = secondary))
                i = j
                continue
            }

            // Check for near-timestamp cross-script pair (e.g., 10-250ms jitter between original and Chinese translation)
            if (j < sorted.size && (sorted[j].first - timeMs) in 1L..NEAR_TIMESTAMP_CROSS_SCRIPT_MS) {
                val nextText = sorted[j].second
                if (!isNoiseTranslation(nextText) && isCrossScriptBilingualPair(firstText, nextText)) {
                    val (primary, translation) = orientBilingualPair(firstText, nextText)
                    result.add(LyricLine(timeMs = timeMs, text = primary, translation = translation))
                    i = j + 1
                    continue
                }
            }

            result.add(splitInlineBilingual(timeMs, firstText))
            i = j
        }

        return result
    }

    private fun parsePlainLinesWithBilingualDetection(plainLines: List<String>): List<LyricLine> {
        // First try inline bilingual splitting
        val inlineParsed = plainLines.map { splitInlineBilingual(-1L, it) }
        if (inlineParsed.any { !it.translation.isNullOrBlank() }) {
            return inlineParsed
        }

        // Next detect alternating foreign/Chinese plain bilingual format
        if (plainLines.size >= 4) {
            var crossScriptPairs = 0
            val pairCount = plainLines.size / 2
            for (idx in 0 until plainLines.size - 1 step 2) {
                if (isCrossScriptBilingualPair(plainLines[idx], plainLines[idx + 1])) {
                    crossScriptPairs++
                }
            }
            if (crossScriptPairs >= 2 && crossScriptPairs.toFloat() / pairCount.toFloat() >= 0.45f) {
                val folded = mutableListOf<LyricLine>()
                var idx = 0
                while (idx < plainLines.size) {
                    val cur = plainLines[idx]
                    val next = plainLines.getOrNull(idx + 1)
                    if (next != null && !isNoiseTranslation(next) && isCrossScriptBilingualPair(cur, next)) {
                        val (primary, translation) = orientBilingualPair(cur, next)
                        folded.add(LyricLine(timeMs = -1L, text = primary, translation = translation))
                        idx += 2
                    } else {
                        folded.add(LyricLine(timeMs = -1L, text = cur))
                        idx += 1
                    }
                }
                return folded
            }
        }

        return inlineParsed
    }

    private fun splitInlineBilingual(timeMs: Long, text: String): LyricLine {
        for (sep in inlineBilingualSeparators) {
            val idx = text.indexOf(sep)
            if (idx > 0 && idx + sep.length < text.length) {
                val left = text.substring(0, idx).trim()
                val right = text.substring(idx + sep.length).trim()
                if (left.isNotEmpty() && right.isNotEmpty() &&
                    !isNoiseTranslation(right) &&
                    isCrossScriptBilingualPair(left, right)
                ) {
                    val (primary, translation) = orientBilingualPair(left, right)
                    return LyricLine(timeMs = timeMs, text = primary, translation = translation)
                }
            }
        }
        return LyricLine(timeMs = timeMs, text = text)
    }

    private fun findBlockRollbackIndex(entries: List<Pair<Long, String>>): Int {
        if (entries.size < 6) return -1
        for (i in 3 until entries.size - 2) {
            val prevTime = entries[i - 1].first
            val curTime = entries[i].first
            if (prevTime - curTime >= BLOCK_ROLLBACK_THRESHOLD_MS) {
                return i
            }
        }
        return -1
    }

    private fun collapseDuplicateTimestamps(entries: List<Pair<Long, String>>): List<Pair<Long, String>> {
        val grouped = linkedMapOf<Long, String>()
        entries.sortedBy { it.first }.forEach { (timeMs, text) ->
            if (!grouped.containsKey(timeMs)) {
                grouped[timeMs] = text
            }
        }
        return grouped.entries.map { it.key to it.value }
    }

    private fun isCrossScriptBilingualPair(a: String, b: String): Boolean {
        val pa = analyzeScript(a)
        val pb = analyzeScript(b)
        return (pa.isForeignLanguage && pb.isPredominantlyChinese) ||
            (pa.isPredominantlyChinese && pb.isForeignLanguage)
    }

    private fun orientBilingualPair(a: String, b: String): Pair<String, String> = a to b

    private fun isNoiseTranslation(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.isEmpty() ||
            trimmed == "//" ||
            trimmed == "/" ||
            trimmed == "-" ||
            trimmed == "—" ||
            trimmed == "~"
    }
}
