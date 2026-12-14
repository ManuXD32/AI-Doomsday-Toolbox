package com.example.llamadroid.harness

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.example.llamadroid.R
import com.example.llamadroid.service.WorkspaceTerminalUiState
import kotlinx.coroutines.delay

/** Keys supported by the shared guest terminal key bar. */
internal enum class HarnessTerminalKey(
    val id: String,
    @StringRes val labelRes: Int,
) {
    TAB("tab", R.string.harness_terminal_key_tab),
    ESCAPE("escape", R.string.harness_terminal_key_escape),
    UP("up", R.string.harness_terminal_key_up),
    DOWN("down", R.string.harness_terminal_key_down),
    LEFT("left", R.string.harness_terminal_key_left),
    RIGHT("right", R.string.harness_terminal_key_right),
    HOME("home", R.string.harness_terminal_key_home),
    END("end", R.string.harness_terminal_key_end),
    PAGE_UP("pgup", R.string.harness_terminal_key_pgup),
    PAGE_DOWN("pgdn", R.string.harness_terminal_key_pgdn),
    DASH("dash", R.string.harness_terminal_key_dash),
    SLASH("slash", R.string.harness_terminal_key_slash),
    PIPE("pipe", R.string.harness_terminal_key_pipe),
}

enum class HarnessTerminalModifierMode {
    OFF,
    STICKY,
    LOCKED,
}

enum class HarnessTerminalModifier {
    CTRL,
    ALT,
    SHIFT,
}

data class HarnessTerminalModifierState(
    val ctrl: HarnessTerminalModifierMode = HarnessTerminalModifierMode.OFF,
    val alt: HarnessTerminalModifierMode = HarnessTerminalModifierMode.OFF,
    val shift: HarnessTerminalModifierMode = HarnessTerminalModifierMode.OFF,
)

/** The single key row: Esc Tab Ctrl Alt arrows Home End PgUp PgDn - / | (paste and keyboard are added by the screen). */
internal val HARNESS_TERMINAL_DEFAULT_KEYS = listOf(
    "escape", "tab", "ctrl", "alt", "up", "down", "left", "right",
    "home", "end", "pgup", "pgdn", "dash", "slash", "pipe",
)

internal fun HarnessTerminalModifierMode.next(): HarnessTerminalModifierMode = when (this) {
    HarnessTerminalModifierMode.OFF -> HarnessTerminalModifierMode.STICKY
    HarnessTerminalModifierMode.STICKY -> HarnessTerminalModifierMode.LOCKED
    HarnessTerminalModifierMode.LOCKED -> HarnessTerminalModifierMode.OFF
}

private fun modifierMode(value: String): HarnessTerminalModifierMode =
    runCatching { HarnessTerminalModifierMode.valueOf(value) }
        .getOrDefault(HarnessTerminalModifierMode.OFF)

/**
 * Encodes the same terminal control sequences used by a hardware key bar. The function is pure
 * so the key contract can be tested without a WebView, emulator, or a running Harness process.
 */
internal fun composeHarnessTerminalKeySequence(
    key: HarnessTerminalKey,
    ctrl: Boolean = false,
    alt: Boolean = false,
    shift: Boolean = false,
    /** DECCKM: unmodified arrows/Home/End use SS3 (`ESC O x`) instead of CSI (`ESC [ x`). */
    applicationCursor: Boolean = false,
): String {
    when (key) {
        HarnessTerminalKey.DASH -> return composeHarnessTerminalText("-", ctrl, alt, false)
        HarnessTerminalKey.SLASH -> return composeHarnessTerminalText("/", ctrl, alt, false)
        HarnessTerminalKey.PIPE -> return composeHarnessTerminalText("|", ctrl, alt, false)
        else -> Unit
    }
    if (key == HarnessTerminalKey.ESCAPE) return "\u001b"
    if (key == HarnessTerminalKey.TAB && !ctrl && !alt && !shift) return "\t"
    if (key == HarnessTerminalKey.TAB && shift && !ctrl && !alt) return "\u001b[Z"
    val modifier = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)
    if (key == HarnessTerminalKey.TAB) return "\u001b[27;${modifier};9~"
    val tilde = when (key) {
        HarnessTerminalKey.PAGE_UP -> 5
        HarnessTerminalKey.PAGE_DOWN -> 6
        else -> null
    }
    if (tilde != null) return if (modifier == 1) "\u001b[$tilde~" else "\u001b[$tilde;$modifier~"
    val suffix = when (key) {
        HarnessTerminalKey.UP -> "A"
        HarnessTerminalKey.DOWN -> "B"
        HarnessTerminalKey.RIGHT -> "C"
        HarnessTerminalKey.LEFT -> "D"
        HarnessTerminalKey.HOME -> "H"
        HarnessTerminalKey.END -> "F"
        else -> error("Handled above")
    }
    val prefix = if (applicationCursor) "\u001bO" else "\u001b["
    return if (modifier == 1) "$prefix$suffix" else "\u001b[1;${modifier}${suffix}"
}

