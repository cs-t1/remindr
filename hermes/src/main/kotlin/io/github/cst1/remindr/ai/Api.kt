package io.github.cst1.remindr.ai

import com.fasterxml.jackson.databind.JsonNode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Duration

class ApiException(val status: Int, message: String) : Exception(message)

class Api(baseUrl: String, private val key: String?, timeout: Duration) {
    private val base = baseUrl.trimEnd('/')
    private val http = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(15))
        .readTimeout(timeout)
        .callTimeout(timeout.plusSeconds(30))
        .build()

    fun call(method: String, path: String, body: Map<String, Any?>? = null): JsonNode {
        val request = Request.Builder().url("$base$path")
            .apply { key?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .method(method, body?.let { Schemas.mapper.writeValueAsString(it).toRequestBody(JSON) })
            .build()
        http.newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val message = runCatching { Schemas.mapper.readTree(text).path("error").path("message").asText() }.getOrNull()?.ifBlank { null }
                throw ApiException(r.code, message ?: "HTTP ${r.code}")
            }
            return Schemas.mapper.readTree(text.ifBlank { "{}" })
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
