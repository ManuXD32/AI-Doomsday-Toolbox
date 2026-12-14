package com.example.llamadroid.ui.agent.harness

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import com.example.llamadroid.harness.HarnessSubagentConfig
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.compose.ui.window.PopupProperties
import com.example.llamadroid.R

/** A reference supplied by the canonical Harness file/session resolver. */
data class HarnessComposerReferenceUi(
    val key: String,
    val title: String,
    val mention: String,
    val kind: String = "file",
    val detail: String? = null,
)

internal enum class HarnessComposerTrigger { SLASH, AT }

private data class HarnessComposerSuggestion(
    val key: String,
    val label: String,
    val insertion: String,
    val description: String?,
    val trigger: HarnessComposerTrigger,
    val clientCommand: String? = null,
)

/** Native equivalents of client pickers/panels; executable commands come from commands/list. */
private val HARNESS_CLIENT_COMMANDS = listOf(
    "model",
    "goal",
    "permission",
    "plan",
)

internal fun insertHarnessComposerTrigger(value: TextFieldValue, trigger: HarnessComposerTrigger): TextFieldValue {
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    val separator = if (cursor > 0 && !value.text[cursor - 1].isWhitespace()) " " else ""
    val prefix = separator + if (trigger == HarnessComposerTrigger.SLASH) "/" else "@"
    return TextFieldValue(
        value.text.substring(0, cursor) + prefix + value.text.substring(cursor),
        TextRange(cursor + prefix.length),
    )
}

/** Pure cursor-aware replacement used by the inline command and reference picker. */
internal fun replaceHarnessComposerToken(
    value: TextFieldValue,
    insertion: String,
    trigger: HarnessComposerTrigger,
): TextFieldValue {
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    val beforeCursor = value.text.substring(0, cursor)
    val tokenStart = when (trigger) {
        HarnessComposerTrigger.AT -> harnessComposerAtStart(value.text, cursor)
            ?: beforeCursor.indexOfLast { it.isWhitespace() }.let { index -> if (index < 0) 0 else index + 1 }
        HarnessComposerTrigger.SLASH -> beforeCursor.indexOfLast { it.isWhitespace() }.let { index ->
            if (index < 0) 0 else index + 1
        }
    }
    val token = beforeCursor.substring(tokenStart)
    if (trigger == HarnessComposerTrigger.SLASH && !token.startsWith("/")) return value
    if (trigger == HarnessComposerTrigger.AT && !token.startsWith("@")) return value
    val afterCursor = value.text.substring(cursor)
    // A menu may provide a trailing separator; reuse it instead of doubling
    // the existing space immediately after the replaced token.
    val remainingText = if (insertion.endsWith(" ") && afterCursor.startsWith(" ")) {
        afterCursor.drop(1)
    } else afterCursor
    val suffix = if (insertion.endsWith(" ") || insertion.endsWith("/") ||
        afterCursor.firstOrNull()?.isWhitespace() == true
    ) "" else " "
    val replacement = insertion + suffix
    val updated = value.text.substring(0, tokenStart) + replacement + remainingText
    val newCursor = tokenStart + replacement.length
    return TextFieldValue(updated, TextRange(newCursor))
}

/** Returns the active @ token start, including quoted file/session names. */
private fun harnessComposerAtStart(text: String, cursor: Int): Int? {
    val boundedCursor = cursor.coerceIn(0, text.length)
    var quoted = false
    var candidate: Int? = null
    for (index in 0 until boundedCursor) {
        val character = text[index]
        if (character == '"' && (index == 0 || text[index - 1] != '\\')) {
            quoted = !quoted
            continue
        }
        if (!quoted && character == '@' && (index == 0 || text[index - 1].isWhitespace())) {
            candidate = index
        } else if (!quoted && character.isWhitespace()) {
            candidate = null
        }
    }
    return candidate
}

