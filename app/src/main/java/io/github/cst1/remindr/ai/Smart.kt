package io.github.cst1.remindr.ai

import com.fasterxml.jackson.annotation.JsonPropertyDescription
import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.ResponseFormatJsonSchema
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
    @JsonPropertyDescription("Which of the listed calendars it belongs in, copied exactly, or empty")
    var calendar: String = ""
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
    @JsonPropertyDescription("schedule_todo, move_event, add_block, bedtime or wake")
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
    @JsonPropertyDescription("For add_block and bedtime: which listed calendar to write it to, or empty")
    var calendar: String = ""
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

class StepOut {
    @JsonPropertyDescription("A small, concrete first-person action, under 8 words")
    var title: String = ""
    @JsonPropertyDescription("Minutes it takes, 5 to 30")
    var minutes: Int = 10
    @JsonPropertyDescription("low, medium or high")
    var energy: String = ""
}

class StepsOut {
    var steps: List<StepOut> = emptyList()
}

class TriageItem {
    var id: String = ""
    @JsonPropertyDescription("drop, tomorrow, next_week, someday, chunk or keep")
    var action: String = "keep"
    @JsonPropertyDescription("Five words at most")
    var reason: String = ""
}

class TriageOut {
    var items: List<TriageItem> = emptyList()
}

class TextOut {
    var text: String = ""
}

interface StructuredModel {
    suspend fun <T : Any> ask(system: String, user: String, type: Class<T>): T?
}

