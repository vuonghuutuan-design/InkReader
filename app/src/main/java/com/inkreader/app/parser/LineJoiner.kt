package com.inkreader.app.parser

/**
 * Joins single hard line breaks inside legacy PRC/MOBI/AZW3/EPUB paragraphs while preserving
 * real paragraph boundaries, dialogue dashes, and sentence-ending line breaks.
 */
object LineJoiner {
    fun joinBrokenLines(raw: String): String {
        if (!raw.contains('\n') && !raw.contains('\r')) return raw
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        if (lines.size <= 1) return normalized

        val out = StringBuilder(normalized.length)
        for (lineRaw in lines) {
            val line = lineRaw.trim()
            if (line.isEmpty()) {
                if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
                continue
            }
            if (out.isEmpty() || out.endsWith("\n")) {
                out.append(line)
                continue
            }
            val prevChar = out.last()
            val firstChar = line.first()
            val looksLikeSentenceEnd = prevChar in ".!?…:;\"'”’»)"
            val looksLikeDialogueOrList = firstChar in "-–—•*" ||
                line.startsWith("\"") || line.startsWith("“")
            if (looksLikeSentenceEnd || looksLikeDialogueOrList) {
                out.append('\n').append(line)
            } else {
                out.append(' ').append(line)
            }
        }
        return out.toString()
    }
}
