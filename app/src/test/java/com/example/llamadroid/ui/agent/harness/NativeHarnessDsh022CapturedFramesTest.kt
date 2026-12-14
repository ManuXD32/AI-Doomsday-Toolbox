package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessAuthResult
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessConnectionState
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessStreamPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Consumers of the DSH 0.2.2-rc.5 wire, driven by frames captured from a real host
 * (`.agents/2026-12-02-dsh-frames.md`, fixture `harness/dsh022/captured-frames.json`, paths sanitized).
 */
class NativeHarnessDsh022CapturedFramesTest {
    private val fixtures: JsonObject by lazy {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("harness/dsh022/captured-frames.json"))
        Json.parseToJsonElement(stream.bufferedReader().readText()).jsonObject
    }

    /** Payload of a captured mux downlink frame (`item.value`). */
    private fun payload(key: String): JsonObject = fixtures.getValue(key).jsonObject.getValue("value").jsonObject

    private fun payloads(key: String): List<JsonObject> =
        fixtures.getValue(key).jsonArray.map { it.jsonObject.getValue("value").jsonObject }

    /** `result.value` of a captured unary reply. */
    private fun resultValue(key: String): JsonElement =
        fixtures.getValue(key).jsonObject.getValue("response").jsonObject.getValue("result").jsonObject.getValue("value")

    @Test
    fun controlBaselineAndProjectionFramesFeedTheQueueAndTodoReaders() {
        val baseline = payload("control.baseline")
        val store = NativeHarnessQueueStore()
        val projections = baseline.getValue("value").jsonObject.getValue("projections").jsonObject
        assertTrue(projections.isNotEmpty())
        projections.forEach { (sessionId, projection) ->
            val row = projection.jsonObject
            val values = row.getValue("values").jsonObject
            assertTrue(store.applyBaseline(sessionId, row.getValue("asOfSeq").jsonPrimitive.content.toLong(), values))
            assertNotNull(harnessParseUsageProjections(values))
            assertEquals("workspace-write", values.getValue("permissions").jsonObject.getValue("currentValue").jsonPrimitive.content)
            // `goal:null` and `todos:null` are present-but-null projection values.
            assertEquals(JsonNull, values.getValue("goal"))
            assertNull(parseHarnessGoal(values.getValue("goal")))
        }

        val todos = payload("control.projection.todos")
        val sessionId = todos.getValue("sessionId").jsonPrimitive.content
        val controller = NativeHarnessProjectReviewController(CoroutineScope(SupervisorJob()), { null }, { sessionId }, { null })
        controller.selectSession(sessionId)
        assertTrue(controller.applyProjectionFrame(todos))
        assertEquals(
            listOf(NativeHarnessTodoStatus.IN_PROGRESS, NativeHarnessTodoStatus.PENDING),
            controller.state.value.todos?.map { it.status },
        )
        controller.close()

        val inbox = payload("control.projection.inbox")
        val change = inbox.getValue("changes").jsonArray.first { it.jsonObject.getValue("key").jsonPrimitive.content == "inbox" }.jsonObject
        assertTrue(store.applyProjection(inbox.getValue("sessionId").jsonPrimitive.content, inbox.getValue("seq").jsonPrimitive.content.toLong(), "inbox", change.getValue("val")))
    }

    @Test
    fun projectionChangesCarryUsageKeysThatTheUiModelUnderstands() {
        // One committed event changes several keys at once; only changed keys are present.
        val changes = payload("control.projection.tokenUsage").getValue("changes").jsonArray
            .associate { it.jsonObject.getValue("key").jsonPrimitive.content to it.jsonObject.getValue("val") }
        val usage = harnessParseTokenUsageProjection(changes.getValue("tokenUsage"))
        assertEquals(120L, usage?.inputTokens)
        assertEquals(20L, usage?.outputTokens)
        assertNotNull(harnessParseContextPressureProjection(changes.getValue("contextPressure"))?.contextWindow)
        assertEquals(172L, harnessParseSessionStatsProjection(changes.getValue("sessionStats"))?.llmMs)
    }

    @Test
    fun followSnapshotFeedsRecordsQueueAndUsage() {
        val snapshot = payload("follow.snapshot")
        assertEquals("snapshot", snapshot.getValue("type").jsonPrimitive.content)
        val envelope = snapshot.getValue("projections").jsonObject
        assertTrue(NativeHarnessQueueStore().applyFollowSnapshot("s", snapshot.getValue("cursor").jsonPrimitive.content.toLong(), envelope))
        val values = envelope.getValue("values").jsonObject
        assertNotNull(harnessParseUsageProjections(values))
        assertEquals(4, snapshot.getValue("header").jsonObject.getValue("version").jsonPrimitive.content.toInt())
        assertEquals(
            "workspace-write",
            values.getValue("permissions").jsonObject.getValue("currentValue").jsonPrimitive.content,
        )
        assertEquals(3, snapshot.getValue("records").jsonArray.size)
        // `{revision:0}` is a baseline with no active attempt.
        val tracker = HarnessAssistantStreamTracker()
        tracker.reset(snapshot.getValue("assistantStream").jsonObject)
    }

    @Test
    fun sessionListRowCarriesTheInboxProjectionAndRunningFlag() {
        val rows = resultValue("session/list").jsonObject.getValue("items").jsonArray
        val row = rows.first().jsonObject
        assertTrue(NativeHarnessQueueStore().applyListSnapshot(row.getValue("sessionId").jsonPrimitive.content, row))
        assertTrue(row.containsKey("running"))
        assertTrue(row.getValue("sessionId").jsonPrimitive.content.startsWith("session-"))
    }

    @Test
    fun userAndAssistantEventsBecomeTranscriptRows() {
        val user = payload("follow.event.user.message").getValue("event").jsonObject
        assertEquals("hi", harnessParseEvent(user)?.text)
        val assistant = payload("follow.event.assistant.message").getValue("event").jsonObject
        val parsed = harnessParseEvent(assistant)
        assertEquals("Hello from QA", parsed?.text)
        assertEquals(120L, parsed?.usage?.inputTokens)
        assertEquals("256e4f74-1fbd-40eb-a413-d95783b26834", parsed?.messageId)
    }

    @Test
    fun toolCallAndResultMergeIntoOneRowAndTheMessageLevelErrorFlagIsHonoured() {
        val call = payload("follow.event.tool.call").getValue("event").jsonObject
        val result = payload("follow.event.tool.result").getValue("event").jsonObject
        val ok = harnessParseStructuredRecords(listOf(call, result)).flatMap { it.parts }
            .filterIsInstance<NativeHarnessStructuredTranscriptPart.Tool>().single()
        assertEquals("toolu_3_1", ok.callId)
        assertEquals("bash", ok.name)
        assertEquals(NativeHarnessStructuredToolStatus.COMPLETED, ok.status)

        // DSH 0.2.2 reports tool failures as `data.message.isError`, not as a tool-result block flag.
        val failed = Json.parseToJsonElement(result.toString().replace("\"isError\":false", "\"isError\":true")).jsonObject
        val bad = harnessParseStructuredRecords(listOf(call, failed)).flatMap { it.parts }
            .filterIsInstance<NativeHarnessStructuredTranscriptPart.Tool>().single()
        assertEquals(NativeHarnessStructuredToolStatus.ERROR, bad.status)
    }

    @Test
    fun capturedAssistantStreamAttemptIsAcceptedFrameByFrame() {
        val tracker = HarnessAssistantStreamTracker()
        tracker.reset(buildJsonObject { put("revision", 0) })
        val frames = payloads("mux.assistantStream.firstAttempt").map { it.getValue("frame").jsonObject }
        val results = frames.map { tracker.accept(it) }
        assertEquals(HarnessAssistantFrameResult.START, results.first())
        assertEquals(HarnessAssistantFrameResult.END, results.last())
        assertTrue(results.drop(1).dropLast(1).all { it == HarnessAssistantFrameResult.CHUNK })
        val text = frames.filter { it.getValue("type").jsonPrimitive.content == "chunk" }
            .joinToString("") { harnessAssistantChunkText(it["chunk"]) }
        assertEquals("Hello from QA", text)
    }

    @Test
    fun modelCatalogScheduleGoalAndWorkspaceFileRepliesParse() {
        val catalog = parseHarnessModelCatalog(resultValue("session/modelCatalog").jsonObject)
        assertEquals(setOf("deepseek-official", "adt-llama-server"), catalog.routableProviders)
        assertEquals(setOf("deepseek-official", "adt-llama-server"), catalog.providers.map { it.id }.toSet())
        assertEquals("deepseek-flash", catalog.defaultModel)

        val schedules = parseNativeHarnessSchedules(resultValue("schedule/list").jsonObject.getValue("items"))!!
        assertTrue(schedules.single() is NativeHarnessScheduleRecord.Every)

        val goal = parseHarnessGoal(resultValue("goals/pause"))!!
        assertEquals("paused", goal.phase)
        assertEquals(2, goal.revision)

        val page = parseNativeHarnessWorkspaceFilePage(resultValue("workspaceFiles/read"), "hello.txt")!!
        assertEquals(1, page.offset)
        assertEquals(2, page.lines)
        assertFalse(page.eof)
    }

    @Test
    fun jobListRowsFramesBecomeJobRows() = runBlocking {
        val frames = payloads("mux.job.list")
        val client = FakeClient(streams = mapOf("job/list" to frames))
        val emissions = followNativeHarnessJobs(client, "session-1").toList()
        assertTrue(emissions.first().isEmpty())
        assertTrue(emissions.any { rows -> rows.singleOrNull()?.string("id") == "bash-a6a4d6b6d0e248a1" })
        assertEquals(setOf("request"), client.opened.single().second.keys)
        assertEquals(setOf("sessionId"), client.opened.single().second.getValue("request").jsonObject.keys)
    }

    @Test
    fun subagentCatalogReadsTheChildUuidFromTheProjection() = runBlocking {
        val catalog = payload("control.projection.subagentCatalog").getValue("changes").jsonArray.first().jsonObject.getValue("val")
        val client = FakeClient(replies = mapOf(
            "session/projections" to HarnessRpcResult.Success(buildJsonObject {
                put("values", buildJsonObject { put("subagentCatalog", catalog) })
            }),
        ))
        val rows = readNativeHarnessSubagentCatalog(client, "session-parent")!!
        assertEquals(listOf("d42370f8-eab9-44e4-8a4e-87c58a793951"), rows.map { it.string("id") })
        assertEquals(listOf("session/projections"), client.calls.map { it.first })
        assertEquals(setOf("request"), client.calls.single().second.keys)
    }

    @Test
    fun androidCallersSendTheArgumentKeysOfTheCapturedRouteTable() = runBlocking {
        val client = FakeClient()
        val content = JsonArray(emptyList())
        promptNativeHarnessSession(client, ordinaryHarnessSessionAddress("session-1"), content, "queue", "UTC")
        promptNativeHarnessSession(client, NativeHarnessSessionAddress("child", parentSessionId = "session-1", mode = "continuable"), content, "queue", "UTC")
        cancelNativeHarnessSession(client, ordinaryHarnessSessionAddress("session-1"))
        cancelNativeHarnessSession(client, NativeHarnessSessionAddress("child", parentSessionId = "session-1", mode = "continuable"))
        killNativeHarnessJob(client, "session-1", "bash-1")
        executeNativeHarnessCommand(client, "session-1", "/compact", emptyList())
        client.listSessions()
        client.createSession(buildJsonObject { put("workspaceId", "w") })
        client.modelCatalog()
        client.describeSettings()

        val keys = client.calls.associate { (route, args) -> route to args.keys }
        // Argument names from section 9 of the captured table (typert.remote-client.d.ts).
        assertEquals(setOf("request"), keys.getValue("session/prompt"))
        assertEquals(setOf("request"), keys.getValue("subagents/prompt"))
        assertEquals(setOf("childSessionId"), keys.getValue("subagents/interruptByUser"))
        assertEquals(setOf("request"), keys.getValue("session/cancel"))
        assertEquals(setOf("request"), keys.getValue("job/kill"))
        assertEquals(setOf("agentId", "line", "submittedAttachments"), keys.getValue("commands/execute"))
        assertEquals(setOf("_request"), keys.getValue("session/list"))
        assertEquals(setOf("request"), keys.getValue("session/create"))
        assertEquals(emptySet<String>(), keys.getValue("session/modelCatalog"))
        assertEquals(emptySet<String>(), keys.getValue("settings/describe"))
        val prompt = client.calls.first { it.first == "session/prompt" }.second.getValue("request").jsonObject
        assertEquals(setOf("requestId", "sessionId", "mode", "content", "clientTimeZone"), prompt.keys)
        val child = client.calls.first { it.first == "subagents/prompt" }.second.getValue("request").jsonObject
        assertEquals(setOf("requestId", "childSessionId", "delivery", "content", "clientTimeZone"), child.keys)
    }

    private class FakeClient(
        private val replies: Map<String, HarnessRpcResult> = emptyMap(),
        private val streams: Map<String, List<JsonElement>> = emptyMap(),
    ) : HarnessClient {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        val opened = mutableListOf<Pair<String, JsonObject>>()
        override val state = MutableStateFlow(HarnessConnectionState.READY)
        override suspend fun authenticate(launchUrl: String) = HarnessAuthResult.Success("http://127.0.0.1:1")
        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String) = HarnessAuthResult.Success(origin)
        override fun close() = Unit
        override fun stream(namespace: String, method: String, args: JsonObject, policy: HarnessStreamPolicy): Flow<JsonElement> {
            opened += "$namespace/$method" to args
            return flowOf(*streams["$namespace/$method"].orEmpty().toTypedArray())
        }
        override suspend fun call(
            namespace: String,
            method: String,
            args: JsonObject,
            policy: HarnessCallPolicy,
            requestId: String,
        ): HarnessRpcResult {
            calls += "$namespace/$method" to args
            return replies["$namespace/$method"] ?: HarnessRpcResult.Success(JsonNull)
        }
    }
}
