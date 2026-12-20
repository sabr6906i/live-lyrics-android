package com.sabr.livelyrics

import android.icu.text.Transliterator

object Romanizer {
    private val transliterator: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull()
    }

    private val DEV_CONS = mapOf(
        "क" to "k", "ख" to "kh", "ग" to "g", "घ" to "gh", "ङ" to "ng",
        "च" to "ch", "छ" to "chh", "ज" to "j", "झ" to "jh", "ञ" to "ny",
        "ट" to "t", "ठ" to "th", "ड" to "d", "ढ" to "dh", "ण" to "n",
        "त" to "t", "थ" to "th", "द" to "d", "ध" to "dh", "न" to "n",
        "प" to "p", "फ" to "ph", "ब" to "b", "भ" to "bh", "म" to "m",
        "य" to "y", "र" to "r", "ल" to "l", "व" to "v",
        "श" to "sh", "ष" to "sh", "स" to "s", "ह" to "h",
        "क़" to "q", "ख़" to "kh", "ग़" to "gh", "ज़" to "z", "ड़" to "r", "ढ़" to "rh", "फ़" to "f"
    )

    private val DEV_VOWEL = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee",
        'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri", 'ए' to "e",
        'ऐ' to "ai", 'ओ' to "o", 'औ' to "au"
    )

    private val DEV_MATRA = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u",
        'ू' to "oo", 'ृ' to "ri", 'े' to "e", 'ै' to "ai",
        'ो' to "o", 'ौ' to "au", 'ं' to "n", 'ँ' to "n", 'ः' to "h"
    )

    private fun devanagariToRoman(text: String): String {
        val out = StringBuilder()
        val n = text.length
        var i = 0
        while (i < n) {
            var ch = text[i].toString()
            if (i + 1 < n && text[i + 1] == '\u093c' && DEV_CONS.containsKey(ch + "\u093c")) {
                ch += "\u093c"
                i++
            }
            val cons = DEV_CONS[ch]
            if (cons != null) {
                out.append(cons)
                val nxt = if (i + 1 < n) text[i + 1] else '\u0000'
                when {
                    nxt == '\u094d' -> i++
                    DEV_MATRA.containsKey(nxt) -> Unit
                    nxt == '\u0000' || nxt !in '\u0900'..'\u097f' -> Unit
                    else -> out.append('a')
                }
            } else {
                val c0 = ch[0]
                out.append(DEV_VOWEL[c0] ?: DEV_MATRA[c0] ?: c0)
            }
            i++
        }
        return out.toString()
    }

    fun toLatin(text: String): String {
        if (text.none { it.code > 127 }) return text
        val stage = if (text.any { it in '\u0900'..'\u097f' }) devanagariToRoman(text) else text
        val out = if (stage.any { it.code > 127 }) {
            transliterator?.transliterate(stage) ?: stage
        } else stage
        return out.replace(Regex("\\s+"), " ").trim().ifEmpty { text }
    }
}
