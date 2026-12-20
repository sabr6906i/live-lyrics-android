package com.sabr.livelyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object LyricsRepository {
    private fun primaryArtist(artist: String): String =
        artist.split(Regex("""\s*(?:,|&|feat\.?|ft\.?|x)\s*""", RegexOption.IGNORE_CASE), limit = 2)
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
        return c.contains(p) || p.contains(c) || f.contains(c)
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "LiveLyricsAndroid/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchLyrics(title: String, artist: String): List<LyricLine> = withContext(Dispatchers.IO) {
        val cleanedTitle = cleanTitle(title)
        val primary = primaryArtist(artist)
        var plainFallback: Pair<String, Double>? = null

        for ((t, a) in listOf(title to artist, cleanedTitle to primary).distinct()) {
            if (t.isBlank()) continue
            val url = "https://lrclib.net/api/get?track_name=${enc(t)}&artist_name=${enc(a)}"
            val body = runCatching { httpGet(url) }.getOrNull() ?: continue
            val obj = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val synced = obj.optString("syncedLyrics", "")
            if (synced.isNotBlank()) return@withContext LrcParser.parse(synced)
            val plain = obj.optString("plainLyrics", "")
            if (plain.isNotBlank() && plainFallback == null) {
                plainFallback = plain to obj.optDouble("duration", 210.0)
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
                if (!artistMatches(candArtist, primary, artist)) continue

                val synced = item.optString("syncedLyrics", "")
                if (synced.isNotBlank()) return@withContext LrcParser.parse(synced)
                val plain = item.optString("plainLyrics", "")
                if (plain.isNotBlank() && plainFallback == null) {
                    plainFallback = plain to item.optDouble("duration", 210.0)
                }
            }
        }

        plainFallback?.let { (p, d) -> LrcParser.fromPlain(p, d) } ?: emptyList()
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
