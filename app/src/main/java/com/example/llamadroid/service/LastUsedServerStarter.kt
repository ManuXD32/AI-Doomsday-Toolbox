package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.model.LlamaServerEntity

/** Result of starting the chat server from the dashboard or the watch. */
sealed class LastUsedServerStartResult {
    data class Started(val server: LlamaServerEntity) : LastUsedServerStartResult()

    /** No chat server exists yet; the user must create one in Chats. */
    data object NoServer : LastUsedServerStartResult()

    /** The target server is remote or not app-managed, so this device cannot start it. */
    data class NotStartable(val server: LlamaServerEntity) : LastUsedServerStartResult()

    data class Failed(val message: String) : LastUsedServerStartResult()
}

/** Pure rule: only app-managed cards and loopback llama-server rows are started on this device. */
internal fun isLocallyStartableServer(server: LlamaServerEntity): Boolean =
    server.managedServerCardId != null ||
        (server.isLlamaServerEngine() && isNativeChatLoopbackHost(server.host))

/**
 * Starts the last-used (or an explicitly chosen) chat server through the same managed path the
 * chat uses ([NativeChatLocalServerStarter]); never reads the global LLM settings to build a launch.
 */
class LastUsedServerStarter(
    context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context.applicationContext),
    private val starter: NativeChatLocalServerStarter = NativeChatLocalServerStarter(context.applicationContext, database = database)
) {
    private val context = context.applicationContext

    /** [preferredServerId] (for example the watch selection) wins when it still exists. */
    suspend fun start(preferredServerId: Long? = null): LastUsedServerStartResult {
        val dao = database.llamaServerDao()
        val server = preferredServerId?.let { dao.getServerById(it) } ?: dao.getLastUsedServer()
            ?: return LastUsedServerStartResult.NoServer
        if (!isLocallyStartableServer(server)) return LastUsedServerStartResult.NotStartable(server)
        return try {
            starter.ensureReady(server, NativeChatServerStartRequest(userInitiated = true))
            LastUsedServerStartResult.Started(server)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            LastUsedServerStartResult.Failed(error.message.orEmpty().ifBlank { error.javaClass.simpleName })
        }
    }

    /** Localized text for a non-success result, or null when started. */
    fun messageFor(result: LastUsedServerStartResult): String? = when (result) {
        is LastUsedServerStartResult.Started -> null
        LastUsedServerStartResult.NoServer -> context.getString(R.string.last_used_server_none)
        is LastUsedServerStartResult.NotStartable ->
            context.getString(R.string.last_used_server_not_local, result.server.name)
        is LastUsedServerStartResult.Failed -> result.message
    }
}
