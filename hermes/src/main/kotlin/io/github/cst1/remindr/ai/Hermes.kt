package io.github.cst1.remindr.ai

import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.PlanRules
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.domain.DayAdvice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class HermesReply(val text: String, val proposals: List<Proposal>)

class HermesClient(baseUrl: String, apiKey: String, private val conversation: String) {
    val runs = HermesRuns(baseUrl, apiKey, conversation)

    private val api = Api(baseUrl, apiKey, Duration.ofMinutes(5))
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    suspend fun sendWithApprovals(
        userText: String,
        ctx: PlanContext,
        onControl: (RunControl?) -> Unit,
        onStatus: (String) -> Unit,
    ): HermesReply {
        val text = try {
            runs.run(input(userText, ctx), INSTRUCTIONS, onControl, onStatus)
        } catch (e: RunsUnsupported) {
            return send(userText, ctx)
        }
        val (prose, proposals) = extract(text)
        return HermesReply(prose, PlanRules.validate(DayAdvice("", proposals), ctx).proposals)
    }

    suspend fun digest(ctx: PlanContext, waking: Boolean): String {
        val ask = listOf(if (waking) BRIEF_WAKING else BRIEF_NOW, "My phone's time zone is ${ZoneId.systemDefault().id}.", BRIEF).joinToString("\n")
        val text = try {
            runs.run(input(ask, ctx), INSTRUCTIONS, {}, {}, unattended = true)
        } catch (e: RunsUnsupported) {
            return send(ask, ctx).text
        }
        return extract(text).first
    }

    suspend fun wake(ctx: PlanContext, day: LocalDate, prepMinutes: Int): Proposal? {
        val ask = buildString {
            appendLine("What time should I wake up on the morning of $day? You decide; my phone sets the alarm to your answer.")
            appendLine("Work it out from my calendar in the context and what you know about my mornings. When my first event is my own morning routine at home (stretching, coffee, breakfast, a workout), I wake up when it starts, not before it. Otherwise leave me about $prepMinutes minutes to get ready, plus real travel time.")
            appendLine("When nothing is planned before noon, pick a time only if my to-dos, habits or sleep make a set wake-up time worth it.")
            append("Reply with one short sentence, then a remindr-plan block holding a single wake item for that morning with a short reason, or no block when I need no alarm. Propose nothing else and change nothing yourself.")
        }
        val proposals = try {
            extract(runs.run(input(ask, ctx), INSTRUCTIONS, {}, {}, unattended = true)).second
        } catch (e: RunsUnsupported) {
            send(ask, ctx).proposals
        }
        return proposals.firstOrNull { it.kind == ProposalKind.WAKE && it.start != null }
    }

    data class Leg(val id: Long, val from: String, val to: String, val arriveBy: LocalDateTime)

    suspend fun travelTimes(legs: List<Leg>, mode: String, onControl: (RunControl?) -> Unit, onStatus: (String) -> Unit): Map<Long, Int> {
        if (legs.isEmpty()) return emptyMap()
        val ask = buildString {
            appendLine("Estimate door-to-door travel time for each leg, preferring $mode, using your routing and public-transport tools (IDFM, TfL, maps) when they cover the area.")
            legs.forEach { appendLine("- ${it.id}: from \"${it.from}\" to \"${it.to}\", arriving by ${it.arriveBy.format(fmt)}") }
            appendLine("Reply with one fenced block tagged remindr-travel:")
            appendLine("```remindr-travel")
            appendLine("{\"legs\": [{\"id\": \"leg id\", \"minutes\": 25}]}")
            appendLine("```")
        }
        val text = runs.run(ask, INSTRUCTIONS, onControl, onStatus)
        val block = TRAVEL.find(text)?.groupValues?.get(1) ?: return emptyMap()
        val root = runCatching { Schemas.mapper.readTree(block) }.getOrNull() ?: return emptyMap()
        return root.path("legs").mapNotNull { l ->
            val id = l.path("id").asText().toLongOrNull() ?: return@mapNotNull null
            val m = l.path("minutes").asInt(-1).takeIf { it in 0..300 } ?: return@mapNotNull null
            id to m
        }.toMap()
    }

    data class RemoteTask(val id: String, val title: String, val status: String, val due: String?)

    suspend fun syncTasks(toCreate: List<String>, onControl: (RunControl?) -> Unit, onStatus: (String) -> Unit): List<RemoteTask> {
        val ask = buildString {
            appendLine("Sync my to-dos between remindr and your kanban board.")
            if (toCreate.isNotEmpty()) {
                appendLine("First create these as kanban tasks assigned to me (skip any that already exist):")
                toCreate.forEach { appendLine("- $it") }
            }
            appendLine("Then reply with every task on my board that isn't archived, as one fenced block tagged remindr-tasks:")
            appendLine("```remindr-tasks")
            appendLine("{\"tasks\": [{\"id\": \"task id\", \"title\": \"title\", \"status\": \"todo|ready|running|blocked|done\", \"due\": \"yyyy-MM-dd or empty\"}]}")
            appendLine("```")
        }
        val text = runs.run(ask, INSTRUCTIONS, onControl, onStatus)
        val block = TASKS.find(text)?.groupValues?.get(1) ?: return emptyList()
        val root = runCatching { Schemas.mapper.readTree(block) }.getOrNull() ?: return emptyList()
        return root.path("tasks").mapNotNull { t ->
            val id = t.path("id").asText().ifBlank { return@mapNotNull null }
            RemoteTask(id, t.path("title").asText().ifBlank { id }, t.path("status").asText().lowercase(), t.path("due").asText().ifBlank { null })
        }
    }

