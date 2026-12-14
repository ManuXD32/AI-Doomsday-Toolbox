package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NativeHarnessRecurringKindLabelTest {
    @Test
    fun knownKindsMapToTheirOwnLabels() {
        assertEquals(R.string.harness_schedule_kind_daily, nativeHarnessRecurringKindLabelRes("daily"))
        assertEquals(R.string.harness_schedule_kind_weekly, nativeHarnessRecurringKindLabelRes("weekly"))
        assertEquals(R.string.harness_schedule_kind_cron, nativeHarnessRecurringKindLabelRes("cron"))
        assertEquals(R.string.harness_schedule_kind_rrule, nativeHarnessRecurringKindLabelRes("rrule"))
    }

    @Test
    fun unknownKindsFallBackToGenericLabel() {
        val generic = R.string.harness_schedule_kind_recurring
        assertEquals(generic, nativeHarnessRecurringKindLabelRes("monthly"))
        assertEquals(generic, nativeHarnessRecurringKindLabelRes(""))
        assertNotEquals(generic, nativeHarnessRecurringKindLabelRes("daily"))
    }
}