internal fun harnessTerminalKeyById(id: String): HarnessTerminalKey? =
    HarnessTerminalKey.entries.firstOrNull { it.id == id }

internal fun composeHarnessTerminalText(value: String, ctrl: Boolean, alt: Boolean, shift: Boolean): String =
    buildString {
        value.forEach { original ->
            val char = if (shift) original.uppercaseChar() else original
            if (alt) append('\u001b')
            append(if (ctrl) when (char.uppercaseChar()) {
                in 'A'..'Z' -> (char.uppercaseChar().code - 'A'.code + 1).toChar()
                ' ', '@' -> '\u0000'
                '[' -> '\u001b'
                '\\' -> '\u001c'
                ']' -> '\u001d'
                '^' -> '\u001e'
                '_' -> '\u001f'
                '?' -> '\u007f'
                else -> char
            } else char)
        }
    }

private const val TERMINAL_PREFS = "harness_terminal_prefs"
private const val TERMINAL_FONT_KEY = "font_size_sp"

/** Persisted terminal font size (pinch / menu); one value shared by every terminal. */
internal fun loadHarnessTerminalFontSize(context: Context): Float =
    context.getSharedPreferences(TERMINAL_PREFS, Context.MODE_PRIVATE)
        .getFloat(TERMINAL_FONT_KEY, HARNESS_TERMINAL_DEFAULT_FONT_SIZE_SP).coerceIn(10f, 24f)

internal fun saveHarnessTerminalFontSize(context: Context, fontSizeSp: Float) {
    context.getSharedPreferences(TERMINAL_PREFS, Context.MODE_PRIVATE).edit {
        putFloat(TERMINAL_FONT_KEY, fontSizeSp.coerceIn(10f, 24f))
    }
}

