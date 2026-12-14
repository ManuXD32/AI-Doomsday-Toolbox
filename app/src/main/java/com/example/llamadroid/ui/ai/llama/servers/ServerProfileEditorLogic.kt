package com.example.llamadroid.ui.ai.llama.servers

import com.example.llamadroid.service.LlamaServerLaunchProfile
import com.google.gson.Gson
import com.google.gson.JsonParser

/** Draft preferences file backing the full-screen server profile editor (isolated from global settings). */
internal const val SERVER_PROFILE_DRAFT_PREFS = "llm_server_profile_draft"

/** Reasons the server profile editor cannot be saved yet; each maps to one inline message. */
enum class ProfileEditorError {
    MODEL_NOT_SELECTED,
    MODEL_FILE_MISSING,
    MMPROJ_FILE_MISSING,
    DRAFT_FILE_MISSING,
    PORT_INVALID,
    PORT_IN_USE,
    FLAGS_INVALID
}

/**
 * @param portText blank means "pick a free port"
 * @param usedPorts ports of the other local servers
 * @param fileExists readable-file check, injected so tests need no filesystem
 */
fun validateProfileEditor(
    profile: LlamaServerLaunchProfile,
    portText: String,
    usedPorts: Set<Int>,
    fileExists: (String) -> Boolean,
    argumentsValid: (flags: String, template: String) -> Boolean
): Set<ProfileEditorError> {
    val errors = linkedSetOf<ProfileEditorError>()
    if (profile.modelPath.isBlank()) errors += ProfileEditorError.MODEL_NOT_SELECTED
    else if (!fileExists(profile.modelPath)) errors += ProfileEditorError.MODEL_FILE_MISSING
    if ((profile.visionEnabled || profile.videoEnabled) && profile.mmprojPath?.let(fileExists) != true) {
        errors += ProfileEditorError.MMPROJ_FILE_MISSING
    }
    if (!profile.draftModelPath.isNullOrBlank() && !fileExists(profile.draftModelPath)) {
        errors += ProfileEditorError.DRAFT_FILE_MISSING
    }
    if (portText.isNotBlank()) {
        val port = portText.trim().toIntOrNull()
        if (port == null || port !in 1..65535) errors += ProfileEditorError.PORT_INVALID
        else if (port in usedPorts) errors += ProfileEditorError.PORT_IN_USE
    }
    if (!argumentsValid(profile.customFlags.orEmpty(), profile.commandTemplate.orEmpty())) {
        errors += ProfileEditorError.FLAGS_INVALID
    }
    return errors
}

const val SERVER_HOST_LOOPBACK = "127.0.0.1"
const val SERVER_HOST_LAN = "0.0.0.0"

/** Only loopback or all-interfaces is allowed for a managed server; anything else becomes loopback. */
fun normalizedServerHost(host: String?): String =
    if (host?.trim() == SERVER_HOST_LAN) SERVER_HOST_LAN else SERVER_HOST_LOOPBACK

/** Whether the profile's host exposes the server to other devices on the network. */
fun isRemoteServerHost(host: String?): Boolean = normalizedServerHost(host) == SERVER_HOST_LAN

/**
 * Engine inheritance: when [inheritEngine] is on the profile stores no engine (null) and the server launches with the
 * engine from Settings -> General; otherwise the draft's selection is saved and overrides General.
 */
fun withEngineInheritance(profile: LlamaServerLaunchProfile, inheritEngine: Boolean): LlamaServerLaunchProfile =
    if (inheritEngine) profile.copy(nativeBinarySelection = null) else profile

/**
 * Applies the chosen port (or null for auto) on save. The host stays whatever the editor's "Remote access"
 * switch chose, limited to 0.0.0.0 (LAN) or 127.0.0.1 (this phone only). The engine is null when [inheritEngine].
 */
fun profileForSave(
    captured: LlamaServerLaunchProfile,
    requestedPort: Int?,
    inheritEngine: Boolean,
    hexagonNoHost: Boolean? = captured.hexagonNoHost
): LlamaServerLaunchProfile = withEngineInheritance(
    captured.copy(
        host = normalizedServerHost(captured.host),
        serverPort = requestedPort ?: captured.serverPort,
        hexagonNoHost = hexagonNoHost
    ),
    inheritEngine
)

/**
 * Starting profile of a NEW server: built-in defaults (loopback only), or a copy of [copyFrom] when the user
 * duplicates an existing server. The global LLM settings are never read.
 */
