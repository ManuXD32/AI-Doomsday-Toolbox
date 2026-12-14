package com.example.llamadroid.harness

import com.example.llamadroid.harness.runtime.HarnessEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class HarnessAgentRouteTest {
    @Test
    fun sessionExportUsesOfficialPathAndQuery() {
        val endpoint = HarnessEndpoint("http://127.0.0.1:43127", "dsh-session=token")

        assertEquals(
            "http://127.0.0.1:43127/api/session.export?sessionId=session+one%2Fchild&includeDescendants=true",
            buildHarnessSessionLogExportUrl(endpoint, "session one/child")
        )
    }

    @Test
    fun sessionExportRejectsAnEmptySessionIdentity() {
        val endpoint = HarnessEndpoint("http://127.0.0.1:43127", "dsh-session=token")

        assertThrows(IllegalArgumentException::class.java) {
            buildHarnessSessionLogExportUrl(endpoint, "")
        }
    }

    @Test
    fun projectIsKeptWhileProjectRowsLoad() {
        // Room has not emitted (or the project filter has not run): the empty list must not clear it.
        assertFalse(shouldClearHarnessActiveProject("p1", emptyList(), rowsLoaded = false, reinstallInProgress = false))
        // Loaded and present: kept. Loaded and gone: cleared. During a reinstall: untouched.
        assertFalse(shouldClearHarnessActiveProject("p1", listOf("p1"), rowsLoaded = true, reinstallInProgress = false))
        assertTrue(shouldClearHarnessActiveProject("p1", listOf("p2"), rowsLoaded = true, reinstallInProgress = false))
        assertFalse(shouldClearHarnessActiveProject("p1", emptyList(), rowsLoaded = true, reinstallInProgress = true))
        assertFalse(shouldClearHarnessActiveProject(null, listOf("p2"), rowsLoaded = true, reinstallInProgress = false))
    }

    @Test
    fun newlyCreatedProjectStaysSelectedWhileRoomLoadsItsRow() {
        // Rows are loaded but the new row has not been emitted yet: the pending id protects it.
        assertFalse(shouldClearHarnessActiveProject("new", listOf("p1"), rowsLoaded = true, reinstallInProgress = false, pendingCreatedIds = setOf("new")))
        // Once the grace period drops the pending id (row never arrived) it is cleared as before.
        assertTrue(shouldClearHarnessActiveProject("new", listOf("p1"), rowsLoaded = true, reinstallInProgress = false, pendingCreatedIds = emptySet()))
        // Another project's pending id does not protect this one.
        assertTrue(shouldClearHarnessActiveProject("old", listOf("p1"), rowsLoaded = true, reinstallInProgress = false, pendingCreatedIds = setOf("new")))
    }
}
