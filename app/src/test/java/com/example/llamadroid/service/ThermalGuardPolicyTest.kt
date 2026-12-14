package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThermalGuardPolicyTest {
    @Test fun pausesAtThreshold() {
        assertEquals(ThermalAction.PAUSE, ThermalGuardPolicy.next(false, 85f, true))
        assertEquals(ThermalAction.NONE, ThermalGuardPolicy.next(false, 84.9f, true))
    }

    @Test fun hysteresisKeepsPausedBetweenThresholds() {
        assertEquals(ThermalAction.NONE, ThermalGuardPolicy.next(true, 78f, true))
        assertEquals(ThermalAction.RESUME, ThermalGuardPolicy.next(true, 70f, true))
    }

    @Test fun disabledResumesAndNeverPauses() {
        assertEquals(ThermalAction.RESUME, ThermalGuardPolicy.next(true, 90f, false))
        assertEquals(ThermalAction.NONE, ThermalGuardPolicy.next(false, 95f, false))
    }

    @Test fun unknownTemperatureDoesNothing() {
        assertEquals(ThermalAction.NONE, ThermalGuardPolicy.next(true, null, true))
    }

    @Test fun picksCpuZoneAndIgnoresBattery() {
        val t = ThermalGuardPolicy.maxCpuTemperature(listOf("battery" to 40f, "cpu-1-0" to 88f, "cpuss-0" to 80f, "gpuss" to 95f))
        assertEquals(88f, t)
        assertEquals(60f, ThermalGuardPolicy.maxCpuTemperature(listOf("battery" to 40f, "foo" to 60f, "gpuss" to 95f)))
        assertNull(ThermalGuardPolicy.maxCpuTemperature(listOf("cpu" to null)))
    }
}
