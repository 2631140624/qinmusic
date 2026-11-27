package com.example.data.remote

import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Open-source LRCLIB client with parallel query fan-out and dual-track bilingual
 * (original + translated) lyrics discovery and alignment.
 */
class LrcLibClient(private val okHttpClient: OkHttpClient) {

    private data class LrcLibCandidate(
        val id: Long,
        val trackName: String,
        val artistName: String,
        val albumName: String,
        val durationSec: Double,
        val instrumental: Boolean,
        val syncedLyrics: String?,
        val plainLyrics: String?
    ) {
        val bestRaw: String? get() = syncedLyrics ?: plainLyrics
        val isSynced: Boolean get() = !syncedLyrics.isNullOrBlank()
    }

    private data class EvaluatedCandidate(
        val candidate: LrcLibCandidate,
        val parsed: ParsedLyrics,
        val script: LrcParser.ScriptProfile,
        val score: Double
    )

    suspend fun fetchLyrics(track: TrackEntity): Pair<ParsedLyrics, String?> = withContext(Dispatchers.IO) {
        if (track.isLiveStream) {
            return@withContext ParsedLyrics(sourceLabel = "电台直播") to null
        }

        val cleanTitle = cleanQuery(track.title)
        val cleanArtist = cleanQuery(track.artist)
        val validArtist = cleanArtist.takeIf {
            it.isNotBlank() && it != "本地音乐人" && it != "未知艺人"
        }
        val durationSec = if (track.durationMs > 45_000L) track.durationMs / 1000L else 0L

        if (cleanTitle.isBlank()) {
            return@withContext ParsedLyrics() to null
        }

        // Stage 1: Parallel fan-out across /api/get and /api/search to gather both
        // original-language and community-translated bilingual candidates concurrently.
        val initialPool = coroutineScope {
            val exactDeferred = if (durationSec > 0L && validArtist != null) {
                async {
                    runCatching {
                        val urlBuilder = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                            .addQueryParameter("track_name", cleanTitle)
                            .addQueryParameter("artist_name", validArtist)
                            .addQueryParameter("duration", durationSec.toString())
                        if (track.album.isNotBlank() && track.album != "本地曲库") {
                            urlBuilder.addQueryParameter("album_name", cleanQuery(track.album))
                        }
                        executeSingleGet(urlBuilder.build().toString())
                    }.getOrNull()
                }
            } else {
                null
            }

            val structuredDeferred = if (validArtist != null) {
                async {
                    runCatching {
                        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                            .addQueryParameter("track_name", cleanTitle)
                            .addQueryParameter("artist_name", validArtist)
                            .build()
                            .toString()
                        executeSearch(url)
                    }.getOrDefault(emptyList())
                }
            } else {
                null
            }

            val freeTextDeferred = async {
                runCatching {
                    val query = listOfNotNull(cleanTitle, validArtist).joinToString(" ")
                    val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                        .addQueryParameter("q", query)
                        .build()
                        .toString()
                    executeSearch(url)
                }.getOrDefault(emptyList())
            }

            val merged = LinkedHashMap<Long, LrcLibCandidate>()
            exactDeferred?.await()?.let { merged[it.id] = it }
            structuredDeferred?.await()?.forEach { merged.putIfAbsent(it.id, it) }
            freeTextDeferred.await().forEach { merged.putIfAbsent(it.id, it) }
            merged.values.toList()
        }

        // Fallback title-only lookup when artist alias mismatches (e.g. Chinese/English artist names)
        val candidates = if (initialPool.isNotEmpty()) {
            initialPool
        } else {
            runCatching {
                val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                    .addQueryParameter("track_name", cleanTitle)
                    .build()
                    .toString()
                executeSearch(url)
            }.getOrDefault(emptyList())
        }

        if (candidates.isEmpty()) {
            return@withContext ParsedLyrics() to null
        }

        // Stage 2: Parallel candidate parsing & script profiling
        val evaluatedSynced = evaluateCandidatesInParallel(
            candidates = candidates.filter { it.isSynced }.take(MAX_PARALLEL_EVAL),
            cleanTitle = cleanTitle,
            targetDurationSec = durationSec,
            sourceLabel = "LRCLIB 同步歌词"
        )

        if (evaluatedSynced.isNotEmpty()) {
            val bestPrimary = evaluatedSynced.first()

            // Priority 1: A well-matched LRCLIB candidate already embeds bilingual lyrics
            val bestEmbeddedBilingual = evaluatedSynced.firstOrNull { item ->
                item.parsed.hasTranslation &&
                    (item.score <= bestPrimary.score + 6.0 ||
                        durationWithinTolerance(item.candidate.durationSec, bestPrimary.candidate.durationSec, 6.0))
            }
            if (bestEmbeddedBilingual != null) {
                val raw = bestEmbeddedBilingual.candidate.syncedLyrics
                val labeled = bestEmbeddedBilingual.parsed.copy(sourceLabel = "LRCLIB 双语同步歌词")
                return@withContext labeled to raw
            }

            // Priority 2: Pair an original candidate + a translated candidate from the parallel pool
            val pairedInPool = tryPairWithTranslationCandidate(
                primary = bestPrimary,
                others = evaluatedSynced.drop(1)
            )
            if (pairedInPool != null) {
                return@withContext pairedInPool
            }

            // Priority 3: If primary is a foreign-language track without translation, launch parallel
            // LRCLIB queries specifically targeting Chinese translated/bilingual uploads
            if (bestPrimary.script.isForeignLanguage) {
                val translationCandidates = fetchParallelTranslationCandidates(
                    cleanTitle = cleanTitle,
                    existingIds = candidates.mapTo(HashSet()) { it.id }
                )
                if (translationCandidates.isNotEmpty()) {
                    val evalTrans = evaluateCandidatesInParallel(
                        candidates = translationCandidates.filter { it.isSynced }.take(MAX_PARALLEL_EVAL),
                        cleanTitle = cleanTitle,
                        targetDurationSec = if (durationSec > 0L) durationSec else bestPrimary.candidate.durationSec.toLong(),
                        sourceLabel = "LRCLIB 双语同步歌词"
                    )

                    // Either an embedded bilingual match or a pure-Chinese synced track to merge
                    val directBilingual = evalTrans.firstOrNull { item ->
                        item.parsed.hasTranslation &&
                            durationWithinTolerance(item.candidate.durationSec, bestPrimary.candidate.durationSec, 8.0)
                    }
                    if (directBilingual != null) {
                        return@withContext directBilingual.parsed.copy(sourceLabel = "LRCLIB 双语同步歌词") to
                            directBilingual.candidate.syncedLyrics
                    }

                    val pairedExternal = tryPairWithTranslationCandidate(
                        primary = bestPrimary,
                        others = evalTrans
                    )
                    if (pairedExternal != null) {
                        return@withContext pairedExternal
                    }
                }
            }

            // Standard synced fallback (single-language original)
            return@withContext bestPrimary.parsed to bestPrimary.candidate.syncedLyrics
        }

        // Stage 3: Plain-text lyrics parallel evaluation (with bilingual detection)
        val evaluatedPlain = evaluateCandidatesInParallel(
            candidates = candidates.filter { !it.plainLyrics.isNullOrBlank() }.take(4),
            cleanTitle = cleanTitle,
            targetDurationSec = durationSec,
            sourceLabel = "LRCLIB 歌词"
        )
        if (evaluatedPlain.isNotEmpty()) {
            val bestPlain = evaluatedPlain.firstOrNull { it.parsed.hasTranslation } ?: evaluatedPlain.first()
            val label = if (bestPlain.parsed.hasTranslation) "LRCLIB 双语歌词" else "LRCLIB 歌词"
            return@withContext bestPlain.parsed.copy(sourceLabel = label) to bestPlain.candidate.plainLyrics
        }

        if (candidates.any { it.instrumental }) {
            return@withContext ParsedLyrics(isInstrumental = true, sourceLabel = "LRCLIB") to null
        }

        ParsedLyrics() to null
    }

