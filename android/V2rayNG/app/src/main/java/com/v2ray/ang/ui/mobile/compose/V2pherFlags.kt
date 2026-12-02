package com.v2ray.ang.ui.mobile.compose

import java.util.Locale

/** v2pher: the country a server's name tells of, for the flag on its card. */
object V2pherFlags {
    private const val FIRST = 0x1F1E6
    private const val LAST = 0x1F1FF

    private val countries: Set<String> by lazy { Locale.getISOCountries().toSet() }
    private val code = Regex("(?<![A-Za-z])[A-Z]{2}(?![A-Za-z])")

    private fun isIndicator(point: Int) = point in FIRST..LAST

    /** Where the first flag in [text] starts, in chars; -1 when it has none. */
    private fun flagStart(text: String): Int {
        var i = 0
        while (i < text.length) {
            val point = text.codePointAt(i)
            val width = Character.charCount(point)
            if (isIndicator(point) && i + width < text.length && isIndicator(text.codePointAt(i + width))) return i
            i += width
        }
        return -1
    }

    /**
     * The flag [text] tells of: the first flag written in it, or else the flag of the first two capital letters
     * standing alone in it that are a country's code, as "DE" in "DE Frankfurt 2"; "" when it tells of none.
     */
    fun flagIn(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        val start = flagStart(text)
        if (start >= 0) return text.substring(start, start + 4)
        val found = code.findAll(text).map { it.value }.firstOrNull { it in countries } ?: return ""
        return String(Character.toChars(FIRST + (found[0] - 'A'))) + String(Character.toChars(FIRST + (found[1] - 'A')))
    }

    /** [text] without the first flag written in it, which the card shows on its own. */
    fun withoutFlag(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        val start = flagStart(text)
        if (start < 0) return text.trim()
        return (text.substring(0, start) + text.substring(start + 4)).trim().trimStart('|', '-', ':', ' ').trim()
    }
}
