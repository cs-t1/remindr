package io.github.cst1.remindr.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.fasterxml.jackson.annotation.JsonPropertyDescription
import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.ResponseFormatJsonSchema
import com.openai.models.responses.ResponseCreateParams
import com.openai.models.responses.ResponseFormatTextJsonSchemaConfig
import com.openai.models.responses.ResponseTextConfig
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.data.settings.AppSettings
import io.github.cst1.remindr.data.settings.SecretStore
import io.github.cst1.remindr.domain.DayAdvice
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.PlanRules
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.domain.Repeat
import io.github.cst1.remindr.domain.parse.EntryKind
import io.github.cst1.remindr.domain.parse.ParsedEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class SmartParse {
    @JsonPropertyDescription("event, reminder or note")
    var kind: String = "reminder"
    var title: String = ""
    @JsonPropertyDescription("Local start as yyyy-MM-ddTHH:mm, or empty when there is no date")
    var start: String = ""
    @JsonPropertyDescription("Local end as yyyy-MM-ddTHH:mm, or empty")
    var end: String = ""
    var allDay: Boolean = false
    @JsonPropertyDescription("Place, or empty")
    var location: String = ""
    @JsonPropertyDescription("low, medium, high, or empty when the text gives no hint about effort")
    var energy: String = ""
    @JsonPropertyDescription("NONE, DAILY, WEEKDAYS, WEEKLY, MONTHLY or YEARLY")
    var repeat: String = "NONE"
}

class EnergyGuess {
    var id: String = ""
    @JsonPropertyDescription("low, medium or high")
    var energy: String = "medium"
}

class EnergyGuesses {
    var items: List<EnergyGuess> = emptyList()
}

class AdviceItem {
    @JsonPropertyDescription("schedule_todo, move_event, add_block or bedtime")
    var kind: String = ""
    @JsonPropertyDescription("Id of the to-do or event this acts on, or empty for add_block and bedtime")
    var refId: String = ""
    @JsonPropertyDescription("Short label; for add_block the block's title such as 'Leave for Café Flore' or 'Recovery break'")
    var title: String = ""
    @JsonPropertyDescription("Local start as yyyy-MM-ddTHH:mm")
    var start: String = ""
    @JsonPropertyDescription("Local end as yyyy-MM-ddTHH:mm, or empty for bedtime")
    var end: String = ""
    @JsonPropertyDescription("commute, break, focus, meal or wind_down for add_block; empty otherwise")
    var blockType: String = ""
    @JsonPropertyDescription("One short, kind sentence explaining why")
    var reason: String = ""
}

class AdviceOut {
    @JsonPropertyDescription("Two or three sentences: how today looks given sleep and energy, and the plan's gist")
    var summary: String = ""
    var items: List<AdviceItem> = emptyList()
}

class CategoryItem {
    var title: String = ""
    var category: String = ""
}

class CategoryOut {
    var items: List<CategoryItem> = emptyList()
}

class TextOut {
    var text: String = ""
}

interface StructuredModel {
    suspend fun <T : Any> ask(system: String, user: String, type: Class<T>): T?
}

class ClaudeModel(apiKey: String, private val model: String) : StructuredModel {
    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofSeconds(60))
        .build()

    override suspend fun <T : Any> ask(system: String, user: String, type: Class<T>): T? = withContext(Dispatchers.IO) {
        val schema = JsonOutputFormat.Schema.builder().apply {
            Schemas.of(type).forEach { (k, v) -> putAdditionalProperty(k, com.anthropic.core.JsonValue.from(v)) }
        }.build()
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4096L)
            .system(system)
            .outputConfig(OutputConfig.builder().format(JsonOutputFormat.builder().schema(schema).build()).build())
            .addUserMessage(user)
            .build()
        val response = client.messages().create(params)
        if (response.stopReason().orElse(null) == StopReason.REFUSAL) return@withContext null
        response.content().firstNotNullOfOrNull { it.text().orElse(null)?.text() }?.let { Schemas.parse(it, type) }
    }
}

private fun openAiSchema(type: Class<*>): Map<String, com.openai.core.JsonValue> =
    Schemas.of(type).mapValues { com.openai.core.JsonValue.from(it.value) }

class OpenAiModel(apiKey: String, private val model: String) : StructuredModel {
    private val client: OpenAIClient = OpenAIOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofSeconds(60))
        .build()

    override suspend fun <T : Any> ask(system: String, user: String, type: Class<T>): T? = withContext(Dispatchers.IO) {
        val format = ResponseFormatTextJsonSchemaConfig.builder()
            .name("output")
            .schema(ResponseFormatTextJsonSchemaConfig.Schema.builder().putAllAdditionalProperties(openAiSchema(type)).build())
            .strict(true)
            .build()
        val params = ResponseCreateParams.builder()
            .model(model)
            .instructions(system)
            .input(user)
            .text(ResponseTextConfig.builder().format(format).build())
            .build()
        client.responses().create(params).output()
            .asSequence()
            .mapNotNull { it.message().orElse(null) }
            .flatMap { it.content().asSequence() }
            .mapNotNull { it.outputText().orElse(null)?.text() }
            .firstOrNull()
            ?.let { Schemas.parse(it, type) }
    }
}