    private suspend fun evaluateCandidatesInParallel(
        candidates: List<LrcLibCandidate>,
        cleanTitle: String,
        targetDurationSec: Long,
        sourceLabel: String
    ): List<EvaluatedCandidate> = coroutineScope {
        candidates.mapIndexed { idx, cand ->
            async(Dispatchers.Default) {
                val raw = cand.bestRaw ?: return@async null
                val parsed = LrcParser.parse(raw, sourceLabel = sourceLabel)
                if (parsed.lines.isEmpty()) return@async null
                val sampleText = parsed.lines.take(24).joinToString(" ") { it.text }
                val script = LrcParser.analyzeScript(sampleText)
                val durationPenalty = if (targetDurationSec > 0L && cand.durationSec > 0.0) {
                    abs(cand.durationSec - targetDurationSec.toDouble())
                } else {
                    idx.toDouble() * 1.5
                }
                val titlePenalty = if (cand.trackName.contains(cleanTitle, ignoreCase = true) ||
                    cleanTitle.contains(cand.trackName, ignoreCase = true)
                ) 0.0 else 4.0
                EvaluatedCandidate(
                    candidate = cand,
                    parsed = parsed,
                    script = script,
                    score = durationPenalty + titlePenalty
                )
            }
        }.awaitAll()
            .filterNotNull()
            .sortedBy { it.score }
    }

