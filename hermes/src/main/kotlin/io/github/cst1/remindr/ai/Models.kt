package io.github.cst1.remindr.ai

import com.fasterxml.jackson.annotation.JsonPropertyDescription
import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.ResponseFormatJsonSchema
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

internal fun openAiSchema(type: Class<*>): Map<String, com.openai.core.JsonValue> =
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
