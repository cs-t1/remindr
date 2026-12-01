package io.github.cst1.remindr.ui.common

enum class PillTint(val light: Long, val onLight: Long, val dark: Long, val onDark: Long) {
    PEACH(0xFFFFE3D3, 0xFF6B3A1F, 0xFF4A2E22, 0xFFFFD9C4),
    MINT(0xFFD5F5E3, 0xFF1F5A3A, 0xFF1F3A2C, 0xFFC4F0D8),
    LAVENDER(0xFFE9E5FF, 0xFF3A2F8A, 0xFF2E2A55, 0xFFDCD6FF),
    SKY(0xFFDCEEFF, 0xFF1F4A7A, 0xFF1E3550, 0xFFCFE4FF),
    BUTTER(0xFFFFF0C2, 0xFF6B4D00, 0xFF4A3A10, 0xFFFFE08A),
    ROSE(0xFFFFDDE8, 0xFF7A1F45, 0xFF4F2233, 0xFFFFD0E0),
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
