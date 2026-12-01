package io.github.cst1.remindr.domain

data class DayDigest(val head: String, val lines: List<String>) {
    val body: String get() = lines.joinToString("\n")

    companion object {
        const val MAX_LINES = 8

        private val fence = Regex("```.*?(```|$)", RegexOption.DOT_MATCHES_ALL)
        private val marker = Regex("""^(#+\s+|[-*•–]\s+|\d+[.)]\s+)""")
        private val emphasis = Regex("""(\*\*|__|`)""")

        fun parse(text: String): DayDigest? {
            val lines = text.replace(fence, "").lines()
                .map { it.trim().replace(marker, "").replace(emphasis, "").trim() }
                .filter { it.isNotEmpty() }
            val head = lines.firstOrNull() ?: return null
            return DayDigest(head.trimEnd(':'), lines.drop(1).take(MAX_LINES))
        }
    }
}
