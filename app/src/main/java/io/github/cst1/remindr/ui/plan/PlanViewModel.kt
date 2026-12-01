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

data class PlanResult(
    val id: Int,
    val title: String,
    val text: String,
    val proposals: List<Proposal> = emptyList(),
    val applied: Set<Int> = emptySet(),
    val error: Boolean = false,
    val context: PlanContext? = null,
)

data class PlanState(
    val results: List<PlanResult> = emptyList(),
    val busy: Boolean = false,
    val ready: Boolean = false,
    val hermes: Boolean = false,
    val backendLabel: String = "",
    val backendShort: String = "your planner",
    val status: String? = null,
    val control: io.github.cst1.remindr.ai.RunControl? = null,
    val quickSchedules: List<io.github.cst1.remindr.domain.QuickSchedule> = emptyList(),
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
                _state.update {
                    it.copy(backendLabel = label, backendShort = short, ready = ready, hermes = s.aiProvider == AiProvider.HERMES, quickSchedules = s.quickSchedules)
                }
            }
        }
    }

    private fun finish(result: PlanResult) {
        _state.update { it.copy(results = (listOf(result) + it.results).take(6), busy = false, status = null, control = null) }
    }

    fun run(request: io.github.cst1.remindr.domain.PlanRequest) {
        if (_state.value.busy) return
        if (!_state.value.ready) {
            finish(PlanResult(nextId++, request.title, "Connect Hermes in settings first, then tap this again.", error = true))
            return
        }
        _state.update { it.copy(busy = true, status = request.title) }
        viewModelScope.launch {
            val result = runCatching { ask(request) }.getOrElse {
                android.util.Log.e("remindr", "Plan", it)
                PlanResult(nextId++, request.title, "Couldn't reach your planner: ${io.github.cst1.remindr.ai.explain(it)}", error = true)
            }
            finish(result)
        }
    }

    private suspend fun ask(request: io.github.cst1.remindr.domain.PlanRequest): PlanResult {
        val settings = c.settings.current()
        val ctx = c.advisor.context(request.prompt, request.days)
        if (settings.aiProvider == AiProvider.HERMES) {
            val hermes = c.smart.hermes(settings).getOrThrow()
            active = hermes
            val r = hermes.sendWithApprovals(
                request.prompt, ctx,
                onControl = { ctl -> _state.update { it.copy(control = ctl) } },
                onStatus = { st -> _state.update { it.copy(status = st) } },
            )
            active = null
            return PlanResult(nextId++, request.title, r.text, r.proposals, context = ctx)
        }
        val advice = c.smart.advise(settings, ctx) ?: error("no answer")
        return PlanResult(nextId++, request.title, advice.summary, advice.proposals, context = ctx)
    }

    private var lastQuick = 0L

    fun runQuick(name: String, token: Long) {
        if (token == lastQuick) return
        lastQuick = token
        viewModelScope.launch {
            val q = c.settings.current().quickSchedules.firstOrNull { it.name == name } ?: return@launch
            run(io.github.cst1.remindr.domain.PlanRequest.Schedule(q, io.github.cst1.remindr.domain.PlanHorizon.TODAY))
        }
    }

    fun dismiss(id: Int) {
        _state.update { s -> s.copy(results = s.results.filterNot { it.id == id }) }
    }

    fun applyAll(id: Int) {
        val r = _state.value.results.firstOrNull { it.id == id } ?: return
        r.proposals.indices.filter { it !in r.applied }.forEach { apply(id, it) }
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
                PlanResult(nextId++, "Travel times", if (n == 0) "No trips to estimate in the next 36 hours." else "Updated travel times for $n trips. Leave-by nudges now use them.")
            }.getOrElse { PlanResult(nextId++, "Travel times", "Couldn't estimate travel: ${io.github.cst1.remindr.ai.explain(it)}", error = true) }
            active = null
            finish(msg)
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
                PlanResult(nextId++, "Hermes tasks", "Synced ${tasks.size} Hermes tasks: $added new to-dos, $closed ticked off.")
            }.getOrElse { PlanResult(nextId++, "Hermes tasks", "Couldn't sync tasks: ${io.github.cst1.remindr.ai.explain(it)}", error = true) }
            active = null
            finish(msg)
        }
    }

    fun apply(resultId: Int, index: Int) {
        val r = _state.value.results.firstOrNull { it.id == resultId } ?: return
        val p = r.proposals.getOrNull(index) ?: return
        val ctx = r.context ?: return
        viewModelScope.launch {
            runCatching { c.advisor.apply(p, ctx) }
            _state.update { s ->
                s.copy(results = s.results.map { if (it.id == resultId) it.copy(applied = it.applied + index) else it })
            }
        }
    }
}