class OpenAiCompatibleModel(baseUrl: String, apiKey: String?, private val model: String) : StructuredModel {
    private val client: OpenAIClient = OpenAIOkHttpClient.builder()
        .baseUrl(baseUrl.trimEnd('/'))
        .apiKey(apiKey?.ifBlank { null } ?: "unused")
        .timeout(Duration.ofSeconds(120))
        .build()

    override suspend fun <T : Any> ask(system: String, user: String, type: Class<T>): T? = withContext(Dispatchers.IO) {
        runCatching { structured(system, user, type) }.getOrNull() ?: freeform(system, user, type)
    }

    private fun <T : Any> structured(system: String, user: String, type: Class<T>): T? {
        val format = ResponseFormatJsonSchema.builder()
            .jsonSchema(
                ResponseFormatJsonSchema.JsonSchema.builder()
                    .name("output")
                    .schema(ResponseFormatJsonSchema.JsonSchema.Schema.builder().putAllAdditionalProperties(openAiSchema(type)).build())
                    .strict(true)
                    .build(),
            )
            .build()
        val params = ChatCompletionCreateParams.builder()
            .model(model)
            .addSystemMessage(system)
            .addUserMessage(user)
            .responseFormat(format)
            .build()
        return client.chat().completions().create(params).choices()
            .firstNotNullOfOrNull { it.message().content().orElse(null) }
            ?.let { Schemas.parse(it, type) }
    }

    private fun <T : Any> freeform(system: String, user: String, type: Class<T>): T? {
        val example = Schemas.mapper.writeValueAsString(type.getDeclaredConstructor().newInstance())
        val params = ChatCompletionCreateParams.builder()
            .model(model)
            .addSystemMessage("$system\n\nReply with only a JSON object shaped like this example, no prose, no code fence:\n$example")
            .addUserMessage(user)
            .build()
        return client.chat().completions().create(params).choices()
            .firstNotNullOfOrNull { it.message().content().orElse(null) }
            ?.let { Schemas.parse(it, type) }
    }
}

class SmartService(private val secrets: SecretStore) {
    fun hermes(settings: AppSettings): HermesClient? {
        val url = normalizeBaseUrl(settings.hermesUrl, requireV1 = true) ?: return null
        val key = secrets.get(SecretStore.HERMES_KEY) ?: return null
        return runCatching { HermesClient(url, key, settings.hermesConversation) }.getOrNull()
    }

    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val dayFmt = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm")

    fun model(settings: AppSettings): StructuredModel? = runCatching {
        val modelName = settings.aiModel.ifBlank { settings.aiProvider.defaultModel }
        when (settings.aiProvider) {
            AiProvider.OFF -> null
            AiProvider.CLAUDE -> secrets.get(SecretStore.ANTHROPIC_KEY)?.let { ClaudeModel(it, modelName) }
            AiProvider.OPENAI -> secrets.get(SecretStore.OPENAI_KEY)?.let { OpenAiModel(it, modelName) }
            AiProvider.HERMES -> normalizeBaseUrl(settings.hermesUrl, requireV1 = true)?.let {
                OpenAiCompatibleModel(it, secrets.get(SecretStore.HERMES_KEY), "hermes")
            }
            AiProvider.CUSTOM -> normalizeBaseUrl(settings.aiBaseUrl, requireV1 = false)
                ?.takeIf { modelName.isNotBlank() }
                ?.let { OpenAiCompatibleModel(it, secrets.get(SecretStore.CUSTOM_KEY), modelName) }
        }
    }.getOrNull()