    private suspend fun tryPairWithTranslationCandidate(
        primary: EvaluatedCandidate,
        others: List<EvaluatedCandidate>
    ): Pair<ParsedLyrics, String?>? {
        if (others.isEmpty()) return null

        val partner = others.firstOrNull { other ->
            durationWithinTolerance(primary.candidate.durationSec, other.candidate.durationSec, 8.0) &&
                isComplementaryLanguage(primary.script, other.script)
        } ?: return null

        val (origCand, transCand) = if (primary.script.isForeignLanguage && partner.script.isPredominantlyChinese) {
            primary.candidate to partner.candidate
        } else if (primary.script.isPredominantlyChinese && partner.script.isForeignLanguage) {
            partner.candidate to primary.candidate
        } else {
            primary.candidate to partner.candidate
        }

        val merged = LrcParser.parseBilingualParallel(
            originalRaw = origCand.syncedLyrics,
            translationRaw = transCand.syncedLyrics,
            sourceLabel = "LRCLIB 双语同步歌词"
        )
        if (!merged.hasTranslation) return null

        val translatedCount = merged.lines.count { !it.translation.isNullOrBlank() }
        val matchRatio = translatedCount.toFloat() / merged.lines.size.coerceAtLeast(1).toFloat()
        if (translatedCount < 2 || matchRatio < 0.2f) return null

        val encodedRaw = LrcParser.encodeBilingualRaw(origCand.syncedLyrics, transCand.syncedLyrics)
        return merged to encodedRaw
    }

    private suspend fun fetchParallelTranslationCandidates(
        cleanTitle: String,
        existingIds: Set<Long>
    ): List<LrcLibCandidate> = coroutineScope {
        val queries = listOf("$cleanTitle 翻译", "$cleanTitle 中文")
        queries.map { q ->
            async(Dispatchers.IO) {
                runCatching {
                    val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                        .addQueryParameter("q", q)
                        .build()
                        .toString()
                    executeSearch(url)
                }.getOrDefault(emptyList())
            }
        }.awaitAll()
            .flatten()
            .filter { it.id !in existingIds }
            .distinctBy { it.id }
    }

    private fun isComplementaryLanguage(
        a: LrcParser.ScriptProfile,
        b: LrcParser.ScriptProfile
    ): Boolean {
        return (a.isForeignLanguage && b.isPredominantlyChinese) ||
            (a.isPredominantlyChinese && b.isForeignLanguage)
    }

    private fun durationWithinTolerance(d1: Double, d2: Double, toleranceSec: Double): Boolean {
        if (d1 <= 0.0 || d2 <= 0.0) return true
        return abs(d1 - d2) <= toleranceSec
    }

    private fun executeSingleGet(url: String): LrcLibCandidate? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            return parseCandidateJson(JSONObject(body))
        }
    }

    private fun executeSearch(url: String): List<LrcLibCandidate> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            if (!body.startsWith("[")) return emptyList()
            val arr = JSONArray(body)
            val list = ArrayList<LrcLibCandidate>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseCandidateJson(obj)?.let { list.add(it) }
            }
            return list
        }
    }

    private fun parseCandidateJson(obj: JSONObject): LrcLibCandidate? {
        val instrumental = obj.optBoolean("instrumental", false)
        val synced = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val plain = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        if (synced == null && plain == null && !instrumental) return null
        val id = obj.optLong("id", (synced ?: plain ?: "").hashCode().toLong())
        return LrcLibCandidate(
            id = id,
            trackName = obj.optString("trackName", ""),
            artistName = obj.optString("artistName", ""),
            albumName = obj.optString("albumName", ""),
            durationSec = obj.optDouble("duration", 0.0),
            instrumental = instrumental,
            syncedLyrics = synced,
            plainLyrics = plain
        )
    }

    private fun cleanQuery(raw: String): String {
        return raw
            .replace(Regex("""\s*\([^)]*\)"""), "")
            .replace(Regex("""\s*（[^）]*）"""), "")
            .replace(Regex("""\s*\[[^]]*]"""), "")
            .replace(Regex("""\s*【[^】]*】"""), "")
            .replace(Regex("""(?i)\s*-\s*(single|ep|live|remaster.*|伴奏)$"""), "")
            .replace(Regex("""(?i)\b(feat\.?|ft\.?|official|audio|remix|hq|flac)\b.*"""), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    companion object {
        private const val USER_AGENT = "QingYinPlayer/1.0 (https://github.com/qingyin-player)"
        private const val MAX_PARALLEL_EVAL = 6
    }
}