    private fun input(userText: String, ctx: PlanContext) = buildString {
        appendLine("[remindr context — my calendar app, refreshed with this message]")
        append(ctx.render())
        appendLine()
        appendLine("[me]")
        append(userText)
    }

    suspend fun send(userText: String, ctx: PlanContext): HermesReply = withContext(Dispatchers.IO) {
        val input = buildString {
            appendLine("[remindr context — my calendar app, refreshed with this message]")
            append(ctx.render())
            appendLine()
            appendLine("[me]")
            append(userText)
        }
        val response = api.call("POST", "/responses", mapOf("model" to "hermes", "instructions" to INSTRUCTIONS, "conversation" to conversation, "input" to input))
        val text = response.path("output")
            .flatMap { it.path("content") }
            .mapNotNull { it.path("text").asText().ifEmpty { null } }
            .joinToString("\n")
        val (prose, proposals) = extract(text)
        HermesReply(prose, PlanRules.validate(DayAdvice("", proposals), ctx).proposals)
    }

    private fun extract(text: String): Pair<String, List<Proposal>> {
        val block = BLOCK.find(text) ?: return text.trim() to emptyList()
        val prose = text.removeRange(block.range).trim()
        val parsed = Schemas.parse(block.groupValues[1], AdviceOut::class.java)
            ?: return prose to emptyList()
        val proposals = parsed.items.mapNotNull { item ->
            val kind = when (item.kind.lowercase()) {
                "schedule_todo" -> ProposalKind.SCHEDULE_TODO
                "move_event" -> ProposalKind.MOVE_EVENT
                "add_block" -> ProposalKind.ADD_BLOCK
                "bedtime" -> ProposalKind.BEDTIME
                "wake" -> ProposalKind.WAKE
                else -> return@mapNotNull null
            }
            Proposal(
                kind = kind,
                refId = item.refId.toLongOrNull(),
                title = item.title,
                start = item.start.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it.take(16), fmt) }.getOrNull() },
                end = item.end.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it.take(16), fmt) }.getOrNull() },
                reason = item.reason,
                blockType = item.blockType.ifBlank { null },
                calendar = item.calendar.ifBlank { null },
                flex = runCatching { io.github.cst1.remindr.domain.Flex.valueOf(item.flex.trim().uppercase()) }.getOrNull(),
            )
        }
        return prose.ifBlank { parsed.summary } to proposals
    }

    companion object {
        private val TRAVEL = Regex("```remindr-travel\\s*(\\{.*?\\})\\s*```", RegexOption.DOT_MATCHES_ALL)
        private val TASKS = Regex("```remindr-tasks\\s*(\\{.*?\\})\\s*```", RegexOption.DOT_MATCHES_ALL)
        private val BLOCK = Regex("```remindr-plan\\s*(\\{.*?\\})\\s*```", RegexOption.DOT_MATCHES_ALL)

        const val BRIEF_WAKING = "Write my Remindr morning brief. My wake-up alarm is about to ring and the brief shows on my lock screen."
        const val BRIEF_NOW = "Write my Remindr morning brief again. I asked for a fresh one from the app."
        val BRIEF = """
            Keep it brief. Cover these, in this order, and leave a part out when you have nothing real for it:
            - the weather today where I am right now (use what you know of where I am, else my home from the context)
            - anything special in my day: what stands out from my routine, deadlines, things I must not miss
            - anything interesting from the trading world yesterday
            - a few news headlines
            Look these up with your tools. Never invent weather, market moves or news.
            Format for the app: the first line is a headline of at most six words, then at most eight lines, each under 90 characters, one fact per line. Plain text only: no markdown, no bullets, no questions, no plan block. Don't change anything in my calendar or to-dos.
        """.trimIndent()

        val INSTRUCTIONS = """
            This conversation comes from remindr, my calendar, notes and reminders app. Each message starts with a fresh [remindr context] block: my events, open to-dos, energy curve and current energy, sleep, and commute. Treat it as the current truth about my schedule.
            Help me plan and reshuffle my day like a calm planning partner who knows I have ADHD: short replies, concrete times, kind tone.
            When you want to change my schedule, don't edit calendars yourself. End your reply with exactly one fenced block tagged remindr-plan holding JSON, and the app will show each item as a card I can apply:
            ```remindr-plan
            {"summary": "one line", "items": [
              {"kind": "schedule_todo|move_event|add_block|bedtime|wake", "refId": "id from the context or empty", "title": "label", "start": "yyyy-MM-ddTHH:mm", "end": "yyyy-MM-ddTHH:mm or empty", "blockType": "commute|break|focus|meal|wind_down or empty", "calendar": "one of my calendars for new blocks, or empty", "flex": "fixed|flexible|free|background or empty", "reason": "short why"}
            ]}
            ```
            A wake item sets a wake-up alarm on my phone for that time.
            remindr reads tags on the first lines of an event's description: [energy: low|medium|high] and [flex: fixed|flexible|free|background]. Fixed never moves when I rearrange my day; flexible can move a little and shrink; free goes wherever there is room; background (out of office, travel days, "working from") sits behind other events and never blocks them. A block can also lead a group: [group: ID] on the main block and [group: ID secondary] on blocks that follow it, like travel to and from an errand; secondaries move and stay attached when the main block is moved or resized. When you create or edit events in my calendars yourself, put these tags on their own lines at the top of the description, and set flex on blocks you add here with the "flex" field. Commute blocks you propose here are grouped with the event they lead to automatically.
            Only move events marked movable=yes. Match to-dos to my energy curve, account for travel time between places, and lighten the day after a short night. Omit the block when nothing should change.
        """.trimIndent()
    }
}
