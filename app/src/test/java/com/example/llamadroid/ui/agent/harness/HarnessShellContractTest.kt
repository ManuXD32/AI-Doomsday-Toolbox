package com.example.llamadroid.ui.agent.harness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HarnessShellContractTest {
    private fun approval(id: String, title: String) = HarnessApprovalUi(id = id, title = title, summary = "")
    private fun question(id: String, title: String) = HarnessQuestionUi(id = id, title = title, prompt = "")

    @Test
    fun attentionGroupsBySessionAndBoundsPreview() {
        val long = "x".repeat(300)
        val grouped = harnessSessionAttention(
            listOf(
                HarnessAttentionEntry(sessionId = "a", eventId = "e1", id = "1", question = question("q", "First")),
                HarnessAttentionEntry(sessionId = "a", eventId = "e2", id = "2", approval = approval("p", long)),
                HarnessAttentionEntry(sessionId = "b", eventId = "e3", id = "3", approval = approval("p2", "Run ls")),
            )
        )
        val a = grouped.getValue("a")
        assertEquals(1, a.questions)
        assertEquals(1, a.approvals)
        assertEquals(2, a.total)
        assertEquals(120, a.previewTitle?.length)
        assertEquals("Run ls", grouped.getValue("b").previewTitle)
        assertNull(grouped["c"])
    }

    @Test
    fun rowStatusPrefersAttentionOverRunning() {
        val running = HarnessSessionUiState(id = "a", title = "t", projectFolder = "p", backendLabel = "", isRunning = true)
        assertEquals(HarnessSessionStatusKind.WORKING, harnessRowStatus(running, null))
        assertEquals(HarnessSessionStatusKind.NEEDS_YOU, harnessRowStatus(running, HarnessSessionAttentionUi(approvals = 1)))
        assertEquals(HarnessSessionStatusKind.IDLE, harnessRowStatus(running.copy(isRunning = false), HarnessSessionAttentionUi()))
    }

    @Test
    fun selectedStatusOrder() {
        val base = NativeHarnessUiState(selectedSessionId = "a")
        assertEquals(HarnessSessionStatusKind.IDLE, harnessSelectedStatus(base))
        assertEquals(HarnessSessionStatusKind.IDLE, harnessSelectedStatus(NativeHarnessUiState(canCancelTurn = true)))
        assertEquals(HarnessSessionStatusKind.WORKING, harnessSelectedStatus(base.copy(canCancelTurn = true)))
        assertEquals(
            HarnessSessionStatusKind.NEEDS_YOU,
            harnessSelectedStatus(base.copy(canCancelTurn = true, approvals = listOf(approval("p", "x")))),
        )
        assertEquals(
            HarnessSessionStatusKind.STOPPING,
            harnessSelectedStatus(base.copy(isStoppingTurn = true, approvals = listOf(approval("p", "x")))),
        )
    }
}
