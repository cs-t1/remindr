package io.github.cst1.remindr.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.cst1.remindr.ai.HermesClient
import io.github.cst1.remindr.ai.RunControl
import io.github.cst1.remindr.ai.explain
import io.github.cst1.remindr.ai.normalizeBaseUrl
import io.github.cst1.remindr.desktop.caldav.CalDav
import io.github.cst1.remindr.desktop.caldav.CalDavException
import io.github.cst1.remindr.desktop.caldav.Ics
import io.github.cst1.remindr.domain.Block
import io.github.cst1.remindr.domain.Commute
import io.github.cst1.remindr.domain.DayChecks
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyCurve
import io.github.cst1.remindr.domain.EnergyMarker
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.PlanEvent
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.domain.parse.ParsedEntry
import io.github.cst1.remindr.domain.parse.QuickParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class DEvent(
    val key: String,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val location: String?,
    val notes: String?,
    val energy: Energy?,
    val color: Int,
    val calendar: CalDav.Calendar,
    val href: String,
    val etag: String?,
    val recurring: Boolean,
    val originalStart: LocalDateTime? = null,
) {
    fun on(day: LocalDate): Boolean {
        val from = day.atStartOfDay()
        val to = day.plusDays(1).atStartOfDay()
        return if (allDay) start < to && end > from else start < to && (end > from || start == from)
    }
}

data class ChatMsg(val fromUser: Boolean, val text: String, val proposals: List<Proposal> = emptyList(), val applied: Set<Int> = emptySet())