fun newServerDefaults(copyFrom: LlamaServerLaunchProfile? = null): LlamaServerLaunchProfile =
    copyFrom?.copy(host = normalizedServerHost(copyFrom.host)) ?: LlamaServerLaunchProfile()

/** Names of the server cards whose launch profile is the saved command [presetId] (overwrite warning). */
fun serverNamesUsingPreset(cards: List<com.example.llamadroid.data.model.LlamaServerCardEntity>, presetId: Long): List<String> =
    cards.filter { it.savedCommandId == presetId }.map { it.name }.sorted()

/** Stable text form of a profile, used to detect unsaved edits. */
fun profileFingerprint(profile: LlamaServerLaunchProfile): String = Gson().toJson(profile)

/**
 * Applies only the fields the user changed in the editor ([edited] vs the [baselineJson] fingerprint taken right after
 * seeding) onto the profile [stored] in the database now. Untouched fields keep their stored values, including fields
 * the draft settings store does not carry, and values another flow wrote while the editor was open.
 * Gson drops null fields, so a key present in the baseline but missing from [edited] means the user cleared it.
 */
fun mergeEditedProfile(
    stored: LlamaServerLaunchProfile,
    baselineJson: String,
    edited: LlamaServerLaunchProfile
): LlamaServerLaunchProfile {
    val gson = Gson()
    val baseline = runCatching { JsonParser.parseString(baselineJson).asJsonObject }.getOrNull() ?: return edited
    val editedTree = gson.toJsonTree(edited).asJsonObject
    val merged = gson.toJsonTree(stored).asJsonObject
    for (key in baseline.keySet() + editedTree.keySet()) {
        val value = editedTree.get(key)
        if (value == baseline.get(key)) continue
        if (value == null) merged.remove(key) else merged.add(key, value)
    }
    return gson.fromJson(merged, LlamaServerLaunchProfile::class.java)
}

/** Name suggested for a new server: the model file name unless the user typed their own. */
fun suggestedServerName(currentName: String, nameTouched: Boolean, modelPath: String): String =
    if (nameTouched && currentName.isNotBlank()) currentName else defaultServerName(modelPath)

/** Route used to open the editor: [cardId] -1 means a new server, [modelPath] pre-selects a model. */
fun serverProfileEditorRoute(cardId: Long?, modelPath: String?): String =
    "server_profile_editor?cardId=${cardId ?: -1L}&modelPath=${android.net.Uri.encode(modelPath.orEmpty())}"

/**
 * Opens the full-screen server profile editor (`cardId` null = new server, `modelPath` pre-selects a
 * model). Provided by the app NavHost so every server sheet can reach the route without a NavController.
 */
val LocalServerProfileEditorOpener =
    androidx.compose.runtime.staticCompositionLocalOf<(cardId: Long?, modelPath: String?) -> Unit> { { _, _ -> } }

/**
 * One-shot request set by "new server for a new chat" entry points (New chat sheet, Home "Chat with a
 * model") right before opening the editor for a NEW server. The editor consumes it on entry and, after
 * saving, creates a chat bound to the new server and opens it.
 */
object PendingServerChatRequest {
    private val pending = java.util.concurrent.atomic.AtomicBoolean(false)
    fun request() = pending.set(true)
    fun consume(): Boolean = pending.getAndSet(false)
}

/** Creates a chat bound to the freshly created server row and returns its id. */
internal suspend fun createChatForNewServer(context: android.content.Context, rowId: Long, title: String): Long =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val db = com.example.llamadroid.data.db.AppDatabase.getDatabase(context)
        val repository = com.example.llamadroid.data.repository.LlamaRepository(
            db.llamaServerDao(), db.llamaChatDao(), db.llamaChatFolderDao(), db.llamaMessageDao()
        )
        val entity = db.llamaServerDao().getServerById(rowId)
        val chatId = repository.createChat(
            title = title,
            contextSize = 0,
            apiParams = com.example.llamadroid.chat.cards.ChatCardsDefaults.applyToNewChatParams(
                context, com.example.llamadroid.ui.ai.llama.chatlist.newChatApiParamsForServer(entity)),
            serverId = rowId,
            persistKvCache = com.example.llamadroid.ui.ai.llama.chatlist.defaultPersistKvCacheForServer(entity)
        )
        db.llamaServerDao().updateLastUsed(rowId)
        chatId
    }