private fun harnessComposerTrigger(value: TextFieldValue): HarnessComposerTrigger? {
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    val token = harnessComposerToken(value)
    return when {
        token.startsWith("/") -> HarnessComposerTrigger.SLASH
        harnessComposerAtStart(value.text, cursor) != null -> HarnessComposerTrigger.AT
        else -> null
    }
}

private fun harnessComposerToken(value: TextFieldValue): String {
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    val before = value.text.substring(0, cursor)
    val atStart = harnessComposerAtStart(value.text, cursor)
    if (atStart != null) return before.substring(atStart)
    return before.substring(before.indexOfLast { it.isWhitespace() } + 1)
}

private fun clearHarnessComposerToken(
    value: TextFieldValue,
    trigger: HarnessComposerTrigger,
): TextFieldValue {
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    val before = value.text.substring(0, cursor)
    val tokenStart = when (trigger) {
        HarnessComposerTrigger.AT -> harnessComposerAtStart(value.text, cursor)
            ?: before.indexOfLast { it.isWhitespace() }.let { if (it < 0) 0 else it + 1 }
        HarnessComposerTrigger.SLASH -> before.indexOfLast { it.isWhitespace() }.let { if (it < 0) 0 else it + 1 }
    }
    val token = before.substring(tokenStart)
    val expected = if (trigger == HarnessComposerTrigger.AT) "@" else "/"
    if (!token.startsWith(expected)) return value
    val updated = value.text.removeRange(tokenStart, cursor)
    return TextFieldValue(updated, TextRange(tokenStart))
}

internal const val HARNESS_COMPOSER_PUSH_DEBOUNCE_MS = 300L

