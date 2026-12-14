package com.example.llamadroid.harness

import com.example.llamadroid.harness.runtime.HarnessRuntimeLogEvent
import java.nio.file.AccessDeniedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessErrorTrackerTest {
    private val events = mutableListOf<HarnessRuntimeLogEvent>()
    private val tracker = HarnessErrorTracker("env") { events += it }

    @Test fun lifecycleFailureIsStickyAndRecordedWithCodeOnly() {
        tracker.fail("HARNESS_STOP_TIMEOUT")
        assertEquals("HARNESS_STOP_TIMEOUT", tracker.error.value)
        val event = events.single()
        assertEquals("app_operation_failed", event.event)
        assertEquals("HARNESS_STOP_TIMEOUT", event.errorCode)
    }

    @Test fun backgroundFailureOnlyWarnsAndNeverSetsLifecycleError() {
        tracker.background(AccessDeniedException("/private/path/secret"))
        assertNull(tracker.error.value)
        assertEquals("HARNESS_FILESYSTEM_ACCESS_DENIED", tracker.warning.value)
        val event = events.single()
        assertEquals("app_background_failed", event.event)
        assertEquals("HARNESS_FILESYSTEM_ACCESS_DENIED", event.errorCode)
        assertTrue(!event.toString().contains("secret"))
        tracker.dismissWarning()
        assertNull(tracker.warning.value)
    }

    @Test fun clearRemovesStaleErrorAndRecordsOnlyWhenSomethingWasCleared() {
        tracker.clear()
        assertTrue(events.isEmpty())
        tracker.fail("HARNESS_FILESYSTEM_ACCESS_DENIED")
        tracker.clear()
        assertNull(tracker.error.value)
        assertEquals(listOf("app_operation_failed", "app_error_cleared"), events.map { it.event })
    }

    @Test fun recorderFailureNeverBreaksTheTracker() {
        val broken = HarnessErrorTracker("env") { error("journal down") }
        broken.fail("X_CODE")
        assertEquals("X_CODE", broken.error.value)
        broken.background(IllegalStateException())
        assertTrue(broken.warning.value != null)
    }

    @Test fun journalAcceptsTheNewEvents() {
        assertTrue("app_background_failed" in HarnessRuntimeJournal.EVENTS)
        assertTrue("app_error_cleared" in HarnessRuntimeJournal.EVENTS)
    }

    @Test fun retryAfterFailedInitializationRecordsEventAndClearsStickyCard() {
        // Initialization failed in the background: warning only, no sticky card.
        tracker.background(AccessDeniedException("/x"))
        assertNull(tracker.error.value)
        // An earlier lifecycle failure left a stale card; Retry begins with clear() (performLifecycle).
        tracker.fail("HARNESS_FILESYSTEM_ACCESS_DENIED")
        events.clear()
        tracker.clear()
        assertNull(tracker.error.value)
        assertEquals(listOf("app_error_cleared"), events.map { it.event })
        // A successful start clears again without extra events, and the warning stays dismissible.
        tracker.clear()
        assertEquals(1, events.size)
        tracker.dismissWarning()
        assertNull(tracker.warning.value)
    }
}