private fun openAiSchema(type: Class<*>): Map<String, com.openai.core.JsonValue> =
    Schemas.of(type).mapValues { com.openai.core.JsonValue.from(it.value) }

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
    fun hermes(settings: AppSettings): Result<HermesClient> {
        val url = normalizeBaseUrl(settings.hermesUrl, requireV1 = true)
            ?: return Result.failure(IllegalStateException("Hermes URL is empty or invalid in settings"))
        val key = secrets.get(SecretStore.HERMES_KEY)
            ?: return Result.failure(IllegalStateException("Hermes API key isn't saved in settings"))
        return runCatching { HermesClient(url, key, settings.hermesConversation) }
            .onFailure { android.util.Log.e("remindr", "Hermes client", it) }
    }

    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val dayFmt = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm")

    fun model(settings: AppSettings): StructuredModel? = runCatching {
        val modelName = settings.aiModel.ifBlank { settings.aiProvider.defaultModel }
        when (settings.aiProvider) {
            AiProvider.OFF -> null
            AiProvider.HERMES -> normalizeBaseUrl(settings.hermesUrl, requireV1 = true)?.let {
                OpenAiCompatibleModel(it, secrets.get(SecretStore.HERMES_KEY), "hermes")
            }
            AiProvider.CUSTOM -> normalizeBaseUrl(settings.aiBaseUrl, requireV1 = false)
                ?.takeIf { modelName.isNotBlank() }
                ?.let { OpenAiCompatibleModel(it, secrets.get(SecretStore.CUSTOM_KEY), modelName) }
        }
    }.getOrNull()

    suspend fun testConnection(settings: AppSettings): String = withContext(Dispatchers.IO) {
        val (raw, keyName) = when (settings.aiProvider) {
            AiProvider.HERMES -> settings.hermesUrl to SecretStore.HERMES_KEY
            AiProvider.CUSTOM -> settings.aiBaseUrl to SecretStore.CUSTOM_KEY
            AiProvider.OFF -> return@withContext "No assistant selected"
        }
        val base = normalizeBaseUrl(raw, requireV1 = settings.aiProvider == AiProvider.HERMES)
            ?: return@withContext "Enter a valid URL first"
        val key = secrets.get(keyName)
        if (settings.aiProvider == AiProvider.HERMES && key == null) return@withContext "Save the API key first"
        val request = okhttp3.Request.Builder().url("$base/models")
            .apply { key?.let { header("Authorization", "Bearer $it") } }
            .build()
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(8))
            .readTimeout(Duration.ofSeconds(8))
            .build()
        runCatching {
            client.newCall(request).execute().use { r ->
                when (r.code) {
                    200 -> "Connected ✓"
                    401, 403 -> "Reached ${request.url.host}, but the key was rejected"
                    404 -> "Reached ${request.url.host}, but no API at this path. Does the URL end in /v1?"
                    else -> "Reached ${request.url.host}: HTTP ${r.code}"
                }
            }
        }.getOrElse { e ->
            when (e) {
                is java.net.UnknownHostException -> "Can't resolve ${request.url.host}. Is NetBird connected?"
                is java.net.ConnectException, is java.net.SocketTimeoutException -> "Can't reach ${request.url.host}:${request.url.port}. Is the API server on and the port open?"
                else -> "Failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    suspend fun parse(settings: AppSettings, text: String, now: LocalDateTime, zone: ZoneId, calendars: List<String> = emptyList()): ParsedEntry? {
        val m = model(settings) ?: return null
        val system = """
            You turn one line typed into a calendar app's quick-add bar into a structured entry.
            An entry with a specific time or date and no "remind me"/"todo" wording is an event; a task to do is a reminder; free-form thoughts are a note.
            Resolve relative dates against the current local time. Default event length is one hour.
            Infer energy only from how demanding the item sounds (deep work, exercise: high; admin, errands: medium; calls, light chores: low).
            Keep the title short, without the date, time, place or energy words.
            Pick the calendar it belongs in from the user's list (work things in a work calendar, and so on).
        """.trimIndent()
        val user = "Now: ${now.format(dayFmt)} ($zone)\nCalendars: ${calendars.joinToString()}\nText: $text"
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
            calendar = r.calendar.ifBlank { null },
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
            - wake: one wake-up alarm for tomorrow morning, leaving enough time before the first commitment (and its commute) and protecting sleep.
            Short sleep (under ~6.5 h) or a late bedtime lowers today's energy: lighten the afternoon, move high-energy to-dos to tomorrow's peak, add recovery breaks.
            What the user says about today overrides your assumptions.
            For blocks you add, pick the fitting calendar from the user's list.
            Never overlap events that are not movable. Never schedule anything in the past. Prefer five or fewer items; empty is fine when the day already works.
        """.trimIndent()
        val r = runCatching { m.ask(system, ctx.render(), AdviceOut::class.java) }.getOrNull() ?: return null
        val proposals = r.items.mapNotNull { item ->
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
                start = item.start.toLocal(),
                end = item.end.toLocal(),
                reason = item.reason,
                blockType = item.blockType.ifBlank { null },
                calendar = item.calendar.ifBlank { null },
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

    data class Step(val title: String, val minutes: Int, val energy: Energy?)

    suspend fun chunk(settings: AppSettings, title: String, note: String): List<Step>? {
        val m = model(settings) ?: return null
        val system = """
            Break a to-do into 3 to 6 tiny steps for someone with ADHD, so starting feels easy.
            The first step takes under 10 minutes and needs no decisions. Each step is a concrete action, not a goal.
        """.trimIndent()
        val user = "To-do: $title" + if (note.isNotBlank()) "\nNotes: $note" else ""
        val r = runCatching { m.ask(system, user, StepsOut::class.java) }.getOrNull() ?: return null
        return r.steps.filter { it.title.isNotBlank() }.map { Step(it.title.trim(), it.minutes.coerceIn(5, 60), energyOf(it.energy)) }
    }

    suspend fun triage(settings: AppSettings, items: List<Pair<Long, String>>): Map<Long, Pair<String, String>> {
        if (items.isEmpty()) return emptyMap()
        val m = model(settings) ?: return emptyMap()
        val system = """
            These to-dos are overdue by days or weeks. For each, suggest one action: drop (no longer matters), tomorrow,
            next_week, someday (keep but undated), chunk (too big to start), or keep. Be honest and kind; dropping is fine.
        """.trimIndent()
        val user = items.joinToString("\n") { "${it.first}: ${it.second}" }
        val r = runCatching { m.ask(system, user, TriageOut::class.java) }.getOrNull() ?: return emptyMap()
        return r.items.mapNotNull { t -> t.id.toLongOrNull()?.let { it to (t.action.lowercase() to t.reason) } }.toMap()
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

fun explain(e: Throwable): String {
    val chain = generateSequence(e) { it.cause }.take(8).toList()
    chain.firstNotNullOfOrNull { it as? java.net.UnknownHostException }?.let {
        val host = Regex("\"([^\"]+)\"").find(it.message.orEmpty())?.groupValues?.get(1) ?: "the host"
        return "Can't resolve $host. Is NetBird connected?"
    }
    if (chain.any { it is java.net.ConnectException }) return "Can't connect. Is the Hermes API server running and the port open?"
    if (chain.any { it is java.net.SocketTimeoutException }) return "Hermes took too long to answer."
    chain.firstNotNullOfOrNull { it as? com.openai.errors.OpenAIServiceException }?.let {
        return when (it.statusCode()) {
            401, 403 -> "Hermes rejected the API key."
            404 -> "No API at that URL. Does it end in /v1?"
            else -> "Hermes answered HTTP ${it.statusCode()}."
        }
    }
    return e.message ?: e.javaClass.simpleName
}