@Composable
internal fun HarnessComposerSlot(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    references: List<HarnessComposerReferenceUi> = emptyList(),
    onReferenceQuery: (String?) -> Unit = {},
    onClientCommand: (String) -> Unit = {},
    onOpenModelSettings: () -> Unit = {},
    onOpenDetails: () -> Unit = {},
    /** `/model` target; defaults to the model editor until the shell points it at the pill menu. */
    onOpenModelPicker: (() -> Unit)? = null,
    /** Set by the shell after "New chat": focuses the text field and shows the keyboard once. */
    focusRequested: Boolean = false,
    onFocusHandled: () -> Unit = {},
) {
    val enabled = state.runtime.status != HarnessRuntimeStatus.STOPPING &&
        state.selectedSessionId != null &&
        state.selectedSessionId !in state.deletingSessionIds
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(HARNESS_COMPOSER_PREFS, Context.MODE_PRIVATE) }
    var inputHidden by remember { mutableStateOf(prefs.getBoolean(HARNESS_COMPOSER_HIDDEN_KEY, false)) }
    // Only the fields the composer reads: a streaming tick changes none of them, so the composer
    // (and its text field) is skipped while the stats line below keeps updating.
    val stableReferences = rememberStructurallyEqual(references)
    val input = remember(
        state.attachments, state.canCancelTurn, state.commands, state.composerMode, state.composerText,
        state.deletingSessionIds, state.extensions.skills, state.isStoppingTurn, state.permission,
        state.planMode, state.subagents,
        state.runtime.status, state.selectedSessionId, stableReferences,
    ) {
        HarnessComposerInput(
            attachments = state.attachments,
            canCancelTurn = state.canCancelTurn,
            commands = state.commands,
            composerMode = state.composerMode,
            composerText = state.composerText,
            deletingSessionIds = state.deletingSessionIds,
            skills = state.extensions.skills,
            isStoppingTurn = state.isStoppingTurn,
            permission = state.permission,
            planMode = state.planMode,
            subagents = state.subagents,
            runtimeStatus = state.runtime.status,
            selectedSessionId = state.selectedSessionId,
            references = stableReferences,
        )
    }
    // Callbacks and the reference list come from a shell that rebuilds them on every streaming
    // tick; hand the composer instances that only change when their content does.
    val currentOnAction by rememberUpdatedState(onAction)
    val currentOnReferenceQuery by rememberUpdatedState(onReferenceQuery)
    val currentOnClientCommand by rememberUpdatedState(onClientCommand)
    val currentOnOpenModel by rememberUpdatedState(onOpenModelPicker ?: onOpenModelSettings)
    val stable = remember {
        HarnessComposerCallbacks(
            onReferenceQuery = { currentOnReferenceQuery(it) },
            onClientCommand = { currentOnClientCommand(it) },
            onTextChange = { text, sessionId -> currentOnAction(NativeHarnessUiAction.UpdateComposer(text, sessionId)) },
            onModeChange = { currentOnAction(NativeHarnessUiAction.SetComposerMode(it)) },
            onOpenAttachmentPicker = { currentOnAction(NativeHarnessUiAction.OpenAttachmentPicker) },
            onOpenReferencePicker = { currentOnAction(NativeHarnessUiAction.OpenReferencePicker) },
            onOpenAttachment = { currentOnAction(NativeHarnessUiAction.OpenAttachment(it)) },
            onRemoveAttachment = { currentOnAction(NativeHarnessUiAction.RemoveAttachment(it)) },
            onCancelTurn = { currentOnAction(NativeHarnessUiAction.CancelTurn) },
            onSubmit = { currentOnAction(NativeHarnessUiAction.SubmitComposer) },
            onSelectPermission = { currentOnAction(NativeHarnessUiAction.SelectPermissionPreset(it)) },
            onOpenModelPicker = { currentOnOpenModel() },
            onRefreshPermissions = { currentOnAction(NativeHarnessUiAction.RefreshPermissionCatalog) },
            onSetPlanMode = { currentOnAction(NativeHarnessUiAction.SetPlanMode(it)) },
            onSetSubagents = { enabled, limit -> currentOnAction(NativeHarnessUiAction.SetSubagents(enabled, limit)) },
        )
    }
    // Remembered: a lambda capturing the (unstable) preferences would defeat skipping of the composer.
    val hideInput = remember(prefs) {
        {
            inputHidden = true
            prefs.edit { putBoolean(HARNESS_COMPOSER_HIDDEN_KEY, true) }
        }
    }
    Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
        // Approvals and questions dock directly above the composer instead of living in the stream.
        HarnessDockedRequestPanel(state = state, onAction = onAction)
        if (inputHidden) {
            // Hidden input keeps one slim handle so the conversation can use the space.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = {
                        inputHidden = false
                        prefs.edit { putBoolean(HARNESS_COMPOSER_HIDDEN_KEY, false) }
                    },
                    modifier = Modifier.size(32.dp).testTag("harness_composer_toggle"),
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.harness_composer_show))
                }
            }
        } else {
            HarnessComposer(
                state = input,
                enabled = enabled,
                onReferenceQuery = stable.onReferenceQuery,
                onClientCommand = stable.onClientCommand,
                onTextChange = stable.onTextChange,
                onModeChange = stable.onModeChange,
                onOpenAttachmentPicker = stable.onOpenAttachmentPicker,
                onOpenReferencePicker = stable.onOpenReferencePicker,
                onOpenAttachment = stable.onOpenAttachment,
                onRemoveAttachment = stable.onRemoveAttachment,
                onCancelTurn = stable.onCancelTurn,
                onSubmit = stable.onSubmit,
                onSelectPermission = stable.onSelectPermission,
                onOpenModelPicker = stable.onOpenModelPicker,
                onRefreshPermissions = stable.onRefreshPermissions,
                onSetPlanMode = stable.onSetPlanMode,
                onSetSubagents = stable.onSetSubagents,
                onHideInput = hideInput,
                focusRequested = focusRequested,
                onFocusHandled = onFocusHandled,
            )
            if (state.canCancelTurn || state.isStoppingTurn) {
                HarnessWorkingStatsLine(state, onOpenDetails = onOpenDetails)
            } else {
                HarnessUsageSummaryStrip(state, onOpenDetails = onOpenDetails)
            }
        }
    }
}

