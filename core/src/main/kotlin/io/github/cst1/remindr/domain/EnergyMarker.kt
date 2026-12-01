package io.github.cst1.remindr.domain

object EnergyMarker {
    const val PROPERTY = "remindr:energy"
    private val regex = Regex("^\\[energy: (low|medium|high)\\]\\s*\\n?", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun read(description: String?): Energy? = description?.let { regex.find(it) }?.groupValues?.get(1)?.let {
        when (it.lowercase()) {
            "low" -> Energy.LOW
            "medium" -> Energy.MEDIUM
            else -> Energy.HIGH
        }
    }

    fun write(description: String?, energy: Energy?): String {
        val stripped = description?.replace(regex, "")?.trim().orEmpty()
        if (energy == null) return stripped
        val marker = "[energy: ${energy.name.lowercase()}]"
        return if (stripped.isEmpty()) marker else "$marker\n$stripped"
    }
}
