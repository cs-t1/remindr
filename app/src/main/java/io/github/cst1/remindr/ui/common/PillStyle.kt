package io.github.cst1.remindr.ui.common

enum class PillTint(val light: Long, val onLight: Long, val dark: Long, val onDark: Long) {
    PEACH(0xFFFFD2B8, 0xFF5E2A0C, 0xFF5A2F1C, 0xFFFFD9C4),
    MINT(0xFFBFF0D4, 0xFF0F4A2C, 0xFF1C4532, 0xFFC4F0D8),
    LAVENDER(0xFFDCD4FF, 0xFF2B1F85, 0xFF37307A, 0xFFDCD6FF),
    SKY(0xFFC6E2FF, 0xFF0F3B6E, 0xFF1D3F66, 0xFFCFE4FF),
    BUTTER(0xFFFFE594, 0xFF5A4000, 0xFF574410, 0xFFFFE08A),
    ROSE(0xFFFFC9DA, 0xFF6E1238, 0xFF5E2540, 0xFFFFD0E0),
}

fun emojiFor(name: String): String {
    val n = name.lowercase()
    return when {
        listOf("admin", "email", "mail", "inbox", "paper").any { it in n } -> "🗂️"
        listOf("sport", "gym", "run", "climb", "swim", "yoga", "bike", "workout").any { it in n } -> "🏃"
        listOf("deep", "focus", "write", "code").any { it in n } -> "🎧"
        listOf("walk", "outside", "fresh air").any { it in n } -> "🚶"
        listOf("read", "book", "study", "learn").any { it in n } -> "📖"
        listOf("call", "phone").any { it in n } -> "📞"
        listOf("clean", "chore", "house", "laundry").any { it in n } -> "🧺"
        listOf("cook", "meal", "lunch", "dinner").any { it in n } -> "🍳"
        listOf("break", "rest", "nap", "meditat").any { it in n } -> "🌿"
        else -> "✨"
    }
}
