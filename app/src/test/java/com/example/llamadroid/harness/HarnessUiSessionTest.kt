package com.example.llamadroid.harness

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class HarnessUiSessionTest {
    private val parentJob = SupervisorJob()
    private val parent = CoroutineScope(parentJob + Dispatchers.Default)

    @After fun tearDown() { parent.cancel() }

    private class FakeControl : HarnessUiStreamControl {
        val pauses = AtomicInteger()
        val resumes = AtomicInteger()
        val closes = AtomicInteger()
        override fun pauseStreams() { pauses.incrementAndGet() }
        override suspend fun resumeStreams() { resumes.incrementAndGet() }
        override fun close() { closes.incrementAndGet() }
    }

    private class FakeHost : HarnessUiHost {
        var request: CompletableDeferred<JsonObject>? = null
        override fun openOriginalWebUi() = Unit
        override fun openChats() = Unit
        override fun openJournal() = Unit
        override fun openLegacyHistory() = Unit
        override fun openWorkspaceBrowser() = Unit
        override fun openReferencePicker(captured: HarnessSessionScope) = Unit
        override fun openAttachmentPicker(sessionId: String) = Unit
        override fun openProjectIntegration(captured: HarnessSessionScope) = Unit
        override fun showDownloaded(file: HarnessDownloadedFile) = Unit
        override fun showInlineDocument(request: HarnessInlineDocumentRequest) = Unit
        override fun showError() = Unit
        override fun chooseWorkspace(request: CompletableDeferred<JsonObject>) { this.request = request }
    }

    private fun session(revision: Long = 1, pauseMs: Long = 40, control: FakeControl = FakeControl()) =
        HarnessUiSession(revision, parent, pauseMs, Dispatchers.Unconfined).also { it.bind(control) }

    private fun eventually(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 3_000_000_000L
        while (System.nanoTime() < deadline) { if (condition()) return; Thread.sleep(5) }
        assertTrue("condition not reached", condition())
    }

    @Test fun sameRevisionReusesAndNewRevisionClosesTheOldSession() {
        val created = mutableListOf<HarnessUiSession>()
        val holder = HarnessUiSessionHolder { revision -> session(revision).also { created += it } }
        val first = holder.get(1)
        assertSame(first, holder.get(1))
        val second = holder.get(2)
        assertNotSame(first, second)
        assertTrue(first.closed)
        assertFalse(second.closed)
        assertEquals(2, created.size)
    }

    @Test fun discardClosesTheSessionAndTheControllerOnce() {
        val control = FakeControl()
        val holder = HarnessUiSessionHolder { revision -> session(revision, control = control) }
        val current = holder.get(1)
        holder.close()
        holder.close()
        assertTrue(current.closed)
        assertEquals(1, control.closes.get())
        // A later request builds a fresh session rather than resurrecting the closed one.
        assertNotSame(current, holder.get(1))
    }

    @Test fun staleTokenCannotDetachANewerScreen() {
        val session = session()
        val old = session.attach(FakeHost())
        val new = session.attach(FakeHost())
        assertFalse(session.detach(old))
        assertTrue(session.isAttached(new))
        assertTrue(session.detach(new))
        assertFalse(session.isAttached(new))
    }

    @Test fun detachCancelsThePendingWorkspaceRequest() = runBlocking {
        val session = session()
        val host = FakeHost()
        val token = session.attach(host)
        val waiting = parent.launch(Dispatchers.Unconfined) { runCatching { session.requestWorkspace() } }
        eventually { host.request != null }
        assertTrue(host.request!!.isActive)
        session.detach(token)
        assertTrue(host.request!!.isCancelled)
        waiting.join()
    }

    @Test fun requestWithoutAScreenFailsInsteadOfHanging() = runBlocking {
        val session = session()
        val failure = runCatching { session.requestWorkspace() }.exceptionOrNull()
        assertEquals(HARNESS_UI_DETACHED, failure?.message)
    }

    @Test fun streamsPauseAfterTheDelayAndResumeOnReturn() {
        val control = FakeControl()
        val session = session(pauseMs = 30, control = control)
        val token = session.attach(FakeHost())
        session.detach(token)
        eventually { control.pauses.get() == 1 }
        session.attach(FakeHost())
        eventually { control.resumes.get() == 1 }
    }

    @Test fun returningBeforeTheDelayNeverPauses() {
        val control = FakeControl()
        val session = session(pauseMs = 200, control = control)
        val token = session.attach(FakeHost())
        session.detach(token)
        session.attach(FakeHost())
        Thread.sleep(300)
        assertEquals(0, control.pauses.get())
        assertEquals(0, control.resumes.get())
    }

    @Test fun onlyAFreshSessionIsSeededFromSavedIds() {
        val fresh = session()
        fresh.seedFromSaved("project-a", "chat-a", "FILES")
        assertEquals("project-a", fresh.activeProjectId.value)
        assertEquals("FILES", fresh.lastTab.value)
        assertEquals("chat-a", fresh.takeRestoreSession())
        assertNull(fresh.takeRestoreSession())

        val live = session()
        live.setActiveProject("project-live")
        live.seedFromSaved(null, null, null)
        live.seedFromSaved("project-old", "chat-old", "TERMINAL")
        assertEquals("project-live", live.activeProjectId.value)
        assertNull(live.pendingRestoreSession)
    }
}