class Store(private val scope: CoroutineScope) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    var config by mutableStateOf(ConfigStore.load())
        private set
    var calendars by mutableStateOf<List<CalDav.Calendar>>(emptyList())
        private set
    var events by mutableStateOf<List<DEvent>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var lastSync by mutableStateOf<LocalDateTime?>(null)
        private set
    var toast by mutableStateOf<String?>(null)

    val chat = mutableStateListOf<ChatMsg>()
    var thinking by mutableStateOf(false)
        private set
    var runStatus by mutableStateOf<String?>(null)
        private set
    var control by mutableStateOf<RunControl?>(null)
        private set

    private var planIds: Map<Long, DEvent> = emptyMap()
    private var hermes: HermesClient? = null

    val visible: List<DEvent> get() = events.filter { it.calendar.url !in config.hiddenCalendars }
    val writable: List<CalDav.Calendar> get() = calendars.filter { it.writable }

    private fun dav(c: Config = config): CalDav? = if (c.davReady) CalDav(c.davUrl, c.davUser, c.davPassword) else null

    fun save(c: Config) {
        val davChanged = c.davUrl != config.davUrl || c.davUser != config.davUser || c.davPassword != config.davPassword
        val hermesChanged = c.hermesUrl != config.hermesUrl || c.hermesKey != config.hermesKey || c.hermesConversation != config.hermesConversation
        config = c
        runCatching { ConfigStore.save(c) }.onFailure { toast = "Couldn't save settings: ${it.message}" }
        if (hermesChanged) hermes = null
        if (davChanged) refresh()
    }

    fun refresh() {
        val d = dav() ?: return
        if (loading) return
        scope.launch {
            loading = true
            runCatching {
                val cals = d.discover()
                val from = LocalDate.now().minusDays(PAST_DAYS).atStartOfDay(zone).toInstant()
                val to = LocalDate.now().plusDays(FUTURE_DAYS).atStartOfDay(zone).toInstant()
                val evs = coroutineScope {
                    cals.map { cal -> async { runCatching { d.events(cal, from, to, zone) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
                }
                cals to evs
            }.onSuccess { (cals, evs) ->
                calendars = cals
                events = evs.map { it.toDesktop() }.distinctBy { it.key }.sortedWith(compareBy({ it.start }, { it.end }))
                error = null
                lastSync = LocalDateTime.now()
                if (config.defaultCalendar.isBlank() || cals.none { it.url == config.defaultCalendar && it.writable }) {
                    val w = cals.filter { it.writable }
                    val pick = PREFERRED_DEFAULTS.firstNotNullOfOrNull { n -> w.firstOrNull { it.name.equals(n, true) } } ?: w.firstOrNull()
                    pick?.let { save(config.copy(defaultCalendar = it.url)) }
                }
            }.onFailure { error = message(it) }
            loading = false
        }
    }

    suspend fun testCalendars(c: Config): String {
        val d = runCatching { dav(c) }.getOrElse { return message(it) } ?: return "Fill in the URL, username and app password"
        return runCatching { d.discover() }.fold(
            { cals -> if (cals.isEmpty()) "Signed in, but found no calendars" else "Found ${cals.size} calendar${if (cals.size == 1) "" else "s"} ✓" },
            { message(it) },
        )
    }

    suspend fun testHermes(c: Config): String = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(c.hermesUrl, requireV1 = true) ?: return@withContext "Enter a valid URL first"
        if (c.hermesKey.isBlank()) return@withContext "Paste the API key first"
        val req = HttpRequest.newBuilder(URI("$base/models"))
            .header("Authorization", "Bearer ${c.hermesKey}")
            .timeout(Duration.ofSeconds(8))
            .GET()
            .build()
        val host = URI(base).host
        runCatching { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build().send(req, HttpResponse.BodyHandlers.discarding()).statusCode() }
            .fold(
                {
                    when (it) {
                        200 -> "Connected ✓"
                        401, 403 -> "Reached $host, but the key was rejected"
                        404 -> "Reached $host, but no API at this path. Does the URL end in /v1?"
                        else -> "Reached $host: HTTP $it"
                    }
                },
                { explain(it) },
            )
    }

    fun parse(text: String): ParsedEntry = QuickParser(config.dayFirstDates).parse(text, LocalDateTime.now())

    fun calendarFor(name: String?): CalDav.Calendar? {
        val w = writable
        name?.takeIf { it.isNotBlank() }?.let { n ->
            (w.firstOrNull { it.name.equals(n, true) } ?: w.firstOrNull { it.name.contains(n, true) })?.let { return it }
        }
        return w.firstOrNull { it.url == config.defaultCalendar } ?: w.firstOrNull()
    }

    fun calendarFor(p: ParsedEntry): CalDav.Calendar? =
        calendarFor(p.calendar ?: p.tags.firstOrNull { t -> writable.any { it.name.replace(" ", "").equals(t, true) } }
            ?.let { t -> writable.first { it.name.replace(" ", "").equals(t, true) }.name })

    fun add(text: String, onAdded: () -> Unit) {
        val p = parse(text)
        val start = p.start ?: run {
            toast = "Add a day or time, like \"fri 3pm\" or \"tomorrow\""
            return
        }
        val cal = calendarFor(p) ?: run {
            toast = "Connect a calendar in Settings first"
            return
        }
        val end = p.end ?: if (p.allDay) start.plusDays(1) else start.plusMinutes((p.durationMinutes ?: 60).toLong())
        create(cal, p.title, start, end, p.allDay, p.location, p.energy, p.repeat.rrule()) {
            toast = "Added to ${cal.name}"
            onAdded()
        }
    }

    private fun create(
        cal: CalDav.Calendar,
        title: String,
        start: LocalDateTime,
        end: LocalDateTime,
        allDay: Boolean,
        location: String?,
        energy: Energy?,
        rrule: String?,
        done: () -> Unit,
    ) {
        val d = dav() ?: return
        scope.launch {
            runCatching {
                d.create(cal) { uid ->
                    Ics.create(uid, title, start, end, allDay, zone, location, EnergyMarker.write(null, energy).ifBlank { null }, rrule)
                }
            }.onSuccess {
                done()
                refresh()
            }.onFailure { toast = message(it) }
        }
    }

    fun delete(e: DEvent) {
        val d = dav() ?: return
        scope.launch {
            runCatching {
                if (e.recurring) {
                    val (raw, etag) = d.fetch(e.href)
                    d.update(e.href, Ics.cancelOccurrence(raw, e.originalStart ?: e.start, zone), etag ?: e.etag)
                } else {
                    d.delete(e.href, e.etag)
                }
            }
                .onSuccess {
                    toast = "Deleted ${e.title}"
                    refresh()
                }
                .onFailure { toast = message(it) }
        }
    }

    fun send(text: String) {
        val cfg = config
        if (!cfg.hermesReady) {
            toast = "Add your Hermes URL and key in Settings"
            return
        }
        val base = normalizeBaseUrl(cfg.hermesUrl, requireV1 = true) ?: run {
            toast = "The Hermes URL isn't valid"
            return
        }
        val client = hermes ?: HermesClient(base, cfg.hermesKey, cfg.hermesConversation).also { hermes = it }
        chat += ChatMsg(true, text)
        thinking = true
        scope.launch {
            val ctx = planContext()
            runCatching { client.sendWithApprovals(text, ctx, onControl = { control = it }, onStatus = { runStatus = it }) }
                .onSuccess { r ->
                    val prose = r.text.ifBlank { if (r.proposals.isEmpty()) "(no answer)" else "Here's what I'd change:" }
                    chat += ChatMsg(false, prose, r.proposals)
                }
                .onFailure { chat += ChatMsg(false, "Couldn't reach Hermes: ${explain(it)}") }
            thinking = false
            runStatus = null
            control = null
        }
    }

    fun answer(choice: String) {
        val c = control ?: return
        val h = hermes ?: return
        control = null
        scope.launch {
            runCatching { if (c.kind == "clarify") h.runs.clarify(c, choice) else h.runs.approve(c, choice) }
                .onFailure { toast = explain(it) }
        }
    }

    private fun planContext(): PlanContext {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val horizon = today.plusDays(PLAN_DAYS).atStartOfDay()
        val evs = visible.filter { !it.allDay && it.end.isAfter(today.atStartOfDay()) && it.start.isBefore(horizon) }
        val ids = evs.mapIndexed { i, e -> (i + 1).toLong() to e }.toMap()
        planIds = ids
        val blocks = evs.map { Block(it.title, it.start, it.end, it.energy) }
        return PlanContext(
            now = now,
            events = ids.map { (id, e) -> PlanEvent(id, e.title, e.start, e.end, e.location, e.energy, movable = e.calendar.writable) },
            todos = emptyList(),
            currentEnergy = EnergyCurve.DEFAULT.levelAt(now.hour),
            curve = EnergyCurve.DEFAULT,
            lastSleep = null,
            recentSleep = emptyList(),
            commute = Commute(),
            userNote = "",
            calendars = writable.map { it.name },
            warnings = DayChecks.overload(today, blocks, EnergyCurve.DEFAULT, null),
        )
    }

    fun apply(msgIndex: Int, index: Int) {
        val msg = chat.getOrNull(msgIndex) ?: return
        val p = msg.proposals.getOrNull(index) ?: return
        val d = dav() ?: run {
            toast = "Connect a calendar in Settings first"
            return
        }
        scope.launch {
            runCatching {
                when (p.kind) {
                    ProposalKind.MOVE_EVENT -> {
                        val e = p.refId?.let { planIds[it] } ?: throw CalDavException("That event isn't in view any more")
                        val start = p.start ?: throw CalDavException("Hermes gave no new time")
                        val end = p.end ?: start.plus(Duration.between(e.start, e.end))
                        val (raw, etag) = d.fetch(e.href)
                        val body = if (e.recurring) Ics.moveOccurrence(raw, e.originalStart ?: e.start, start, end, zone) else Ics.retime(raw, start, end, zone)
                        d.update(e.href, body, etag ?: e.etag)
                        "Moved ${e.title}"
                    }
                    else -> {
                        val start = p.start ?: throw CalDavException("Hermes gave no time")
                        val end = p.end ?: start.plusMinutes(if (p.kind == ProposalKind.WAKE) 5 else 30)
                        val cal = (if (p.kind == ProposalKind.WAKE) writable.firstOrNull { it.name.equals("Alarms", true) } else null)
                            ?: calendarFor(p.calendar)
                            ?: throw CalDavException("No calendar you can write to")
                        val title = when (p.kind) {
                            ProposalKind.WAKE -> "⏰ Wake up"
                            ProposalKind.BEDTIME -> p.title.ifBlank { "Bedtime" }
                            else -> p.title
                        }
                        d.create(cal) { uid -> Ics.create(uid, title, start, end, false, zone) }
                        "Added $title to ${cal.name}"
                    }
                }
            }.onSuccess {
                toast = it
                val i = chat.indexOf(msg)
                if (i >= 0) chat[i] = msg.copy(applied = msg.applied + index)
                refresh()
            }.onFailure { toast = message(it) }
        }
    }

    private fun CalDav.Event.toDesktop() = DEvent(
        key = "$href#${ics.start}",
        title = ics.summary,
        start = ics.start,
        end = ics.end,
        allDay = ics.allDay,
        location = ics.location,
        notes = ics.description?.let { EnergyMarker.write(it, null) }?.ifBlank { null },
        energy = EnergyMarker.read(ics.description),
        color = calendar.color ?: DEFAULT_COLOR,
        calendar = calendar,
        href = href,
        etag = etag,
        recurring = ics.recurring,
        originalStart = ics.originalStart ?: ics.start.takeIf { ics.recurring },
    )

    companion object {
        const val PAST_DAYS = 7L
        const val FUTURE_DAYS = 60L
        const val PLAN_DAYS = 2L
        const val DEFAULT_COLOR = 0xFF5B4FC4.toInt()
        private val PREFERRED_DEFAULTS = listOf("Personal", "Calendar", "Default", "Home")

        fun message(e: Throwable): String {
            val chain = generateSequence(e) { it.cause }.take(8).toList()
            chain.firstNotNullOfOrNull { it as? CalDavException }?.let { return it.message ?: "Calendar error" }
            if (chain.any { it is java.net.UnknownHostException }) return "Can't find that server. Check the URL and your connection"
            if (chain.any { it is java.net.ConnectException }) return "Can't connect to the server"
            if (chain.any { it is java.net.http.HttpTimeoutException }) return "The server took too long to answer"
            return explain(e)
        }
    }
}