/** Keeps the first of several equal values so unchanged content does not look like a new input. */
@Composable
private fun <T> rememberStructurallyEqual(value: T): T {
    val holder = remember { arrayOf<Any?>(value) }
    if (holder[0] != value) holder[0] = value
    @Suppress("UNCHECKED_CAST")
    return holder[0] as T
}

private class HarnessComposerCallbacks(
    val onReferenceQuery: (String?) -> Unit,
    val onClientCommand: (String) -> Unit,
    val onTextChange: (String, String?) -> Unit,
    val onModeChange: (HarnessPromptMode) -> Unit,
    val onOpenAttachmentPicker: () -> Unit,
    val onOpenReferencePicker: () -> Unit,
    val onOpenAttachment: (String) -> Unit,
    val onRemoveAttachment: (String) -> Unit,
    val onCancelTurn: () -> Unit,
    val onSubmit: () -> Unit,
    val onSelectPermission: (String) -> Unit,
    val onOpenModelPicker: () -> Unit,
    val onRefreshPermissions: () -> Unit,
    val onSetPlanMode: (Boolean) -> Unit,
    val onSetSubagents: (Boolean, Int) -> Unit,
)

private const val HARNESS_COMPOSER_PREFS = "harness_ui"
private const val HARNESS_COMPOSER_HIDDEN_KEY = "composer_hidden"

