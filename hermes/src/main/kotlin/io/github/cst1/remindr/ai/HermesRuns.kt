package io.github.cst1.remindr.ai

import com.fasterxml.jackson.databind.JsonNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Duration

data class RunControl(
    val runId: String,
    val kind: String,
    val requestId: String,
    val generation: Long?,
    val text: String,
)

class RunsUnsupported : Exception("This Hermes has no runs API")

class HermesRuns(private val baseUrl: String, private val key: String, private val session: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(Duration.ofSeconds(60))
        .build()
    private val json = "application/json".toMediaType()

    private suspend fun call(method: String, path: String, body: Map<String, Any?>? = null): JsonNode = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$baseUrl$path")
            .header("Authorization", "Bearer $key")
            .method(method, body?.let { Schemas.mapper.writeValueAsString(it).toRequestBody(json) })
            .build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (r.code == 404 && path == "/runs") throw RunsUnsupported()
            if (!r.isSuccessful) {
                val msg = runCatching { Schemas.mapper.readTree(text).path("error").path("message").asText() }.getOrNull()?.ifBlank { null }
                throw IllegalStateException(msg ?: "Hermes answered HTTP ${r.code}")
            }
            Schemas.mapper.readTree(text.ifBlank { "{}" })
        }
    }

    suspend fun run(input: String, instructions: String, onControl: (RunControl?) -> Unit, onStatus: (String) -> Unit): String {
        val started = call("POST", "/runs", mapOf("input" to input, "instructions" to instructions, "session_id" to session, "model" to "hermes"))
        val runId = started.path("run_id").asText().ifBlank { started.path("id").asText() }
        if (runId.isBlank()) throw IllegalStateException("Hermes didn't return a run id")
        var shown: String? = null
        val deadline = System.currentTimeMillis() + Duration.ofMinutes(15).toMillis()
        while (System.currentTimeMillis() < deadline) {
            val st = call("GET", "/runs/$runId")
            val status = st.path("status").asText()
            when (status) {
                "completed" -> {
                    onControl(null)
                    return st.path("output").let { if (it.isTextual) it.asText() else it.toString() }
                }
                "failed", "cancelled", "interrupted" -> {
                    onControl(null)
                    throw IllegalStateException(st.path("error").let { e -> e.path("message").asText().ifBlank { e.asText() } }.ifBlank { "Run $status" })
                }
            }
            val control = st.path("pending_controls").firstOrNull()?.let { parseControl(runId, it) }
            if (control?.requestId != shown) {
                shown = control?.requestId
                onControl(control)
            }
            onStatus(if (control != null) "Waiting for you" else status.replace('_', ' ').ifBlank { "working" })
            delay(1500)
        }
        throw IllegalStateException("Hermes is still working after 15 minutes")
    }

    private fun parseControl(runId: String, n: JsonNode): RunControl {
        val kind = listOf("kind", "type", "control").map { n.path(it).asText() }.firstOrNull { it.isNotBlank() } ?: "approval"
        val text = listOf("description", "question", "prompt", "command", "title", "summary", "message")
            .map { n.path(it).asText() }.firstOrNull { it.isNotBlank() }
            ?: listOfNotNull(n.path("tool").asText().ifBlank { null }, n.path("preview").asText().ifBlank { null }).joinToString(": ").ifBlank { n.toString() }
        return RunControl(
            runId = runId,
            kind = if (kind.contains("clarif", ignoreCase = true)) "clarify" else "approval",
            requestId = n.path("prompt_id").asText().ifBlank { n.path("request_id").asText() },
            generation = n.path("execution_generation").takeIf { it.isNumber }?.asLong(),
            text = text,
        )
    }

    suspend fun approve(c: RunControl, choice: String) {
        call("POST", "/runs/${c.runId}/approval", mapOf("request_id" to c.requestId, "execution_generation" to c.generation, "choice" to choice))
    }

    suspend fun clarify(c: RunControl, answer: String) {
        call("POST", "/runs/${c.runId}/clarify", mapOf("request_id" to c.requestId, "execution_generation" to c.generation, "answer" to answer))
    }
}