    suspend fun parse(settings: AppSettings, text: String, now: LocalDateTime, zone: ZoneId): ParsedEntry? {
        val m = model(settings) ?: return null
        val system = """
            You turn one line typed into a calendar app's quick-add bar into a structured entry.
            An entry with a specific time or date and no "remind me"/"todo" wording is an event; a task to do is a reminder; free-form thoughts are a note.
            Resolve relative dates against the current local time. Default event length is one hour.
            Infer energy only from how demanding the item sounds (deep work, exercise: high; admin, errands: medium; calls, light chores: low).
            Keep the title short, without the date, time, place or energy words.
        """.trimIndent()
        val user = "Now: ${now.format(dayFmt)} ($zone)\nText: $text"
        val r = runCatching { m.ask(system, user, SmartParse::class.java) }.getOrNull() ?: return null
        val start = r.start.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it, fmt) }.getOrNull() }
        val end = r.end.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it, fmt) }.getOrNull() }
        return ParsedEntry(
            kind = when (r.kind.lowercase()) {
                "event" -> EntryKind.EVENT
                "note" -> EntryKind.NOTE
                else -> EntryKind.REMINDER
            },
            title = r.title.ifBlank { text },
            start = start,
            end = end ?: start?.plusHours(1),
            allDay = r.allDay,
            location = r.location.ifBlank { null },
            energy = energyOf(r.energy),
            repeat = runCatching { Repeat.valueOf(r.repeat.uppercase()) }.getOrDefault(Repeat.NONE),
        )
    }

    suspend fun guessEnergy(settings: AppSettings, items: Map<String, String>): Map<String, Energy> {
        if (items.isEmpty()) return emptyMap()
        val m = model(settings) ?: return emptyMap()
        val system = "Rate how much energy (focus, physical or social effort) each calendar item needs: low, medium or high. Return one entry per id."
        val user = items.entries.joinToString("\n") { "${it.key}: ${it.value}" }
        val r = runCatching { m.ask(system, user, EnergyGuesses::class.java) }.getOrNull() ?: return emptyMap()
        return r.items.mapNotNull { g -> energyOf(g.energy)?.let { g.id to it } }.toMap()
    }

    suspend fun advise(settings: AppSettings, ctx: PlanContext): DayAdvice? {
        val m = model(settings) ?: return null
        val system = """
            You are a calm daily plan advisor inside a calendar app, for someone with ADHD.
            Read the context and propose a small number of concrete changes to the next ~36 hours, as items:
            - schedule_todo: put an open to-do into a free slot whose typical energy matches the to-do's energy.
            - move_event: move an event marked movable=yes when the day is overloaded, sleep was short, or the user asked. Keep its duration.
            - add_block: commute blocks ending at an event's start when its location differs from the previous place (estimate realistic travel for the commute mode; use the usual commute minutes between home and work), short breaks between long stretches, a meal, a focus block at peak energy, or a wind-down block before bed.
            - bedtime: one suggested bedtime tonight, earlier when last night was short or there is sleep debt.
            Short sleep (under ~6.5 h) or a late bedtime lowers today's energy: lighten the afternoon, move high-energy to-dos to tomorrow's peak, add recovery breaks.
            What the user says about today overrides your assumptions.
            Never overlap events that are not movable. Never schedule anything in the past. Prefer five or fewer items; empty is fine when the day already works.
        """.trimIndent()
        val r = runCatching { m.ask(system, ctx.render(), AdviceOut::class.java) }.getOrNull() ?: return null
        val proposals = r.items.mapNotNull { item ->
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
                start = item.start.toLocal(),
                end = item.end.toLocal(),
                reason = item.reason,
                blockType = item.blockType.ifBlank { null },
            )
        }
        return PlanRules.validate(DayAdvice(r.summary, proposals), ctx)
    }

    suspend fun categorize(settings: AppSettings, titles: List<String>, known: Set<String>): Map<String, String> {
        if (titles.isEmpty()) return emptyMap()
        val m = model(settings) ?: return emptyMap()
        val system = """
            Assign each calendar entry title one short category so the user can see how their time splits.
            Reuse these categories when they fit: ${(known + DEFAULT_CATEGORIES).joinToString()}.
            Create a new one only when nothing fits. Return one item per title, title copied exactly.
        """.trimIndent()
        val out = HashMap<String, String>()
        titles.chunked(80).forEach { chunk ->
            val r = runCatching { m.ask(system, chunk.joinToString("\n"), CategoryOut::class.java) }.getOrNull() ?: return@forEach
            r.items.forEach { if (it.category.isNotBlank()) out[it.title] = it.category.trim() }
        }
        return out
    }

    suspend fun narrate(settings: AppSettings, stats: String): String? {
        val m = model(settings) ?: return null
        val system = """
            You write a short, friendly analysis of someone's schedule from aggregated stats: when they work most, what they do often or rarely, patterns worth noticing, and one or two gentle suggestions.
            Five bullet points at most, plain text with "- " bullets, no headings.
        """.trimIndent()
        return runCatching { m.ask(system, stats, TextOut::class.java)?.text }.getOrNull()
    }

    suspend fun askSchedule(settings: AppSettings, stats: String, question: String): String? {
        val m = model(settings) ?: return null
        val system = "Answer the user's question about their schedule using only these aggregated stats. Be concrete and brief; say so when the stats can't answer it."
        return runCatching { m.ask(system, "$stats\nQuestion: $question", TextOut::class.java)?.text }.getOrNull()
    }

    private fun String.toLocal(): LocalDateTime? =
        takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it.take(16), fmt) }.getOrNull() }

    companion object {
        val DEFAULT_CATEGORIES = listOf("Work", "Meetings", "Exercise", "Social", "Health", "Errands", "Admin", "Learning", "Family", "Rest", "Travel")
    }

    private fun energyOf(s: String): Energy? = when (s.trim().lowercase()) {
        "low" -> Energy.LOW
        "medium" -> Energy.MEDIUM
        "high" -> Energy.HIGH
        else -> null
    }
}

fun normalizeBaseUrl(raw: String, requireV1: Boolean): String? {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return null
    val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(trimmed)) trimmed else "http://$trimmed"
    val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank() || uri.scheme?.lowercase() !in setOf("http", "https")) return null
    return if (requireV1 && !withScheme.endsWith("/v1")) "$withScheme/v1" else withScheme
}
