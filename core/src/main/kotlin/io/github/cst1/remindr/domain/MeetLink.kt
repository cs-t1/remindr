package io.github.cst1.remindr.domain

object MeetLink {
    private val pattern = Regex("""(?:https?://)?meet\.google\.com/(?:lookup/[A-Za-z0-9_-]+|[a-z]{3}-[a-z]{4}-[a-z]{3})(?:\?[^\s<>"')\]]*)?""", RegexOption.IGNORE_CASE)

    private const val RULE = """^[ \t]*(?=[-:~]*~)(?=[-:~]*:)[-:~]{20,}[ \t]*$"""
    private val lines = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
    private val inviteBlock = Regex("$RULE.*?$RULE\\n?", lines)
    private val openBlock = Regex("$RULE.*", lines)

    fun stripInvite(text: String?): String? {
        text ?: return null
        var out = inviteBlock.replace(text, "")
        openBlock.find(out)?.takeIf { pattern.containsMatchIn(it.value) }?.let { out = out.removeRange(it.range) }
        return out.trim().ifEmpty { null }
    }

    fun find(vararg texts: String?): String? = texts.firstNotNullOfOrNull { t ->
        t?.let { pattern.find(it)?.value }?.let { if (it.startsWith("http", ignoreCase = true)) it else "https://$it" }
    }
}
