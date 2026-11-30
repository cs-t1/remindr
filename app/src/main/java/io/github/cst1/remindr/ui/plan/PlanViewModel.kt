package io.github.cst1.remindr.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.Proposal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatMessage(
    val id: Int,
    val fromUser: Boolean,
    val text: String,
    val proposals: List<Proposal> = emptyList(),
    val applied: Set<Int> = emptySet(),
    val error: Boolean = false,
    val context: PlanContext? = null,
)

data class PlanState(
    val messages: List<ChatMessage> = emptyList(),
    val busy: Boolean = false,
    val ready: Boolean = false,
    val backendLabel: String = "",
    val backendShort: String = "your planner",
)

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(PlanState())
    val state: StateFlow<PlanState> = _state
    private var nextId = 0

    init {
        viewModelScope.launch {
            c.settings.settings.collect { s ->
                val (label, short, ready) = when (s.aiProvider) {
                    AiProvider.HERMES -> Triple("Hermes · ${s.hermesConversation}", "Hermes", s.hermesUrl.isNotBlank())
                    AiProvider.OFF -> Triple("No assistant connected", "your planner", false)
                    else -> Triple(s.aiProvider.label, s.aiProvider.label.substringBefore(' '), true)
                }
                _state.update { it.copy(backendLabel = label, backendShort = short, ready = ready) }
            }
        }
    }

    fun send(text: String) {
        if (text.isBlank() || _state.value.busy) return
        val user = ChatMessage(nextId++, true, text.trim())
        _state.update { it.copy(messages = it.messages + user, busy = true) }
        viewModelScope.launch {
            val reply = runCatching { ask(text.trim()) }.getOrElse {
                android.util.Log.e("remindr", "Plan", it)
                ChatMessage(nextId++, false, "Couldn't reach your planner: ${io.github.cst1.remindr.ai.explain(it)}", error = true)
            }
            _state.update { it.copy(messages = it.messages + reply, busy = false) }
        }
    }

    private suspend fun ask(text: String): ChatMessage {
        val settings = c.settings.current()
        val ctx = c.advisor.context(text)
        if (settings.aiProvider == AiProvider.HERMES) {
            val hermes = c.smart.hermes(settings).getOrThrow()
            val r = hermes.send(text, ctx)
            return ChatMessage(nextId++, false, r.text.ifBlank { "Done." }, r.proposals, context = ctx)
        }
        val advice = c.smart.advise(settings, ctx) ?: error("no answer")
        val body = advice.summary.ifBlank { if (advice.proposals.isEmpty()) "Your day already works. Nothing to change." else "Here's what I'd change:" }
        return ChatMessage(nextId++, false, body, advice.proposals, context = ctx)
    }

    fun apply(messageId: Int, index: Int) {
        val m = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        val p = m.proposals.getOrNull(index) ?: return
        val ctx = m.context ?: return
        viewModelScope.launch {
            runCatching { c.advisor.apply(p, ctx) }
            _state.update { s ->
                s.copy(messages = s.messages.map { if (it.id == messageId) it.copy(applied = it.applied + index) else it })
            }
        }
    }
}