/** The slice of [NativeHarnessUiState] the composer renders; equal slices let Compose skip it. */
@Immutable
internal data class HarnessComposerInput(
    val attachments: List<HarnessAttachmentUi>,
    val canCancelTurn: Boolean,
    val commands: List<HarnessCommandUi>,
    val composerMode: HarnessPromptMode,
    val composerText: String,
    val deletingSessionIds: Set<String>,
    val skills: List<HarnessSkillUi>,
    val isStoppingTurn: Boolean,
    val permission: HarnessPermissionUiState,
    val planMode: HarnessPlanModeUiState,
    val subagents: HarnessSubagentConfig,
    val runtimeStatus: HarnessRuntimeStatus,
    val selectedSessionId: String?,
    val references: List<HarnessComposerReferenceUi>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HarnessComposer(
    state: HarnessComposerInput,
    enabled: Boolean,
    onReferenceQuery: (String?) -> Unit,
    onClientCommand: (String) -> Unit,
    /** Text plus the session it was typed in, so a late flush cannot land in another session. */
    onTextChange: (String, String?) -> Unit,
    onModeChange: (HarnessPromptMode) -> Unit,
    onOpenAttachmentPicker: () -> Unit,
    onOpenReferencePicker: () -> Unit,
    onOpenAttachment: (String) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onCancelTurn: () -> Unit,
    onSubmit: () -> Unit,
    onSelectPermission: (String) -> Unit,
    onOpenModelPicker: () -> Unit,
    onRefreshPermissions: () -> Unit = {},
    onSetPlanMode: (Boolean) -> Unit = {},
    onSetSubagents: (Boolean, Int) -> Unit = { _, _ -> },
    onHideInput: () -> Unit = {},
    focusRequested: Boolean = false,
    onFocusHandled: () -> Unit = {},
) {
    HarnessRecompositionProbe("composer")
    val sessionKey = state.selectedSessionId ?: "no-session"
    var draft by rememberSaveable(sessionKey, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.composerText))
    }
    // Keystrokes stay in local state; the controller copy is pushed on send/debounce so typing does
    // not re-emit (and recompose) the whole Harness state per character.
    val pushed = remember(sessionKey) { arrayOf(state.composerText) }
    val latestDraft by rememberUpdatedState(draft)
    val latestOnTextChange by rememberUpdatedState(onTextChange)
    fun push(text: String) {
        if (pushed[0] == text) return
        pushed[0] = text
        latestOnTextChange(text, state.selectedSessionId)
    }
    // Controller updates are authoritative after submit, session changes, and external inserts.
    LaunchedEffect(state.composerText, state.selectedSessionId) {
        if (state.composerText != pushed[0]) {
            pushed[0] = state.composerText
            draft = TextFieldValue(state.composerText)
        }
    }
    LaunchedEffect(sessionKey, draft.text) {
        if (draft.text != pushed[0]) {
            delay(HARNESS_COMPOSER_PUSH_DEBOUNCE_MS)
            push(draft.text)
        }
    }
    // Leaving the composition (not a session switch, which must not overwrite the new session) flushes.
    val flushOnLeave by rememberUpdatedState({ push(latestDraft.text) })
    DisposableEffect(Unit) { onDispose { flushOnLeave() } }
    // A session switch cancels the debounce above, so a draft typed just before it would be lost:
    // push the leaving session's pending text from its own (old-key) holder when the key changes.
    val leavingSession = state.selectedSessionId
    val pendingDraft = remember(sessionKey) { arrayOf(draft.text) }
    SideEffect { pendingDraft[0] = draft.text }
    DisposableEffect(sessionKey) {
        onDispose {
            if (pendingDraft[0] != pushed[0]) {
                pushed[0] = pendingDraft[0]
                latestOnTextChange(pendingDraft[0], leavingSession)
            }
        }
    }
    var explicitTrigger by rememberSaveable(sessionKey) { mutableStateOf<HarnessComposerTrigger?>(null) }
    var dismissedToken by rememberSaveable(sessionKey) { mutableStateOf<String?>(null) }
    var permissionMenu by remember { mutableStateOf(false) }
    var subagentSheet by remember { mutableStateOf(false) }
    var plusMenu by remember { mutableStateOf(false) }
    val permissionLabel = state.permission.options.firstOrNull { it.value == state.permission.currentValue }?.name
        ?: state.permission.currentValue
        ?: stringResource(R.string.harness_pages_permission)
    // The catalog is otherwise only loaded by the Details sheet; load it so the chip shows the mode.
    LaunchedEffect(state.selectedSessionId, state.runtimeStatus, state.permission.options.isEmpty()) {
        if (state.runtimeStatus == HarnessRuntimeStatus.RUNNING && state.selectedSessionId != null &&
            state.permission.options.isEmpty() && !state.permission.isLoading
        ) onRefreshPermissions()
    }
    val typedTrigger = harnessComposerTrigger(draft)
    val rawToken = harnessComposerToken(draft)
    val trigger = explicitTrigger ?: typedTrigger?.takeUnless { rawToken == dismissedToken }
    val token = rawToken.removePrefix("/").removePrefix("@").removePrefix("\"").removeSuffix("\"")
    LaunchedEffect(state.selectedSessionId, trigger, token) {
        onReferenceQuery(
            if (trigger == HarnessComposerTrigger.AT && state.selectedSessionId != null) token else null,
        )
    }
    val slashSuggestions = remember(state.commands, state.skills) {
        buildList {
            HARNESS_CLIENT_COMMANDS.forEach { name ->
                add(HarnessComposerSuggestion("client:$name", "/$name", "/$name", null, HarnessComposerTrigger.SLASH, name))
            }
            state.commands.forEach { command ->
                add(HarnessComposerSuggestion("command:${command.name}", command.name, command.name, command.description, HarnessComposerTrigger.SLASH))
            }
            state.skills.forEach { skill ->
                val label = skill.name.let { if (it.startsWith("/")) it else "/$it" }
                add(HarnessComposerSuggestion("skill:${skill.id}", label, label, skill.summary, HarnessComposerTrigger.SLASH))
            }
        }.distinctBy { it.insertion }
    }
    val referenceSuggestions = remember(state.references) {
        state.references.map { reference ->
            HarnessComposerSuggestion(
                key = "ref:${reference.key}",
                label = reference.title,
                insertion = reference.mention,
                description = reference.detail,
                trigger = HarnessComposerTrigger.AT,
            )
        }.distinctBy { it.key }
    }
    val matchingSuggestions = when (trigger) {
        HarnessComposerTrigger.SLASH -> slashSuggestions
            .filter { token.isBlank() || it.label.removePrefix("/").contains(token, ignoreCase = true) }
        HarnessComposerTrigger.AT -> referenceSuggestions
            .filter { token.isBlank() || it.label.contains(token, ignoreCase = true) }
        null -> emptyList()
    }
    var suggestionPage by remember(trigger, token) { mutableStateOf(0) }
    val page = suggestionPage.coerceIn(0, (matchingSuggestions.size - 1).coerceAtLeast(0) / 80)
    val suggestions = matchingSuggestions.drop(page * 80).take(80)

    fun chooseSuggestion(suggestion: HarnessComposerSuggestion) {
        val insertOnly = suggestion.clientCommand?.let { command ->
            harnessClientCommandAction(command, state.commands, state.planMode.active).let {
                it == HarnessClientCommandAction.INSERT || it == HarnessClientCommandAction.INSERT_AND_PLAN
            }
        } == true
        // `/plan` inserts its token and turns plan mode on once; hinted commands (goal, ...) only insert.
        if (insertOnly && suggestion.clientCommand == "plan" && !state.planMode.active) onClientCommand("plan")
        suggestion.clientCommand?.takeUnless { insertOnly }?.let { command ->
            val next = clearHarnessComposerToken(draft, suggestion.trigger)
            draft = next
            push(next.text)
            explicitTrigger = null
            dismissedToken = null
            when (command) {
                "model" -> onOpenModelPicker()
                "permission" -> permissionMenu = true
                else -> onClientCommand(command)
            }
            return
        }
        val prepared = if (harnessComposerTrigger(draft) == null && harnessComposerToken(draft).isBlank()) {
            val cursor = draft.selection.end.coerceIn(0, draft.text.length)
            val prefix = if (suggestion.trigger == HarnessComposerTrigger.SLASH) "/" else "@"
            val withTrigger = draft.text.substring(0, cursor) + prefix + draft.text.substring(cursor)
            TextFieldValue(withTrigger, TextRange(cursor + 1))
        } else {
            draft
        }
        val next = replaceHarnessComposerToken(prepared, suggestion.insertion, suggestion.trigger)
        draft = next
        push(next.text)
        explicitTrigger = null
        dismissedToken = null
    }

    fun activateTrigger(nextTrigger: HarnessComposerTrigger) {
        val currentTrigger = harnessComposerTrigger(draft)
        if (currentTrigger == nextTrigger) {
            explicitTrigger = nextTrigger
            return
        }
        val next = insertHarnessComposerTrigger(draft, nextTrigger)
        draft = next
        push(next.text)
        explicitTrigger = nextTrigger
        dismissedToken = null
    }

    fun submit() {
        val command = draft.text.trim().removePrefix("/")
        val bareClientCommand = draft.text.trim().startsWith('/') && command in HARNESS_CLIENT_COMMANDS
        if (bareClientCommand && harnessClientCommandAction(command, state.commands, state.planMode.active)
            .let { it == HarnessClientCommandAction.INSERT || it == HarnessClientCommandAction.INSERT_AND_PLAN }
        ) {
            // A bare `/plan` or hinted command is never sent: keep it as an editable "/name " draft.
            if (command == "plan" && !state.planMode.active) onClientCommand("plan")
            val text = "/$command "
            draft = TextFieldValue(text, TextRange(text.length))
            push(text)
        } else if (bareClientCommand) {
            chooseSuggestion(HarnessComposerSuggestion("client:$command", "/$command", "/$command", null,
                HarnessComposerTrigger.SLASH, command))
        } else {
            push(draft.text)
            onSubmit()
        }
    }

    val fieldInteraction = remember { MutableInteractionSource() }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val currentEnabled by rememberUpdatedState(enabled)
    // New chat: wait until the field accepts input (the new session is selected), then focus it
    // and raise the keyboard, then clear the request so later enabled flips or tab returns never
    // steal focus.
    val currentFocusHandled by rememberUpdatedState(onFocusHandled)
    LaunchedEffect(focusRequested) {
        if (focusRequested) {
            snapshotFlow { currentEnabled }.first { it }
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
            currentFocusHandled()
        }
    }
    val focused by fieldInteraction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, if (focused) colors.primary else colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (state.attachments.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    items(state.attachments, key = { it.id }) { attachment ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = false,
                                onClick = { onOpenAttachment(attachment.id) },
                                label = { Text(attachment.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Default.AttachFile, contentDescription = null) },
                                enabled = !attachment.isUploading,
                            )
                            if (attachment.canRemove) {
                                IconButton(
                                    onClick = { onRemoveAttachment(attachment.id) },
                                    enabled = !attachment.isUploading,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(Icons.Default.Close, stringResource(R.string.harness_remove_attachment))
                                }
                            }
                        }
                    }
                }
            }
            // Mode chips sit above the field; horizontalScroll is only a fallback for very narrow screens.
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            Surface(
                onClick = { permissionMenu = true },
                enabled = enabled && state.permission.options.isNotEmpty(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerHighest,
                modifier = Modifier.widthIn(max = 170.dp).testTag("harness_composer_permission"),
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        permissionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.planMode.active) {
                HarnessComposerChip(
                    label = stringResource(R.string.harness_r31d_plan_chip),
                    icon = Icons.Outlined.Map,
                    enabled = enabled,
                    tag = "harness_composer_plan",
                    trailingIcon = Icons.Default.Close,
                    onClick = { onSetPlanMode(false) },
                )
            }
            HarnessComposerChip(
                label = if (state.subagents.enabled) {
                    stringResource(R.string.harness_r31d_subagents_chip_on, state.subagents.maxActiveSubagents)
                } else stringResource(R.string.harness_r31d_subagents_chip_off),
                icon = Icons.Outlined.Groups,
                enabled = enabled,
                tag = "harness_composer_subagents",
                onClick = { subagentSheet = true },
            )
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                TextField(
                    value = draft,
                    onValueChange = { next ->
                        val changed = next.text != draft.text
                        draft = next
                        if (changed) dismissedToken = null
                        if (explicitTrigger != null && harnessComposerTrigger(next) == null) explicitTrigger = null
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(focusRequester).testTag("harness_composer"),
                    enabled = enabled,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    placeholder = {
                        Text(
                            stringResource(
                                if (state.canCancelTurn) R.string.harness_composer_placeholder_steer
                                else R.string.harness_composer_placeholder_message
                            ),
                            fontSize = 15.sp,
                        )
                    },
                    interactionSource = fieldInteraction,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        errorIndicatorColor = Color.Transparent,
                    ),
                    minLines = 1,
                    maxLines = 6,
                )
                DropdownMenu(
                    expanded = trigger != null && (suggestions.isNotEmpty() || trigger == HarnessComposerTrigger.AT),
                    onDismissRequest = {
                        dismissedToken = rawToken
                        explicitTrigger = null
                    },
                    modifier = Modifier.widthIn(min = 240.dp, max = 360.dp),
                    properties = PopupProperties(focusable = false),
                ) {
                    suggestions.forEach { suggestion ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(suggestion.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    suggestion.description?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            },
                            onClick = { chooseSuggestion(suggestion) },
                        )
                    }
                    if (page > 0) DropdownMenuItem(
                        text = { Text(stringResource(R.string.harness_history_previous_page)) },
                        onClick = { suggestionPage = page - 1 },
                    )
                    if ((page + 1) * 80 < matchingSuggestions.size) DropdownMenuItem(
                        text = { Text(stringResource(R.string.harness_history_next_page)) },
                        onClick = { suggestionPage = page + 1 },
                    )
                    if (trigger == HarnessComposerTrigger.AT) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.harness_reference_browse_all)) },
                            onClick = {
                                dismissedToken = rawToken
                                explicitTrigger = null
                                onOpenReferencePicker()
                            },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box {
                    IconButton(
                        onClick = { plusMenu = true },
                        enabled = enabled,
                        modifier = Modifier.size(40.dp).testTag("harness_composer_plus"),
                    ) { Icon(Icons.Default.Add, stringResource(R.string.harness_composer_plus_menu)) }
                    DropdownMenu(expanded = plusMenu, onDismissRequest = { plusMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.harness_add_attachment)) },
                            leadingIcon = { Icon(Icons.Default.AttachFile, contentDescription = null) },
                            onClick = { plusMenu = false; onOpenAttachmentPicker() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.harness_composer_menu_commands)) },
                            onClick = { plusMenu = false; activateTrigger(HarnessComposerTrigger.SLASH) },
                            modifier = Modifier.testTag("harness_composer_commands"),
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.harness_composer_menu_delivery),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            onClick = {},
                            enabled = false,
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.harness_queue_mode)) },
                            leadingIcon = {
                                if (state.composerMode == HarnessPromptMode.QUEUE) Icon(Icons.Default.Check, null)
                            },
                            onClick = { plusMenu = false; onModeChange(HarnessPromptMode.QUEUE) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.harness_steer_mode)) },
                            leadingIcon = {
                                if (state.composerMode == HarnessPromptMode.STEER) Icon(Icons.Default.Check, null)
                            },
                            enabled = state.canCancelTurn,
                            onClick = { plusMenu = false; onModeChange(HarnessPromptMode.STEER) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.harness_composer_hide)) },
                            leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null) },
                            onClick = { plusMenu = false; onHideInput() },
                            modifier = Modifier.testTag("harness_composer_toggle"),
                        )
                    }
                }
                IconButton(
                    onClick = { activateTrigger(HarnessComposerTrigger.AT) },
                    enabled = enabled,
                    modifier = Modifier.size(40.dp).testTag("harness_composer_references"),
                ) { Text("@", style = MaterialTheme.typography.titleMedium) }
                Spacer(Modifier.weight(1f))
                val showStopControl = state.canCancelTurn || state.isStoppingTurn
                FilledIconButton(
                    onClick = ::submit,
                    enabled = enabled && draft.text.isNotBlank(),
                    modifier = Modifier.size(40.dp).testTag("harness_submit"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                        disabledContainerColor = colors.surfaceContainerHighest,
                        disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.6f),
                    ),
                ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.harness_submit), modifier = Modifier.size(20.dp)) }
                if (showStopControl) {
                    FilledIconButton(
                        onClick = onCancelTurn,
                        enabled = state.canCancelTurn && !state.isStoppingTurn,
                        modifier = Modifier.size(40.dp).testTag("harness_stop_turn"),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Icon(
                            Icons.Default.Stop,
                            contentDescription = stringResource(
                                if (state.isStoppingTurn) R.string.harness_stopping_turn else R.string.harness_stop
                            ),
                        )
                    }
                }
            }
        }
    }

    if (subagentSheet) {
        HarnessSubagentSheet(
            config = state.subagents,
            onChange = onSetSubagents,
            onDismiss = { subagentSheet = false },
        )
    }

    if (permissionMenu) {
        AlertDialog(
            onDismissRequest = { permissionMenu = false },
            title = { Text(stringResource(R.string.harness_permission_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.harness_permission_description),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (state.permission.options.isEmpty()) {
                        Text(
                            stringResource(R.string.harness_permission_empty),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    state.permission.options.forEach { option ->
                        val selected = option.value == state.permission.currentValue
                        OutlinedButton(
                            onClick = {
                                onSelectPermission(option.value)
                                permissionMenu = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = null)
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Text(option.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                option.description?.takeIf(String::isNotBlank)?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { permissionMenu = false }) {
                    Text(stringResource(R.string.harness_close))
                }
            },
        )
    }
}

/** The model catalog can be refreshed and a default selected before a session exists. */
internal fun harnessModelPickerEnabled(state: NativeHarnessUiState): Boolean {
    val sessionId = state.selectedSessionId
    return state.runtime.status == HarnessRuntimeStatus.RUNNING &&
        (sessionId == null || sessionId !in state.deletingSessionIds)
}
