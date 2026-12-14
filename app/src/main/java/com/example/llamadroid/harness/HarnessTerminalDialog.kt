package com.example.llamadroid.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.llamadroid.R
import com.example.llamadroid.service.WorkspaceTerminalUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** True while [terminalId] has a live attach stream; input and resizes are dropped otherwise. */
private fun HarnessTerminals.isLive(sessionId: String?, terminalId: String?): Boolean =
    sessionId != null && terminalId != null &&
        states.value[sessionId]?.firstOrNull { it.sessionId == terminalId }?.isConnected == true

/**
 * Builds the native adapter for one terminal. Keystrokes are typed input; emulator replies are not
 * (viewing an agent terminal must not take control); nothing is sent while the stream is down.
 */
@Composable
private fun rememberHarnessTerminalAdapter(
    runtime: HarnessAppRuntime,
    ownerId: String?,
    terminalId: String?,
    onFailed: () -> Unit,
    performResize: (suspend () -> Unit) -> Unit,
): HarnessTermuxTransportAdapter {
    val context = LocalContext.current.applicationContext
    val repository = runtime.terminals
    val scope = rememberCoroutineScope()
    val adapter = remember(ownerId, terminalId) {
        HarnessTermuxTransportAdapter(
            initialFontSizeSp = loadHarnessTerminalFontSize(context),
            onFontSizeChanged = { saveHarnessTerminalFontSize(context, it) },
            onWrite = { data ->
                if (repository.isLive(ownerId, terminalId)) {
                    repository.send(requireNotNull(ownerId), requireNotNull(terminalId), data, newline = false, typed = true)
                }
            },
            onTerminalReply = { data ->
                if (repository.isLive(ownerId, terminalId)) {
                    repository.send(requireNotNull(ownerId), requireNotNull(terminalId), data, newline = false, typed = false)
                }
            },
            onResize = { columns, rows ->
                if (repository.isLive(ownerId, terminalId)) {
                    performResize { repository.resize(requireNotNull(ownerId), requireNotNull(terminalId), columns, rows) }
                }
            },
            onFailure = { error ->
                scope.launch {
                    onFailed()
                    runtime.diagnostics.event(ownerId, "terminal_transport", "FAILED", errorCode = error.javaClass.simpleName)
                }
            },
        )
    }
    adapter.setOnResnapshotRequested {
        if (ownerId != null && terminalId != null) {
            repository.attach(ownerId, terminalId, reconnect = true, transport = adapter)
        }
    }
    return adapter
}

