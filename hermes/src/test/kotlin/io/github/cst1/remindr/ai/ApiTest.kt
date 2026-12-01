package io.github.cst1.remindr.ai

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.cst1.remindr.domain.Commute
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyCurve
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.ProposalKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.time.LocalDateTime

class ApiTest {
    private lateinit var server: HttpServer
    private val seen = mutableListOf<Triple<String, String, String>>()
    private val auth = mutableListOf<String?>()
    private var handler: (method: String, path: String, body: String) -> Pair<Int, String> = { _, _, _ -> 404 to "{}" }

    private val plan = "Lighter afternoon.\n\n```remindr-plan\n" +
        """{"summary": "s", "items": [{"kind": "add_block", "refId": "", "title": "Recovery break", "start": "2026-12-02T14:00", "end": "2026-12-02T14:20", "blockType": "break", "calendar": "", "reason": "short night"}]}""" +
        "\n```"

    private val ctx = PlanContext(
        now = LocalDateTime.of(2026, 12, 1, 9, 0), events = emptyList(), todos = emptyList(), currentEnergy = Energy.MEDIUM,
        curve = EnergyCurve.DEFAULT, lastSleep = null, recentSleep = emptyList(), commute = Commute(), userNote = "",
    )

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex: HttpExchange ->
            val body = ex.requestBody.readBytes().decodeToString()
            synchronized(seen) {
                seen += Triple(ex.requestMethod, ex.requestURI.path, body)
                auth += ex.requestHeaders.getFirst("Authorization")
            }
            val (code, text) = handler(ex.requestMethod, ex.requestURI.path, body)
            val bytes = text.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private val base get() = "http://127.0.0.1:${server.address.port}/v1"
    private fun json(v: Any) = Schemas.mapper.writeValueAsString(v)

    @Test
    fun runsWithAnApprovalThenReturnsProposals() = runBlocking {
        var state = "waiting"
        handler = { method, path, body ->
            when {
                method == "POST" && path == "/v1/runs" -> 202 to json(mapOf("run_id" to "run_1", "status" to "queued"))
                method == "POST" && path == "/v1/runs/run_1/approval" -> {
                    state = if ("\"once\"" in body) "approved" else "denied"
                    200 to "{}"
                }
                path == "/v1/runs/run_1" && state == "waiting" -> 200 to json(
                    mapOf("status" to "waiting_for_approval", "pending_controls" to listOf(mapOf("prompt_id" to "p1", "execution_generation" to 3, "kind" to "approval", "description" to "Read your calendar"))),
                )
                path == "/v1/runs/run_1" -> 200 to json(mapOf("status" to "completed", "output" to plan))
                else -> 404 to "{}"
            }
        }
        val client = HermesClient(base, "secret", "remindr-planning")
        val controls = mutableListOf<RunControl?>()
        val reply = client.sendWithApprovals("lighten today", ctx, onControl = { c ->
            controls += c
            if (c != null) runBlocking { client.runs.approve(c, "once") }
        }, onStatus = {})
        assertEquals("Lighter afternoon.", reply.text)
        assertEquals(ProposalKind.ADD_BLOCK, reply.proposals.single().kind)
        assertEquals("Read your calendar", controls.first()?.text)
        assertTrue(auth.all { it == "Bearer secret" })
        val started = seen.first { it.second == "/v1/runs" }.third
        assertTrue("\"session_id\":\"remindr-planning\"" in started && "[remindr context" in started)
        assertTrue("\"request_id\":\"p1\"" in seen.first { it.second.endsWith("/approval") }.third)
    }

    @Test
    fun digestRunsUnattendedAndDeniesApprovals() = runBlocking {
        var state = "waiting"
        handler = { method, path, body ->
            when {
                method == "POST" && path == "/v1/runs" -> 202 to json(mapOf("run_id" to "run_1", "status" to "queued"))
                method == "POST" && path == "/v1/runs/run_1/approval" -> {
                    state = if ("\"deny\"" in body) "denied" else "approved"
                    200 to "{}"
                }
                path == "/v1/runs/run_1" && state == "waiting" -> 200 to json(
                    mapOf("status" to "waiting_for_approval", "pending_controls" to listOf(mapOf("prompt_id" to "p1", "kind" to "approval", "description" to "Send an email"))),
                )
                path == "/v1/runs/run_1" && state == "denied" -> 200 to json(mapOf("status" to "completed", "output" to "A calm Tuesday\n09:00 standup, leave by 08:35"))
                else -> 404 to "{}"
            }
        }
        val text = HermesClient(base, "secret", "remindr-planning").digest(ctx, waking = true)
        assertEquals("A calm Tuesday\n09:00 standup, leave by 08:35", text)
        val asked = seen.first { it.second == "/v1/runs" }.third
        assertTrue("Remindr morning brief" in asked && "lock screen" in asked && "trading world" in asked)
        assertEquals(1, seen.count { it.second.endsWith("/approval") })
    }

