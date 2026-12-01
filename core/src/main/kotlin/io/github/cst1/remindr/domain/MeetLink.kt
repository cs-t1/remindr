package io.github.cst1.remindr.domain

object MeetLink {
    private val pattern = Regex("""(?:https?://)?meet\.google\.com/(?:lookup/[A-Za-z0-9_-]+|[a-z]{3}-[a-z]{4}-[a-z]{3})(?:\?[^\s<>"')\]]*)?""", RegexOption.IGNORE_CASE)

    fun find(vararg texts: String?): String? = texts.firstNotNullOfOrNull { t ->
        t?.let { pattern.find(it)?.value }?.let { if (it.startsWith("http", ignoreCase = true)) it else "https://$it" }
    }
}
