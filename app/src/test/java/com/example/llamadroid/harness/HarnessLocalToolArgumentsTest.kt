package com.example.llamadroid.harness

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessLocalToolArgumentsTest {
    @Test
    fun dropsJustificationWithoutSandboxPermissions() {
        val out = JSONObject(HarnessLocalToolArguments.normalize("""{"command":"ls","justification":"need it"}"""))
        assertFalse(out.has("justification"))
        assertEquals("ls", out.getString("command"))
    }

    @Test
    fun dropsBlankSandboxPermissionsTogetherWithJustification() {
        val out = JSONObject(HarnessLocalToolArguments.normalize("""{"command":"ls","sandbox_permissions":"","justification":"x"}"""))
        assertFalse(out.has("justification"))
        assertFalse(out.has("sandbox_permissions"))
    }

    @Test
    fun keepsValidEscalationPair() {
        val raw = """{"command":"ls","sandbox_permissions":"require_escalated","justification":"x"}"""
        assertEquals(raw, HarnessLocalToolArguments.normalize(raw))
    }

    @Test
    fun leavesPlainArgumentsAndGarbageUntouched() {
        val plain = """{"command":"ls"}"""
        assertEquals(plain, HarnessLocalToolArguments.normalize(plain))
        assertEquals("not json justification", HarnessLocalToolArguments.normalize("not json justification"))
        assertTrue(HarnessLocalToolArguments.normalize("""{"justification":"a"}""") == "{}")
    }
}
