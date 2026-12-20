package com.sabr.livelyrics

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object LyricsRepository {
    private fun primaryArtist(artist: String): String =
        artist.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .split(Regex("""\s*(?:,|&|\band\b|feat\.?|ft\.?|x)\s*""", RegexOption.IGNORE_CASE), limit = 2)
            .firstOrNull()?.trim().orEmpty()

    private fun cleanTitle(title: String): String =
        title.replace(Regex("""\s*[\(\[].*?[\)\]]"""), "")
            .replace(Regex("""\s*\|.*$"""), "")
            .trim()
            .ifEmpty { title.trim() }

    private fun artistMatches(candidateArtist: String, expectedPrimary: String, expectedFull: String): Boolean {
        if (expectedPrimary.isBlank()) return true
        val c = candidateArtist.lowercase()
        val p = expectedPrimary.lowercase()
        val f = expectedFull.lowercase()
        if (c.contains(p) || p.contains(c) || f.contains(c)) return true
        val stop = setOf("and", "the", "with", "feat", "official", "music")
        val pWords = p.split(Regex("""\W+""")).filter { it.length >= 3 && it !in stop }.toSet()
        val cWords = c.split(Regex("""\W+""")).filter { it.length >= 3 && it !in stop }.toSet()
        return pWords.intersect(cWords).isNotEmpty()
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "LiveLyricsAndroid/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                Log.e("LiveLyrics", "HTTP $code for $urlStr")
                null
            }
        } catch (e: Exception) {
            Log.e("LiveLyrics", "HTTP error for $urlStr: ${e.javaClass.simpleName}: ${e.message}")
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun scriptScore(text: String): Int = when {
        text.none { it.code > 127 } -> 3
        text.any { it in '\u0900'..'\u0a7f' } -> 2
        else -> 1
    }

    suspend fun fetchLyrics(title: String, artist: String): List<LyricLine> = withContext(Dispatchers.IO) {
        val cleanedTitle = cleanTitle(title)
        val primary = primaryArtist(artist)
        var bestSynced: Pair<Int, String>? = null
        var bestPlain: Triple<Int, String, Double>? = null

        fun considerSynced(raw: String) {
            val sc = scriptScore(raw)
            if (bestSynced == null || sc > bestSynced!!.first) bestSynced = sc to raw
        }

        fun considerPlain(raw: String, dur: Double) {
            val sc = scriptScore(raw)
            if (bestPlain == null || sc > bestPlain!!.first) bestPlain = Triple(sc, raw, dur)
        }

        for ((t, a) in listOf(title to artist, cleanedTitle to primary).distinct()) {
            if (t.isBlank()) continue
            val url = "https://lrclib.net/api/get?track_name=${enc(t)}&artist_name=${enc(a)}"
            val body = runCatching { httpGet(url) }.getOrNull() ?: continue
            val obj = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val synced = if (!obj.isNull("syncedLyrics")) obj.optString("syncedLyrics", "") else ""
            if (synced.isNotBlank()) considerSynced(synced)
            else if (!obj.isNull("plainLyrics")) {
                val plain = obj.optString("plainLyrics", "")
                if (plain.isNotBlank()) considerPlain(plain, obj.optDouble("duration", 210.0))
            }
        }

        for (q in listOf("$cleanedTitle $primary".trim(), cleanedTitle).distinct()) {
            if (q.isBlank()) continue
            val url = "https://lrclib.net/api/search?q=${enc(q)}"
            val body = runCatching { httpGet(url) }.getOrNull() ?: continue
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val candArtist = item.optString("artistName", "")
                val candTrack = item.optString("trackName", "")
                val exactTitleMatch = candTrack.equals(cleanedTitle, ignoreCase = true) && cleanedTitle.contains(" ")
                if (!artistMatches(candArtist, primary, artist) && !exactTitleMatch) continue
                if (candTrack.contains("acoustic", ignoreCase = true) && !cleanedTitle.contains("acoustic", ignoreCase = true)) continue

                val synced = if (!item.isNull("syncedLyrics")) item.optString("syncedLyrics", "") else ""
                if (synced.isNotBlank()) considerSynced(synced)
                else if (!item.isNull("plainLyrics")) {
                    val plain = item.optString("plainLyrics", "")
                    if (plain.isNotBlank()) considerPlain(plain, item.optDouble("duration", 210.0))
                }
            }
            if ((bestSynced?.first ?: 0) >= 2) break
        }

        bestSynced?.let {
            Log.d("LiveLyrics", "Found synced lyrics score=${it.first} len=${it.second.length}")
            return@withContext LrcParser.parse(it.second)
        }
        bestPlain?.let { (_, p, d) ->
            Log.d("LiveLyrics", "Found plain lyrics len=${p.length}")
            return@withContext LrcParser.fromPlain(p, d)
        }
        Log.d("LiveLyrics", "No lyrics found for '$title' / '$artist'")
        return@withContext emptyList()
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
