package com.quern.app.ui.components

private const val FSI = '\u2068' // Unicode First-Strong Isolate
private const val PDI = '\u2069' // Unicode Pop Directional Isolate

/**
 * Wraps user or metadata text in Unicode First-Strong Isolate controls (U+2068 ... U+2069)
 * so RTL strings such as Arabic episode titles ("الحلقة 4") keep their natural reading order
 * when embedded inside mixed-direction or LTR labels.
 */
fun bidiIsolate(text: String): String {
    if (text.isEmpty()) return text
    if (text.length >= 2 && text.first() == FSI && text.last() == PDI) return text
    return "$FSI$text$PDI"
}
