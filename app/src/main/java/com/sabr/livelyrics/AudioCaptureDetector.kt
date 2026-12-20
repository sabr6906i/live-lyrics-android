package com.sabr.livelyrics

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object AudioCaptureDetector {
    private const val SAMPLE_RATE = 16000

    @SuppressLint("MissingPermission")
    suspend fun capture4sWav(projection: MediaProjection): ByteArray? = withContext(Dispatchers.IO) {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val record = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuf, SAMPLE_RATE * 2))
            .setAudioPlaybackCaptureConfig(config)
            .build()

        val pcm = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        val targetBytes = SAMPLE_RATE * 2 * 4 // 4 seconds, 16-bit mono

        try {
            record.startRecording()
            while (pcm.size() < targetBytes) {
                val read = record.read(buf, 0, minOf(buf.size, targetBytes - pcm.size()))
                if (read > 0) pcm.write(buf, 0, read) else break
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }

        val rawPcm = pcm.toByteArray()
        if (rawPcm.size < 1600) return@withContext null
        wrapWav(rawPcm)
    }

    suspend fun detectSongWithGemini(wavBytes: ByteArray, apiKey: String): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext null
            val b64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${apiKey.trim()}")
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("inline_data", JSONObject().apply {
                            put("mime_type", "audio/wav")
                            put("data", b64)
                        }))
                        put(JSONObject().put(
                            "text",
                            "Identify the song title and artist in this audio clip. Reply ONLY JSON: {\"title\":\"...\",\"artist\":\"...\"}."
                        ))
                    })
                }))
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.1)
                    put("responseMimeType", "application/json")
                })
            }

            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json")
            }
            return@withContext try {
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                if (conn.responseCode !in 200..299) return@withContext null
                val resp = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val txt = resp.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                val parsed = JSONObject(txt)
                val title = parsed.optString("title", "").trim()
                val artist = parsed.optString("artist", "").trim()
                if (title.isNotBlank()) title to artist else null
            } catch (_: Exception) {
                null
            } finally {
                conn.disconnect()
            }
        }

    private fun wrapWav(pcm: ByteArray): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = SAMPLE_RATE * 2
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun writeIntLE(v: Int) {
            out.write(v and 0xff); out.write((v shr 8) and 0xff)
            out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xff); out.write((v shr 8) and 0xff)
        }
        out.write("RIFF".toByteArray())
        writeIntLE(totalDataLen)
        out.write("WAVEfmt ".toByteArray())
        writeIntLE(16)
        writeShortLE(1)
        writeShortLE(1)
        writeIntLE(SAMPLE_RATE)
        writeIntLE(byteRate)
        writeShortLE(2)
        writeShortLE(16)
        out.write("data".toByteArray())
        writeIntLE(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }
}
