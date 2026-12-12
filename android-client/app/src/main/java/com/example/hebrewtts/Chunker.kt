package com.example.hebrewtts

/**
 * Same splitting rules as the desktop client: paragraphs, then sentences,
 * then clauses, and only as a last resort a cut at a space. Never mid-word.
 */
object Chunker {
    private val PARA = Regex("\\n\\s*\\n")
    private val SENTENCE = Regex("(?<=[.!?؟。\\n])\\s+")
    private val CLAUSE = Regex("(?<=[,;:،])\\s+")

    fun split(text: String, maxChars: Int = 300): List<String> {
        val chunks = mutableListOf<String>()
        for (para in text.trim().split(PARA)) {
            val p = para.trim()
            if (p.isEmpty()) continue
            var current = ""
            for (s in p.split(SENTENCE)) {
                val sentence = s.trim()
                if (sentence.isEmpty()) continue
                if (current.length + sentence.length <= maxChars) {
                    current = if (current.isEmpty()) sentence else "$current $sentence"
                } else {
                    if (current.isNotEmpty()) chunks.add(current.trim())
                    if (sentence.length > maxChars) {
                        current = ""
                        for (clause in sentence.split(CLAUSE)) {
                            var c = clause
                            if (current.length + c.length <= maxChars) {
                                current = if (current.isEmpty()) c else "$current $c"
                            } else {
                                if (current.isNotEmpty()) chunks.add(current.trim())
                                while (c.length > maxChars) {
                                    var cut = c.lastIndexOf(' ', maxChars - 1)
                                    if (cut <= 0) cut = maxChars
                                    chunks.add(c.substring(0, cut).trim())
                                    c = c.substring(cut).trim()
                                }
                                current = c
                            }
                        }
                    } else {
                        current = sentence
                    }
                }
            }
            if (current.isNotEmpty()) chunks.add(current.trim())
        }
        return chunks.filter { it.isNotBlank() }
    }
}
