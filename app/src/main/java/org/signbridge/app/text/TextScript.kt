package org.signbridge.app.text

enum class TextScript { ARABIC, LATIN, MIXED, NONE }

/**
 * Which alphabet a transcript is written in. Used to tell Arabic results from
 * English ones even when the recognizer does not report the language it heard.
 * Digits, punctuation and other scripts are ignored.
 */
object TextScripts {

    fun of(text: String): TextScript {
        var arabic = 0
        var latin = 0
        for (ch in text) {
            when {
                isArabicLetter(ch) -> arabic++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
            }
        }
        return when {
            arabic == 0 && latin == 0 -> TextScript.NONE
            latin == 0 -> TextScript.ARABIC
            arabic == 0 -> TextScript.LATIN
            else -> TextScript.MIXED
        }
    }

    private fun isArabicLetter(ch: Char): Boolean =
        Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.ARABIC && Character.isLetter(ch)
}
