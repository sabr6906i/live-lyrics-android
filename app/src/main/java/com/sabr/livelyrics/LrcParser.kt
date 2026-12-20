package com.sabr.livelyrics

object LrcParser {
    private val LINE_RE = Regex("""\[(\d{2}):(\d{2})\.(\d{2,3})](.*)""")

    fun parse(lrc: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        for (raw in lrc.lineSequence()) {
            val m = LINE_RE.matchEntire(raw.trim()) ?: continue
            val (minS, secS, fracS, body) = m.destructured
            val ms = fracS.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            val ts = ((minS.toLongOrNull() ?: 0L) * 60L + (secS.toLongOrNull() ?: 0L)) * 1000L + ms
            val cleaned = Romanizer.toLatin(body.trim())
            if (cleaned.isNotEmpty()) {
                result.add(LyricLine(ts, cleaned))
            }
        }
        return result.sortedBy { it.timestampMs }
    }

    fun fromPlain(plain: String, durationSec: Double = 210.0): List<LyricLine> {
        val raw = plain.lineSequence()
            .map { Romanizer.toLatin(it.trim()) }
            .filter { it.isNotEmpty() }
            .toList()
        if (raw.isEmpty()) return emptyList()
        val stepMs = maxOf(2500L, ((durationSec * 1000.0 * 0.85) / raw.size).toLong())
        return raw.mapIndexed { idx, line -> LyricLine(5000L + idx * stepMs, line) }
    }
}
