package com.example.llamadroid.ui.ai.llama.servers

import com.example.llamadroid.service.LlamaServerLaunchProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerProfileEditorLogicTest {
    private val exists: (String) -> Boolean = { true }
    private val argsOk: (String, String) -> Boolean = { _, _ -> true }
    private val profile = LlamaServerLaunchProfile(modelPath = "/m/a.gguf")

    @Test
    fun `valid profile with blank port has no errors`() {
        assertTrue(validateProfileEditor(profile, "", emptySet(), exists, argsOk).isEmpty())
    }

    @Test
    fun `missing model blank model vision without projector and bad port are reported`() {
        assertEquals(
            setOf(ProfileEditorError.MODEL_NOT_SELECTED),
            validateProfileEditor(LlamaServerLaunchProfile(), "", emptySet(), exists, argsOk)
        )
        assertTrue(ProfileEditorError.MODEL_FILE_MISSING in
            validateProfileEditor(profile, "", emptySet(), { false }, argsOk))
        assertTrue(ProfileEditorError.MMPROJ_FILE_MISSING in
            validateProfileEditor(profile.copy(visionEnabled = true), "", emptySet(), exists, argsOk))
        assertTrue(ProfileEditorError.PORT_INVALID in validateProfileEditor(profile, "99999", emptySet(), exists, argsOk))
        assertTrue(ProfileEditorError.PORT_IN_USE in validateProfileEditor(profile, "8081", setOf(8081), exists, argsOk))
        assertTrue(ProfileEditorError.FLAGS_INVALID in
            validateProfileEditor(profile, "", emptySet(), exists) { _, _ -> false })
        assertTrue(ProfileEditorError.DRAFT_FILE_MISSING in
            validateProfileEditor(profile.copy(draftModelPath = "/m/d.gguf"), "", emptySet(), { it == "/m/a.gguf" }, argsOk))
    }

    @Test
    fun `save profile keeps lan or loopback host and takes the chosen port`() {
        val saved = profileForSave(profile.copy(host = "0.0.0.0", serverPort = 8080), 9100, inheritEngine = false)
        assertEquals("0.0.0.0", saved.host)
        assertEquals(9100, saved.serverPort)
        assertEquals("127.0.0.1", profileForSave(profile.copy(host = "127.0.0.1"), null, inheritEngine = false).host)
        assertEquals("127.0.0.1", profileForSave(profile.copy(host = "192.168.1.5"), null, inheritEngine = false).host)
        assertEquals("127.0.0.1", profileForSave(profile.copy(host = ""), null, inheritEngine = false).host)
        assertEquals(8080, profileForSave(profile.copy(serverPort = 8080), null, inheritEngine = false).serverPort)
    }

    @Test
    fun `fingerprint changes only when the profile changes`() {
        assertEquals(profileFingerprint(profile), profileFingerprint(profile.copy()))
        assertFalse(profileFingerprint(profile) == profileFingerprint(profile.copy(contextSize = 1234)))
    }

    @Test
    fun `suggested name follows the model until the user types one`() {
        assertEquals("Qwen3-4B", suggestedServerName("", false, "/m/Qwen3-4B.gguf"))
        assertEquals("Mine", suggestedServerName("Mine", true, "/m/Qwen3-4B.gguf"))
        assertEquals("Qwen3-4B", suggestedServerName("", true, "/m/Qwen3-4B.gguf"))
    }

    @Test
    fun `new server defaults are loopback built-ins or a normalized copy`() {
        assertEquals(LlamaServerLaunchProfile(), newServerDefaults())
        assertFalse(isRemoteServerHost(newServerDefaults().host))
        val copy = newServerDefaults(profile.copy(contextSize = 4096, host = "0.0.0.0"))
        assertEquals(4096, copy.contextSize)
        assertEquals("/m/a.gguf", copy.modelPath)
        assertTrue(isRemoteServerHost(copy.host))
        assertEquals("127.0.0.1", newServerDefaults(profile.copy(host = "10.0.0.2")).host)
    }

    @Test
    fun `preset overwrite names the servers that use it`() {
        fun card(name: String, preset: Long) = com.example.llamadroid.data.model.LlamaServerCardEntity(
            name = name, savedCommandId = preset, presetNameSnapshot = name, port = 10000)
        val cards = listOf(card("B", 1), card("A", 1), card("C", 2))
        assertEquals(listOf("A", "B"), serverNamesUsingPreset(cards, 1))
        assertTrue(serverNamesUsingPreset(cards, 9).isEmpty())
    }

    @Test
    fun `engine inherits General when on and overrides when off`() {
        val picked = profile.copy(nativeBinarySelection = "cpu_dotprod")
        assertEquals(null, profileForSave(picked, null, inheritEngine = true).nativeBinarySelection)
        assertEquals("cpu_dotprod", profileForSave(picked, null, inheritEngine = false).nativeBinarySelection)
        assertEquals(null, newServerDefaults().nativeBinarySelection)
    }

    @Test
    fun `fingerprint differs when the engine switch is toggled`() {
        val picked = profile.copy(nativeBinarySelection = "auto")
        assertTrue(
            profileFingerprint(withEngineInheritance(picked, true)) !=
                profileFingerprint(withEngineInheritance(picked, false))
        )
    }
}