/**
 * Project terminal surface: one header line (name, status, menu), the native terminal that takes the
 * whole remaining height and keyboard input directly, and one scrollable key row. The parent owns
 * processes and policy in [HarnessTerminals]; this composable only renders and forwards.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun HarnessTerminalScreen(
    workspaceRoot: String,
    state: WorkspaceTerminalUiState?,
    modifier: Modifier = Modifier,
    sessions: List<WorkspaceTerminalUiState> = listOfNotNull(state),
    allowMultipleSessions: Boolean = true,
    canCreateSession: Boolean = true,
    /** Native Termux surface backed by the DSH attach transport. */
    transport: HarnessTermuxTransportAdapter? = null,
    onSend: (String) -> Unit,
    onInterrupt: () -> Unit,
    onReconnect: () -> Unit,
    onClear: () -> Unit,
    onStop: () -> Unit,
    onNewSession: () -> Unit = {},
    onSelectSession: (String) -> Unit = {},
    onSpecialKey: (String) -> Unit = {},
    onResize: (columns: Int, rows: Int) -> Unit = { _, _ -> },
    managementContent: @Composable () -> Unit = {},
    /** Opens the rename/size dialog from the menu when the host offers one. */
    onOptions: (() -> Unit)? = null,
    /** Raise the keyboard when the terminal connects; false while merely viewing an agent terminal. */
    autoShowKeyboard: Boolean = true,
    /** Terminal ids created by the agent, labelled in the menu. */
    agentOwnedIds: Set<String> = emptySet(),
) {
    var ctrlModeName by rememberSaveable(workspaceRoot) { mutableStateOf(HarnessTerminalModifierMode.OFF.name) }
    var altModeName by rememberSaveable(workspaceRoot) { mutableStateOf(HarnessTerminalModifierMode.OFF.name) }
    var menuOpen by remember { mutableStateOf(false) }
    var hadTerminal by remember { mutableStateOf(false) }
    LaunchedEffect(state?.sessionId) { if (state != null) hadTerminal = true }
    val ctrlMode = modifierMode(ctrlModeName)
    val altMode = modifierMode(altModeName)
    val connected = state?.isConnected == true
    val reconnecting = state?.isConnecting == true && !connected
    val fontSize = transport?.fontSizeSp?.collectAsState()?.value ?: HARNESS_TERMINAL_DEFAULT_FONT_SIZE_SP
    // The native transport observes the platform IME directly because edge-to-edge windows can
    // consume the Compose IME value before this surface reads it.
    val transportImeVisible = transport?.imeVisible?.collectAsState()?.value ?: false
    val keyboardVisible = transportImeVisible || WindowInsets.ime.getBottom(LocalDensity.current) > 0

    fun consumeSticky() {
        if (ctrlMode == HarnessTerminalModifierMode.STICKY) ctrlModeName = HarnessTerminalModifierMode.OFF.name
        if (altMode == HarnessTerminalModifierMode.STICKY) altModeName = HarnessTerminalModifierMode.OFF.name
    }

    fun sendKey(key: HarnessTerminalKey) {
        onSpecialKey(composeHarnessTerminalKeySequence(
            key = key,
            ctrl = ctrlMode != HarnessTerminalModifierMode.OFF,
            alt = altMode != HarnessTerminalModifierMode.OFF,
            applicationCursor = transport?.applicationCursorKeys == true,
        ))
        consumeSticky()
    }

    // Typing goes straight to the terminal: raise the keyboard as soon as the shell is attached.
    LaunchedEffect(transport, connected, autoShowKeyboard) {
        if (transport != null && connected && autoShowKeyboard) {
            delay(200)
            transport.requestFocus()
        }
    }

    // AppScreenScaffold owns the single IME inset for the project tab; keep this surface shrinkable
    // so the PTY cannot retain an unconstrained height when the keyboard opens.
    Surface(modifier = modifier.fillMaxSize().heightIn(min = 0.dp)) {
        Column(
            modifier = Modifier.fillMaxSize().heightIn(min = 0.dp).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(36.dp).testTag("harness_terminal_context"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state?.displayName.orEmpty().ifBlank { stringResource(R.string.harness_tab_terminal) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (reconnecting || (!connected && state != null)) {
                    Text(
                        stringResource(
                            if (reconnecting) R.string.harness_terminal_reconnecting
                            else R.string.agent_workspace_terminal_status_disconnected
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (reconnecting) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp).testTag("harness_terminal_menu")) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.harness_terminal_menu))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        sessions.forEachIndexed { index, session ->
                            val base = session.displayName.ifBlank {
                                stringResource(R.string.agent_proot_terminal_session_number, index + 1)
                            }
                            val label = if (session.sessionId in agentOwnedIds) {
                                stringResource(R.string.harness_terminal_agent_label, base)
                            } else base
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        (if (session.sessionId == state?.sessionId) "✓ " else "") + label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = { menuOpen = false; onSelectSession(session.sessionId) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.agent_proot_terminal_new_session)) },
                            enabled = canCreateSession,
                            onClick = { menuOpen = false; onNewSession() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.agent_workspace_terminal_reconnect)) },
                            enabled = state != null,
                            onClick = { menuOpen = false; onReconnect() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_clear)) },
                            enabled = state != null,
                            onClick = { menuOpen = false; onClear() },
                        )
                        if (transport != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.harness_terminal_text_larger)) },
                                onClick = { transport.setFontSizeSp(fontSize + 1f) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.harness_terminal_text_smaller)) },
                                onClick = { transport.setFontSizeSp(fontSize - 1f) },
                            )
                        }
                        if (onOptions != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.harness_terminal_options)) },
                                enabled = state != null,
                                onClick = { menuOpen = false; onOptions() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_stop), color = MaterialTheme.colorScheme.error) },
                            enabled = state != null,
                            onClick = { menuOpen = false; onStop() },
                        )
                    }
                }
            }

            // Host messages (choose a session, connection failed); empty when there is nothing to say.
            Column(modifier = Modifier.fillMaxWidth()) { managementContent() }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = true)
                    .heightIn(min = 0.dp)
                    .testTag("harness_terminal_viewport"),
            ) {
                if (transport != null) {
                    HarnessTermuxTransportSurface(
                        transport = transport,
                        fontSizeSp = fontSize,
                        modifierState = HarnessTerminalModifierState(ctrlMode, altMode),
                        onStickyModifierConsumed = { modifier ->
                            when (modifier) {
                                HarnessTerminalModifier.CTRL ->
                                    if (ctrlMode == HarnessTerminalModifierMode.STICKY) ctrlModeName = HarnessTerminalModifierMode.OFF.name
                                HarnessTerminalModifier.ALT ->
                                    if (altMode == HarnessTerminalModifierMode.STICKY) altModeName = HarnessTerminalModifierMode.OFF.name
                                HarnessTerminalModifier.SHIFT -> Unit
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(Modifier.padding(8.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            stringResource(if (hadTerminal) R.string.harness_terminal_closed else R.string.harness_terminal_opening),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // After closing the last terminal nothing reopens by itself.
                        if (hadTerminal && canCreateSession) {
                            TextButton(onClick = onNewSession) { Text(stringResource(R.string.harness_terminal_open_new)) }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("harness_terminal_controls"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HARNESS_TERMINAL_DEFAULT_KEYS.forEach { id ->
                    if (id == "ctrl" || id == "alt") {
                        val isCtrl = id == "ctrl"
                        val mode = if (isCtrl) ctrlMode else altMode
                        FilterChip(
                            selected = mode != HarnessTerminalModifierMode.OFF,
                            onClick = {
                                if (isCtrl) ctrlModeName = mode.next().name else altModeName = mode.next().name
                            },
                            label = {
                                Text(
                                    stringResource(
                                        if (isCtrl) R.string.harness_terminal_key_ctrl else R.string.harness_terminal_key_alt
                                    ) + when (mode) {
                                        HarnessTerminalModifierMode.OFF -> ""
                                        HarnessTerminalModifierMode.STICKY -> "*"
                                        HarnessTerminalModifierMode.LOCKED -> "!"
                                    },
                                    maxLines = 1,
                                )
                            },
                        )
                    } else {
                        harnessTerminalKeyById(id)?.let { key ->
                            AssistChip(
                                onClick = { sendKey(key) },
                                enabled = connected,
                                label = { Text(stringResource(key.labelRes), maxLines = 1) },
                            )
                        }
                    }
                }
                // Reachable with the keyboard open: no hardware Ctrl needed to interrupt.
                AssistChip(
                    onClick = onInterrupt,
                    enabled = connected,
                    label = { Text(stringResource(R.string.agent_workspace_terminal_interrupt), maxLines = 1) },
                )
                AssistChip(
                    onClick = { transport?.paste() },
                    enabled = connected && transport != null,
                    label = { Text(stringResource(R.string.harness_terminal_key_paste), maxLines = 1) },
                )
                AssistChip(
                    onClick = { if (keyboardVisible) transport?.hideKeyboard() else transport?.requestFocus() },
                    enabled = transport != null,
                    label = { Text(stringResource(R.string.harness_terminal_key_keyboard), maxLines = 1) },
                )
            }
        }
    }
}
