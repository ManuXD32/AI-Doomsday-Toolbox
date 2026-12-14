package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.DELETE
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.EXPORT
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.FORCE_STOP
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.OPEN
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.RECREATE
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.RENAME
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.START
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.STOP
import com.example.llamadroid.ui.agent.harness.HarnessEnvironmentAction.UPDATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which actions the shared environment card shows in each runtime state. */
class HarnessEnvironmentCardActionsTest {
    private fun row(
        status: HarnessRuntimeStatus,
        canStart: Boolean = false,
        canStop: Boolean = false,
        canForceStop: Boolean = false,
        needsUpdate: Boolean = false,
        canUpdate: Boolean = false,
    ) = HarnessRuntimeInstallationUi(
        id = "env",
        name = "Env",
        status = status,
        canStart = canStart,
        canStop = canStop,
        canForceStop = canForceStop,
        needsUpdate = needsUpdate,
        canUpdate = canUpdate,
    )

    private fun shown(row: HarnessRuntimeInstallationUi, selected: Boolean = true, busy: Boolean = false) =
        harnessEnvironmentActions(row, selected, busy).map { it.action }

    private val menu = listOf(RENAME, RECREATE, EXPORT, DELETE)

    @Test
    fun stoppedShowsStartAndMenuOnly() {
        assertEquals(listOf(START) + menu, shown(row(HarnessRuntimeStatus.STOPPED, canStart = true)))
    }

    @Test
    fun runningShowsStopAndForceStopOnlyInTheMenu() {
        val items = harnessEnvironmentActions(
            row(HarnessRuntimeStatus.RUNNING, canStop = true, canForceStop = true), selected = true, rowBusy = false,
        )
        assertEquals(listOf(STOP, FORCE_STOP) + menu, items.map { it.action })
        assertTrue(items.first { it.action == FORCE_STOP }.inMenu)
        assertFalse(items.first { it.action == STOP }.inMenu)
    }

    @Test
    fun forceStopIsAButtonWhileStoppingStartingOrStuckAndNeverWhenStopped() {
        fun forceItem(status: HarnessRuntimeStatus, canStart: Boolean = false, canStop: Boolean = false) =
            harnessEnvironmentActions(
                row(status, canStart = canStart, canStop = canStop, canForceStop = true), selected = true, rowBusy = false,
            ).firstOrNull { it.action == FORCE_STOP }
        assertEquals(listOf(FORCE_STOP) + menu, shown(row(HarnessRuntimeStatus.STOPPING, canForceStop = true)))
        assertFalse(forceItem(HarnessRuntimeStatus.STOPPING)!!.inMenu)
        assertFalse(forceItem(HarnessRuntimeStatus.STARTING, canStop = true)!!.inMenu)
        assertFalse(forceItem(HarnessRuntimeStatus.ERROR, canStart = true)!!.inMenu)
        assertFalse(forceItem(HarnessRuntimeStatus.INTERRUPTED, canStart = true)!!.inMenu)
        assertTrue(forceItem(HarnessRuntimeStatus.RUNNING, canStop = true)!!.inMenu)
        assertEquals(null, forceItem(HarnessRuntimeStatus.STOPPED, canStart = true))
    }

    @Test
    fun updateAppearsOnlyWhenOutdatedAndFollowsCanUpdate() {
        val outdated = row(HarnessRuntimeStatus.STOPPED, canStart = true, needsUpdate = true, canUpdate = true)
        assertEquals(listOf(START, UPDATE) + menu, shown(outdated))
        val blocked = harnessEnvironmentActions(outdated.copy(canUpdate = false), selected = true, rowBusy = false)
        assertFalse(blocked.first { it.action == UPDATE }.enabled)
        assertFalse(UPDATE in shown(row(HarnessRuntimeStatus.STOPPED, canStart = true)))
    }

    @Test
    fun unselectedEnvironmentOffersOpenInTheMenu() {
        assertTrue(OPEN in shown(row(HarnessRuntimeStatus.STOPPED, canStart = true), selected = false))
        assertFalse(OPEN in shown(row(HarnessRuntimeStatus.STOPPED, canStart = true), selected = true))
    }

    @Test
    fun busyRowDisablesEverythingExceptStop() {
        val items = harnessEnvironmentActions(
            row(HarnessRuntimeStatus.STOPPED, canStart = true, needsUpdate = true, canUpdate = true),
            selected = false,
            rowBusy = true,
        )
        assertTrue(items.none { it.enabled })
        val running = harnessEnvironmentActions(
            row(HarnessRuntimeStatus.RUNNING, canStop = true), selected = true, rowBusy = true,
        )
        assertTrue(running.first { it.action == STOP }.enabled)
    }

    @Test
    fun lifecycleAndExportCanBeHiddenForTheStartScreen() {
        val items = harnessEnvironmentActions(
            row(HarnessRuntimeStatus.STOPPED, canStart = true),
            selected = true,
            rowBusy = false,
            showLifecycle = false,
            exportAvailable = false,
        ).map { it.action }
        assertEquals(listOf(RENAME, RECREATE, DELETE), items)
    }
}