    @Test
    fun wakeAsksForOneAlarmAndReadsItFromThePlanBlock() = runBlocking {
        val reply = "The bus is slow on Wednesdays.\n\n```remindr-plan\n" +
            """{"summary": "s", "items": [{"kind": "add_block", "refId": "", "title": "Break", "start": "2026-12-02T10:00", "end": "", "blockType": "break", "calendar": "", "reason": ""}, {"kind": "wake", "refId": "", "title": "Wake up", "start": "2026-12-02T07:05", "end": "", "blockType": "", "calendar": "", "reason": "bus takes 40 min"}]}""" +
            "\n```"
        handler = { method, path, _ ->
            when {
                method == "POST" && path == "/v1/runs" -> 202 to json(mapOf("run_id" to "run_1", "status" to "queued"))
                path == "/v1/runs/run_1" -> 200 to json(mapOf("status" to "completed", "output" to reply))
                else -> 404 to "{}"
            }
        }
        val wake = HermesClient(base, "secret", "remindr-planning").wake(ctx, java.time.LocalDate.of(2026, 12, 2), 45)!!
        assertEquals(ProposalKind.WAKE, wake.kind)
        assertEquals(LocalDateTime.of(2026, 12, 2, 7, 5), wake.start)
        assertEquals("bus takes 40 min", wake.reason)
        val asked = seen.first { it.second == "/v1/runs" }.third
        assertTrue("What time should I wake up on the morning of 2026-12-02" in asked && "about 45 minutes" in asked)
    }

    @Test
    fun fallsBackToResponsesWhenThereIsNoRunsApi() = runBlocking {
        handler = { _, path, _ ->
            if (path == "/v1/responses") 200 to json(mapOf("output" to listOf(mapOf("type" to "message", "content" to listOf(mapOf("type" to "output_text", "text" to plan)))))) else 404 to json(mapOf("error" to mapOf("message" to "not found")))
        }
        val reply = HermesClient(base, "secret", "remindr-planning").sendWithApprovals("hi", ctx, {}, {})
        assertEquals("Recovery break", reply.proposals.single().title)
        val body = seen.first { it.second == "/v1/responses" }.third
        assertTrue("\"conversation\":\"remindr-planning\"" in body && "\"model\":\"hermes\"" in body)
    }

    @Test
    fun structuredAnswersUseAJsonSchemaAndFallBackToFreeForm() = runBlocking {
        var calls = 0
        handler = { _, _, body ->
            calls++
            if ("response_format" in body) 400 to json(mapOf("error" to mapOf("message" to "no schema support")))
            else 200 to json(mapOf("choices" to listOf(mapOf("message" to mapOf("role" to "assistant", "content" to "Sure: {\"text\": \"busy mornings\"}")))))
        }
        val out = OpenAiCompatibleModel(base, null, "llama").ask("system", "user", TextOut::class.java)
        assertEquals("busy mornings", out?.text)
        assertEquals(2, calls)
        assertTrue("\"json_schema\"" in seen[0].third && "\"strict\":true" in seen[0].third)
        assertTrue("\"role\":\"system\"" in seen[1].third && "\"model\":\"llama\"" in seen[1].third)
        assertEquals(listOf(null, null), auth)
    }

    @Test
    fun explainsRejectedKeysAndWrongUrls() {
        handler = { _, _, _ -> 401 to json(mapOf("error" to mapOf("message" to "bad key"))) }
        val e = runCatching { Api(base, "k", java.time.Duration.ofSeconds(5)).call("GET", "/models") }.exceptionOrNull()!!
        assertEquals("Hermes rejected the API key.", explain(e))
        assertEquals("No API at that URL. Does it end in /v1?", explain(ApiException(404, "HTTP 404")))
    }
}