/** The retained explorer opens the same terminal identities seen by the original Web UI. */
@Composable
fun HarnessTerminalDialog(conversationId: Long, onDismiss: () -> Unit, initialDirectory: String? = null) {
    val context = LocalContext.current
    val runtime = remember { HarnessAppRuntime.get(context) }
    val repository = runtime.terminals
    val scope = rememberCoroutineScope()
    val all by repository.states.collectAsState()
    var sessionId by remember(conversationId) { mutableStateOf<String?>(null) }
    var selected by remember(conversationId) { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var showShells by remember { mutableStateOf(false) }
    var shells by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    val sessions = sessionId?.let(all::get).orEmpty()
    val current = pickCurrentTerminal(repository, sessionId, sessions, selected)
    fun perform(block: suspend () -> Unit) { scope.launch {
        try { failed = false; block() }
        catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { failed = true; runtime.diagnostics.event(sessionId, "terminal_action", "FAILED", errorCode = error.javaClass.simpleName) }
    } }
    val nativeTransport = rememberHarnessTerminalAdapter(runtime, sessionId, current?.sessionId, { failed = true }, ::perform)
    LaunchedEffect(conversationId) {
        try {
            val id = requireNotNull(runtime.dao.sessionForConversation(conversationId)).harnessSessionId
            sessionId = id
            // "Open terminal here" always starts a fresh shell and changes into the folder once attached.
            val opened = if (initialDirectory != null) {
                HarnessTerminals.OpenedShell(repository.create(id, attach = false), created = true)
            } else repository.openUserShell(id)
            selected = opened.id
            repository.refresh(id)
            if (opened.created && initialDirectory != null) {
                launch { runCatching { repository.changeDirectory(id, opened.id, initialDirectory) } }
            }
            while (isActive) {
                try { repository.refresh(id); failed = false }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed = true }
                delay(3_000)
            }
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { failed = true }
    }
    LaunchedEffect(current?.sessionId, sessionId) {
        current?.let { terminal -> sessionId?.let { repository.attach(it, terminal.sessionId, transport = nativeTransport) } }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Card(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            HarnessTerminalScreen(
                workspaceRoot = current?.workspaceRoot.orEmpty(),
                state = current,
                sessions = sessions,
                allowMultipleSessions = true,
                transport = nativeTransport.takeIf { current != null },
                onSend = { input -> current?.let { perform { repository.send(requireNotNull(sessionId), it.sessionId, input) } } },
                onSpecialKey = { input -> current?.let { perform { repository.send(requireNotNull(sessionId), it.sessionId, input, false) } } },
                onInterrupt = { current?.let { perform { repository.send(requireNotNull(sessionId), it.sessionId, "\u0003", false) } } },
                onClear = { current?.let { repository.clear(requireNotNull(sessionId), it.sessionId) } },
                onStop = { current?.let { perform { repository.close(requireNotNull(sessionId), it.sessionId) } } },
                onReconnect = { perform {
                    val id = requireNotNull(sessionId)
                    repository.refresh(id)
                    current?.let { repository.attach(id, it.sessionId, reconnect = true, transport = nativeTransport) }
                } },
                onNewSession = { perform { shells = repository.shells(requireNotNull(sessionId)); showShells = true } },
                onSelectSession = { selected = it },
                onOptions = { showOptions = true },
                autoShowKeyboard = current?.let { !repository.isAgentOwned(requireNotNull(sessionId), it.sessionId) } ?: true,
                agentOwnedIds = sessions.filter { repository.isAgentOwned(requireNotNull(sessionId), it.sessionId) }.map { it.sessionId }.toSet(),
                managementContent = {
                    if (failed) Text(stringResource(R.string.harness_terminal_failed))
                },
            )
        }
    }
    if (showShells) AlertDialog(onDismissRequest = { showShells = false }, title = { Text(stringResource(R.string.harness_terminal_choose_shell)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            shells.forEach { shell -> TextButton(onClick = { perform {
                selected = repository.create(requireNotNull(sessionId), shell.getValue("path").jsonPrimitive.content)
                showShells = false
            } }, modifier = Modifier.fillMaxWidth()) { Text(shell.getValue("name").jsonPrimitive.content) } }
        }
    }, confirmButton = { TextButton(onClick = { showShells = false }) { Text(stringResource(R.string.harness_runtime_close)) } })
    if (showOptions && current != null) {
        val terminal = current
        var title by remember(terminal.sessionId) { mutableStateOf(terminal.displayName) }
        var cols by remember(terminal.sessionId) { mutableStateOf("80") }
        var rows by remember(terminal.sessionId) { mutableStateOf("24") }
        AlertDialog(onDismissRequest = { showOptions = false }, title = { Text(stringResource(R.string.harness_terminal_options)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(120) }, label = { Text(stringResource(R.string.harness_terminal_name)) })
                OutlinedTextField(cols, { cols = it }, label = { Text(stringResource(R.string.harness_terminal_columns)) })
                OutlinedTextField(rows, { rows = it }, label = { Text(stringResource(R.string.harness_terminal_rows)) })
            }
        }, confirmButton = { TextButton(onClick = { perform {
            repository.rename(requireNotNull(sessionId), terminal.sessionId, title)
            repository.resize(requireNotNull(sessionId), terminal.sessionId, requireNotNull(cols.toIntOrNull()), requireNotNull(rows.toIntOrNull()))
            showOptions = false
        } }, enabled = title.isNotBlank() && cols.toIntOrNull()?.let { it in 2..500 } == true && rows.toIntOrNull()?.let { it in 1..200 } == true) { Text(stringResource(R.string.action_done)) } },
            dismissButton = { TextButton(onClick = { showOptions = false }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

/** The current terminal: the selected one, else the newest the user owns (never an agent-created one by default). */
private fun pickCurrentTerminal(
    repository: HarnessTerminals,
    sessionId: String?,
    sessions: List<WorkspaceTerminalUiState>,
    selected: String?,
): WorkspaceTerminalUiState? = sessions.firstOrNull { it.sessionId == selected }
    ?: sessions.lastOrNull { sessionId != null && !repository.isAgentOwned(sessionId, it.sessionId) }

/**
 * Route-owned terminal slot for NativeHarnessScreen's Terminal tab. Opening it attaches to this
 * project's user shell or creates one (never an agent-created terminal), raises the keyboard and
 * lets typing go straight to the terminal. [projectGuestPath], when the host knows it, makes a newly
 * created shell `cd` into the project folder (DSH already starts in the project folder by default).
 */
@Composable
fun HarnessTerminalRoute(
    runtime: HarnessAppRuntime,
    sessionId: String?,
    modifier: Modifier = Modifier,
    projectGuestPath: String? = null,
) {
    val repository = runtime.terminals
    val all by repository.states.collectAsState()
    // A null selection means the project has no session. Never borrow another project's PTY.
    val activeSessionId = sessionId
    val scope = rememberCoroutineScope()
    var selected by remember(activeSessionId) { mutableStateOf<String?>(null) }
    var failed by remember(activeSessionId) { mutableStateOf(false) }
    val sessions = activeSessionId?.let(all::get).orEmpty()
    val current = pickCurrentTerminal(repository, activeSessionId, sessions, selected)

    fun perform(block: suspend () -> Unit) {
        scope.launch {
            try {
                failed = false
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                failed = true
                runtime.diagnostics.event(activeSessionId, "terminal_action", "FAILED", errorCode = error.javaClass.simpleName)
            }
        }
    }

    val nativeTransport = rememberHarnessTerminalAdapter(runtime, activeSessionId, current?.sessionId, { failed = true }, ::perform)

    LaunchedEffect(activeSessionId) {
        val id = activeSessionId ?: return@LaunchedEffect
        try {
            val opened = repository.openUserShell(id)
            selected = opened.id
            repository.refresh(id)
            if (opened.created && projectGuestPath != null) {
                launch { runCatching { repository.changeDirectory(id, opened.id, projectGuestPath) } }
            }
            failed = false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
        // The periodic list only refreshes names and exit state: it never marks a stream connected.
        while (isActive) {
            delay(3_000)
            try {
                repository.refresh(id)
                failed = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
            }
        }
    }
    LaunchedEffect(activeSessionId, current?.sessionId) {
        val id = activeSessionId
        current?.let { terminal -> if (id != null) repository.attach(id, terminal.sessionId, transport = nativeTransport) }
    }

    HarnessTerminalScreen(
        workspaceRoot = current?.workspaceRoot.orEmpty(),
        state = current,
        sessions = sessions,
        transport = nativeTransport.takeIf { current != null },
        canCreateSession = activeSessionId != null,
        modifier = modifier,
        onSend = { input -> current?.let { terminal -> perform { repository.send(requireNotNull(activeSessionId), terminal.sessionId, input) } } },
        onSpecialKey = { input -> current?.let { terminal -> perform { repository.send(requireNotNull(activeSessionId), terminal.sessionId, input, false) } } },
        onInterrupt = { current?.let { terminal -> perform { repository.send(requireNotNull(activeSessionId), terminal.sessionId, "\u0003", false) } } },
        onClear = { current?.let { repository.clear(requireNotNull(activeSessionId), it.sessionId) } },
        onStop = { current?.let { terminal -> perform { repository.close(requireNotNull(activeSessionId), terminal.sessionId) } } },
        onReconnect = { perform {
            val id = requireNotNull(activeSessionId)
            repository.refresh(id)
            current?.let { repository.attach(id, it.sessionId, reconnect = true, transport = nativeTransport) }
        } },
        onNewSession = { activeSessionId?.let { id -> perform { selected = repository.create(id) } } },
        onSelectSession = { selected = it },
        autoShowKeyboard = current?.let { activeSessionId != null && !repository.isAgentOwned(activeSessionId, it.sessionId) } ?: true,
        agentOwnedIds = activeSessionId?.let { id -> sessions.filter { repository.isAgentOwned(id, it.sessionId) }.map { it.sessionId }.toSet() }.orEmpty(),
        managementContent = {
            if (activeSessionId == null) Text(stringResource(R.string.harness_terminal_choose_session))
            if (failed) Text(stringResource(R.string.harness_terminal_failed))
        },
    )
}
