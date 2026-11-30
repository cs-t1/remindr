package io.github.cst1.remindr.ui

import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.parse.ParsedEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

class QuickAdd(private val c: AppContainer, private val scope: CoroutineScope, private val onMessage: (String) -> Unit) {
    val text = MutableStateFlow("")
    val preview = MutableStateFlow<ParsedEntry?>(null)
    val busy = MutableStateFlow(false)
    val aiAvailable: StateFlow<Boolean> = c.settings.settings.map { it.aiProvider != AiProvider.OFF }
        .stateIn(scope, SharingStarted.Eagerly, false)
    private var aiParsed: ParsedEntry? = null

    fun onText(value: String) {
        text.value = value
        aiParsed = null
        scope.launch {
            preview.value = if (value.isBlank()) null else c.parser().parse(value, LocalDateTime.now())
        }
    }

    fun ai() {
        val value = text.value.ifBlank { return }
        scope.launch {
            busy.value = true
            val parsed = c.smart.parse(c.settings.current(), value, LocalDateTime.now(), ZoneId.systemDefault(), c.calendar.writableNames())
            busy.value = false
            if (parsed == null) {
                onMessage("Couldn't reach your AI model. The on-device parse is still here.")
            } else {
                aiParsed = parsed
                preview.value = parsed
            }
        }
    }

    fun submit(calendarId: Long? = null) {
        val value = text.value.ifBlank { return }
        scope.launch {
            busy.value = true
            val entry = aiParsed ?: c.parser().parse(value, LocalDateTime.now())
            val msg = runCatching { c.actions.create(entry, calendarId) }.getOrElse { "Couldn't save: ${it.message}" }
            busy.value = false
            text.value = ""
            preview.value = null
            aiParsed = null
            onMessage(msg)
        }
    }
}
