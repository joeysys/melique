package com.hiwtata.melique.data

fun looksLikeAccompaniment(title: String, fileName: String): Boolean {
    return isAccompanimentText(title) || isAccompanimentText(fileName)
}

fun accompanimentFileName(path: String?): String {
    if (path.isNullOrBlank()) return ""
    return path.substringAfterLast('/').substringAfterLast('\\')
}

private val cjkTokens = listOf("伴奏", "消音", "无人声", "カラオケ", "オフボーカル", "インスト", "반주")

private val latinPattern = Regex(
    """(?<![a-z0-9])(?:instrumental|karaoke|off[\s-]?vocal|backing\s+track|no\s+vocal|minus\s+one|inst)(?![a-z0-9])""",
)

private fun isAccompanimentText(raw: String): Boolean {
    if (raw.isEmpty()) return false
    val folded = foldWidth(raw)
    if (cjkTokens.any { it in folded }) return true
    return latinPattern.containsMatchIn(folded)
}

private fun foldWidth(raw: String): String = buildString(raw.length) {
    for (ch in raw) {
        val mapped = when {
            ch in '\uFF01'..'\uFF5E' -> ch - 0xFEE0
            ch == '　' -> ' '
            else -> ch
        }
        append(mapped.lowercaseChar())
    }
}
