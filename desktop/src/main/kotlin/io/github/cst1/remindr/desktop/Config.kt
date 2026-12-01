package io.github.cst1.remindr.desktop

import io.github.cst1.remindr.ai.Schemas
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

data class Config(
    val davUrl: String = "",
    val davUser: String = "",
    val davPassword: String = "",
    val defaultCalendar: String = "",
    val hiddenCalendars: Set<String> = emptySet(),
    val hermesUrl: String = "",
    val hermesKey: String = "",
    val hermesConversation: String = "remindr-planning",
    val dayFirstDates: Boolean = true,
    val leadMinutes: Int = 5,
) {
    val davReady: Boolean get() = davUrl.isNotBlank() && davUser.isNotBlank() && davPassword.isNotBlank()
    val hermesReady: Boolean get() = hermesUrl.isNotBlank() && hermesKey.isNotBlank()
}

object ConfigStore {
    val dir: Path = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let { Path.of(it, "remindr") }
        ?: Path.of(System.getProperty("user.home"), ".config", "remindr")
    private val file: Path = dir.resolve("config.json")

    fun load(): Config {
        if (!Files.exists(file)) return Config()
        val m = runCatching { Schemas.mapper.readValue(file.toFile(), Map::class.java) }.getOrNull() ?: return Config()
        fun str(k: String, d: String = "") = (m[k] as? String) ?: d
        return Config(
            davUrl = str("davUrl"),
            davUser = str("davUser"),
            davPassword = str("davPassword"),
            defaultCalendar = str("defaultCalendar"),
            hiddenCalendars = (m["hiddenCalendars"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet(),
            hermesUrl = str("hermesUrl"),
            hermesKey = str("hermesKey"),
            hermesConversation = str("hermesConversation", "remindr-planning"),
            dayFirstDates = (m["dayFirstDates"] as? Boolean) ?: true,
            leadMinutes = (m["leadMinutes"] as? Number)?.toInt() ?: 5,
        )
    }

    fun save(c: Config) {
        Files.createDirectories(dir)
        val tmp = Files.createTempFile(dir, "config", ".json")
        runCatching { Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------")) }
        val m = linkedMapOf(
            "davUrl" to c.davUrl,
            "davUser" to c.davUser,
            "davPassword" to c.davPassword,
            "defaultCalendar" to c.defaultCalendar,
            "hiddenCalendars" to c.hiddenCalendars.sorted(),
            "hermesUrl" to c.hermesUrl,
            "hermesKey" to c.hermesKey,
            "hermesConversation" to c.hermesConversation,
            "dayFirstDates" to c.dayFirstDates,
            "leadMinutes" to c.leadMinutes,
        )
        Schemas.mapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), m)
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
