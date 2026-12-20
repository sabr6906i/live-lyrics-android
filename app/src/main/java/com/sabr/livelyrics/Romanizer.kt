package com.sabr.livelyrics

import android.icu.text.Transliterator

object Romanizer {
    private val transliterator: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull()
    }

    fun toLatin(text: String): String {
        if (text.none { it.code > 127 }) return text
        val out = transliterator?.transliterate(text) ?: text
        return out.replace(Regex("\\s+"), " ").trim().ifEmpty { text }
    }
}
