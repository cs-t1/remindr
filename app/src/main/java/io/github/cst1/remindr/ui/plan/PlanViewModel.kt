package io.github.cst1.remindr.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.Proposal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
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
    val status: String? = null,
    val control: io.github.cst1.remindr.ai.RunControl? = null,
)

class PlanViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(PlanState())
    val state: StateFlow<PlanState> = _state
    private var nextId = 0
    private var active: io.github.cst1.remindr.ai.HermesClient? = null

    fun answer(choice: String? = null, reply: String? = null) {
        val ctl = _state.value.control ?: return
        val h = active ?: return
        _state.update { it.copy(control = null, status = "Sending…") }
        viewModelScope.launch {
            runCatching {
                if (ctl.kind == "clarify") h.runs.clarify(ctl, reply.orEmpty()) else h.runs.approve(ctl, choice ?: "deny")
            }.onFailure { e -> _state.update { it.copy(status = "Couldn't answer: ${e.message}") } }
        }
    }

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
            _state.update { it.copy(messages = it.messages + reply, busy = false, status = null, control = null) }
        }
    }

    private suspend fun ask(text: String): ChatMessage {
        val settings = c.settings.current()
        val ctx = c.advisor.context(text)
        if (settings.aiProvider == AiProvider.HERMES) {
            val hermes = c.smart.hermes(settings).getOrThrow()
            active = hermes
            val r = hermes.sendWithApprovals(
                text, ctx,
                onControl = { ctl -> _state.update { it.copy(control = ctl) } },
                onStatus = { st -> _state.update { it.copy(status = st) } },
            )
            active = null
            return ChatMessage(nextId++, false, r.text.ifBlank { "Done." }, r.proposals, context = ctx)
        }
        val advice = c.smart.advise(settings, ctx) ?: error("no answer")
        val body = advice.summary.ifBlank { if (advice.proposals.isEmpty()) "Your day already works. Nothing to change." else "Here's what I'd change:" }
        return ChatMessage(nextId++, false, body, advice.proposals, context = ctx)
    }

    fun refreshTravel() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, status = "estimating travel") }
        viewModelScope.launch {
            val msg = runCatching {
                active = c.smart.hermes(c.settings.current()).getOrThrow()
                val n = c.advisor.refreshTravel(
                    onControl = { ctl -> _state.update { it.copy(control = ctl) } },
                    onStatus = { st -> _state.update { it.copy(status = st) } },
                )
                ChatMessage(nextId++, false, if (n == 0) "No trips to estimate in the next 36 hours." else "Updated travel times for $n trips. Leave-by nudges now use them.")
            }.getOrElse { ChatMessage(nextId++, false, "Couldn't estimate travel: ${io.github.cst1.remindr.ai.explain(it)}", error = true) }
            active = null
            _state.update { it.copy(messages = it.messages + msg, busy = false, status = null, control = null) }
        }
    }

    fun syncTasks() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, status = "syncing tasks") }
        viewModelScope.launch {
            val msg = runCatching {
                val hermes = c.smart.hermes(c.settings.current()).getOrThrow()
                active = hermes
                val toCreate = c.reminders.open().first().filter { "hermes" in it.tags.split(',') }.map { it.title }
                val tasks = hermes.syncTasks(
                    toCreate,
                    onControl = { ctl -> _state.update { it.copy(control = ctl) } },
                    onStatus = { st -> _state.update { it.copy(status = st) } },
                )
                val (added, closed) = c.actions.applyHermesTasks(tasks)
                ChatMessage(nextId++, false, "Synced ${tasks.size} Hermes tasks: $added new to-dos, $closed ticked off.")
            }.getOrElse { ChatMessage(nextId++, false, "Couldn't sync tasks: ${io.github.cst1.remindr.ai.explain(it)}", error = true) }
            active = null
            _state.update { it.copy(messages = it.messages + msg, busy = false, status = null, control = null) }
        }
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
