package io.github.cst1.remindr.ai

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.models.responses.ResponseCreateParams
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.PlanRules
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.domain.DayAdvice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class HermesReply(val text: String, val proposals: List<Proposal>)

class HermesClient(baseUrl: String, apiKey: String, private val conversation: String) {
    private val client: OpenAIClient = OpenAIOkHttpClient.builder()
        .baseUrl(baseUrl.trimEnd('/').let { if (it.endsWith("/v1")) it else "$it/v1" })
        .apiKey(apiKey)
        .timeout(Duration.ofMinutes(5))
        .build()
    private val mapper = ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    suspend fun send(userText: String, ctx: PlanContext): HermesReply = withContext(Dispatchers.IO) {
        val input = buildString {
            appendLine("[remindr context — my calendar app, refreshed with this message]")
            append(ctx.render())
            appendLine()
            appendLine("[me]")
            append(userText)
        }
        val params = ResponseCreateParams.builder()
            .model("hermes")
            .instructions(INSTRUCTIONS)
            .conversation(conversation)
            .input(input)
            .build()
        val response = client.responses().create(params)
        val text = response.output().asSequence()
            .mapNotNull { it.message().orElse(null) }
            .flatMap { it.content().asSequence() }
            .mapNotNull { it.outputText().orElse(null)?.text() }
            .joinToString("\n")
        val (prose, proposals) = extract(text)
        HermesReply(prose, PlanRules.validate(DayAdvice("", proposals), ctx).proposals)
    }

    private fun extract(text: String): Pair<String, List<Proposal>> {
        val block = BLOCK.find(text) ?: return text.trim() to emptyList()
        val prose = text.removeRange(block.range).trim()
        val parsed = runCatching { mapper.readValue(block.groupValues[1], AdviceOut::class.java) }.getOrNull()
            ?: return prose to emptyList()
        val proposals = parsed.items.mapNotNull { item ->
            val kind = when (item.kind.lowercase()) {
                "schedule_todo" -> ProposalKind.SCHEDULE_TODO
                "move_event" -> ProposalKind.MOVE_EVENT
                "add_block" -> ProposalKind.ADD_BLOCK
                "bedtime" -> ProposalKind.BEDTIME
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
            )
        }
        return prose.ifBlank { parsed.summary } to proposals
    }

    companion object {
        private val BLOCK = Regex("```remindr-plan\\s*(\\{.*?})\\s*```", RegexOption.DOT_MATCHES_ALL)

        val INSTRUCTIONS = """
            This conversation comes from remindr, my calendar, notes and reminders app. Each message starts with a fresh [remindr context] block: my events, open to-dos, energy curve and current energy, sleep, and commute. Treat it as the current truth about my schedule.
            Help me plan and reshuffle my day like a calm planning partner who knows I have ADHD: short replies, concrete times, kind tone.
            When you want to change my schedule, don't edit calendars yourself. End your reply with exactly one fenced block tagged remindr-plan holding JSON, and the app will show each item as a card I can apply:
            ```remindr-plan
            {"summary": "one line", "items": [
              {"kind": "schedule_todo|move_event|add_block|bedtime", "refId": "id from the context or empty", "title": "label", "start": "yyyy-MM-ddTHH:mm", "end": "yyyy-MM-ddTHH:mm or empty", "blockType": "commute|break|focus|meal|wind_down or empty", "reason": "short why"}
            ]}
            ```
            Only move events marked movable=yes. Match to-dos to my energy curve, account for travel time between places, and lighten the day after a short night. Omit the block when nothing should change.
        """.trimIndent()
    }
}
