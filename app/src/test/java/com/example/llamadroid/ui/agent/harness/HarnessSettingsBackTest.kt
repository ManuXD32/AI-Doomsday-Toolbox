package com.example.llamadroid.ui.agent.harness

import org.junit.Assert.assertEquals
import org.junit.Test

class HarnessSettingsBackTest {
    @Test
    fun backWalksUpOneLevelAtATime() {
        assertEquals("", harnessSettingsParent(""))
        assertEquals("", harnessSettingsParent("models"))
        assertEquals("models", harnessSettingsParent("provider:abc"))
        assertEquals("models", harnessSettingsParent("provider:add"))
        assertEquals("general", harnessSettingsParent("schema:x"))
        assertEquals("capabilities", harnessSettingsParent("capability:y"))
        assertEquals("advanced", harnessSettingsParent("permissions"))
        assertEquals("", harnessSettingsParent("advanced"))
    }
}
