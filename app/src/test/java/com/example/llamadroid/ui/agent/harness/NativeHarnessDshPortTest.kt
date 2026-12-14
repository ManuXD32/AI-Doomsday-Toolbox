package com.example.llamadroid.ui.agent.harness

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** DSH 0.2.2 wire shapes consumed by the native controllers. */
class NativeHarnessDshPortTest {
    @Test
    fun scheduleCatalogEntriesWithExtraFieldsAndCalendarKindsParse() {
        val rows = parseNativeHarnessSchedules(Json.parseToJsonElement(
            """[{"id":"a","kind":"after","title":"t","prompt":"once","afterSeconds":30,"scheduledAt":"2026-09-20T10:00:00.000Z","status":"active","target":{"kind":"session"}},
               {"id":"d","kind":"daily","title":"t","prompt":"morning","time":"08:00","timeZone":"UTC","scheduledAt":"2026-09-20T08:00:00.000Z","status":"paused"},
               {"id":"x","kind":"at","title":"t","prompt":"old","scheduledAt":"2026-09-19T08:00:00.000Z","status":"ended"}]"""
        ))!!
        assertEquals(listOf("a", "d"), rows.map { it.id })
        assertTrue(rows[0] is NativeHarnessScheduleRecord.After)
        assertEquals("daily", (rows[1] as NativeHarnessScheduleRecord.Recurring).kind)
    }

    @Test
    fun attachmentRefLookupReturnsTheFullWireReference() {
        val ref = Json.parseToJsonElement(
            """{"attachmentId":"att-1","mediaType":"image/png","bytes":10,"width":2,"height":3,"name":"a.png"}"""
        ).jsonObject
        val image = NativeHarnessTranscriptAttachment("att-1", "a.png", "image/png", 10, 2, 3, canOpen = true, ref = ref)
        val state = NativeHarnessUiState(structuredTranscript = listOf(
            NativeHarnessStructuredTranscriptItem(
                id = "i", sequence = 1, role = HarnessTranscriptRole.USER,
                parts = listOf(NativeHarnessStructuredTranscriptPart.Image(image)),
            )
        ))
        assertEquals(ref, findNativeHarnessAttachmentRef(state, "att-1"))
        assertEquals(setOf("attachmentId"), findNativeHarnessAttachmentRef(state, "missing").keys)
    }

    @Test
    fun projectionFrameChangesUpdateTodos() {
        val scope = CoroutineScope(SupervisorJob())
        val controller = NativeHarnessProjectReviewController(scope, { null }, { "s1" }, { null })
        controller.selectSession("s1")
        val applied = controller.applyProjectionFrame(Json.parseToJsonElement(
            """{"type":"projection","sessionId":"s1","seq":4,"changes":[{"key":"todos","val":[{"content":"x","status":"pending"}]},{"key":"other","val":1}]}"""
        ))
        assertTrue(applied)
        assertEquals(1, controller.state.value.todos?.size)
        controller.close()
    }
}
