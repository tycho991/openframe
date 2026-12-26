package io.github.tycho991.openframe.core

/**
 * [text] as one line: every run of control characters (line breaks included) and Unicode line or paragraph
 * separators replaced by one space, then surrounding whitespace removed. For comments, device names and the frame
 * name, whose length rules apply to the result.
 */
fun singleLine(text: String): String {
    val out = StringBuilder(text.length)
    var inControl = false
    for (c in text) {
        if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029') {
            if (!inControl) out.append(' ')
            inControl = true
        } else {
            out.append(c)
            inControl = false
        }
    }
    return out.toString().trim()
}

/** At most [max] UTF-16 units of [this], without the first half of a character cut at the end. */
fun String.takeChars(max: Int): String {
    if (length <= max) return this
    val end = if (max > 0 && Character.isHighSurrogate(this[max - 1])) max - 1 else max
    return substring(0, end)
}
