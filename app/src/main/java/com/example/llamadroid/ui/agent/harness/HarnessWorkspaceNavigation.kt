package com.example.llamadroid.ui.agent.harness

import androidx.compose.material3.AssistChip
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.Folder
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel

/** Stable project identity supplied by the workspace owner. */
@androidx.compose.runtime.Immutable
data class HarnessProjectUi(
    val id: String,
    val title: String,
    val projectFolder: String,
    val backendLabel: String,
    val threadIds: Set<String> = emptySet(),
)

/** A destination in the native Harness history. Project identity is kept with every tab. */
internal data class HarnessNavigationLocation(
    val projectId: String?,
    val tab: HarnessSurfaceTab,
)

internal data class HarnessNavigationBackResult(
    val history: List<String>,
    val destination: HarnessNavigationLocation?,
)

/** Header entry contract: available in every Harness location and independent of a chat session. */
internal object HarnessAppToolsNavigationContract {
    const val testTag = "harness_app_tools_settings"
    const val requiresSelectedSession = false
}

/** Back follows the workspace hierarchy, regardless of how many panels were visited. */
@Suppress("UNUSED_PARAMETER") // kept for call-site/API stability; there is no project picker parent any more
internal fun harnessNavigationParent(
    current: HarnessNavigationLocation,
    projectNavigationEnabled: Boolean,
): HarnessNavigationLocation? =
    if (current.tab != HarnessSurfaceTab.CONVERSATION) current.copy(tab = HarnessSurfaceTab.CONVERSATION)
    else null // The conversation is the root: there is no project picker above it.

private const val HARNESS_NAVIGATION_SEPARATOR = '\u001f'

/** String keys keep the small navigation stack saveable across configuration changes. */
internal fun harnessNavigationLocationKey(location: HarnessNavigationLocation): String =
    buildString {
        location.projectId?.let(::append)
        append(HARNESS_NAVIGATION_SEPARATOR)
        append(location.tab.name)
    }

internal fun harnessNavigationLocationFromKey(key: String): HarnessNavigationLocation? {
    val separator = key.lastIndexOf(HARNESS_NAVIGATION_SEPARATOR)
    if (separator < 0) return null
    val projectId = key.substring(0, separator).takeIf(String::isNotEmpty)
    val tab = runCatching { HarnessSurfaceTab.valueOf(key.substring(separator + 1)) }.getOrNull()
        ?: return null
    return HarnessNavigationLocation(projectId, tab)
}

internal fun harnessNavigationPush(
    history: List<String>,
    destination: HarnessNavigationLocation,
): List<String> {
    val key = harnessNavigationLocationKey(destination)
    return if (history.lastOrNull() == key) history else history + key
}

internal fun harnessNavigationBack(history: List<String>): HarnessNavigationBackResult {
    if (history.size <= 1) return HarnessNavigationBackResult(history, null)
    val previousHistory = history.dropLast(1)
    return HarnessNavigationBackResult(
        history = previousHistory,
        destination = previousHistory.lastOrNull()?.let(::harnessNavigationLocationFromKey),
    )
}

internal fun harnessNavigationPruneProjects(
    history: List<String>,
    projectIds: Set<String>,
): List<String> {
    val pruned = history.filter { key ->
        harnessNavigationLocationFromKey(key)?.let { location ->
            location.projectId == null || location.projectId in projectIds
        } == true
    }
    return pruned.ifEmpty {
        listOf(
            harnessNavigationLocationKey(
                HarnessNavigationLocation(null, HarnessSurfaceTab.CONVERSATION)
            )
        )
    }
}

/** Runtime controls remain in the menu; this shortcut is reserved for actionable failures. */
internal fun harnessRuntimeNeedsAttention(runtime: HarnessRuntimeUiState): Boolean {
    if (runtime.status == HarnessRuntimeStatus.ERROR || runtime.status == HarnessRuntimeStatus.INTERRUPTED) {
        return true
    }
    val code = runtime.errorCode.orEmpty().uppercase()
    return code.contains("TIMEOUT") || code.contains("TIMED_OUT") || code.contains("TIMEDOUT")
}

internal enum class HarnessSurfaceTab {
    CONVERSATION,
    PLAN,
    REQUESTS,
    CHANGES,
    TOOLS,
    FILES,
    COMMANDS,
    TERMINAL,
    /** Background jobs of the selected chat (one implementation; the sheet and Extensions link here). */
    JOBS,
    RUNTIME,
    /** Projects list/management page reached from the drawer menu (not an entry screen). */
    PROJECTS,
    SESSIONS,
    SETTINGS,
    EXTENSIONS,
    WEB,
}

internal fun HarnessProjectUi.containsThread(session: HarnessSessionUiState): Boolean =
    session.id in threadIds

/**
 * Project selection is identity based.  A deleted workspace may leave a saved selection in the
 * Compose state while Room is reloading; treating that stale id as a real project would expose
 * the controller's unfiltered session list and make a newly created project appear to inherit
 * the old chat.  Display names are deliberately absent from this check.
 */
internal fun isHarnessProjectSelectionValid(
    selectedProjectId: String?,
    projects: List<HarnessProjectUi>,
): Boolean = selectedProjectId != null && projects.any { it.id == selectedProjectId }

/**
 * Projects own the session transcript. During project selection, Room reload, or project
 * recreation the controller can still expose the previous session payload for one frame. Keep
 * the session list visible for routing, but clear content until a session belonging to the
 * selected project is canonical again.
 */
internal fun projectScopedHarnessState(
    state: NativeHarnessUiState,
    visibleSessions: List<HarnessSessionUiState>,
    visibleSessionIds: Set<String>,
    projectWorkspace: HarnessWorkspaceUiState,
    projectNavigationEnabled: Boolean,
    selectedProjectPresent: Boolean,
): NativeHarnessUiState {
    val selectedSessionIsCanonical = state.selectedSessionId != null &&
        state.selectedSessionId in visibleSessionIds
    val clearProjection = (state.selectedSessionId != null && !selectedSessionIsCanonical) ||
        (projectNavigationEnabled && (!selectedProjectPresent || !selectedSessionIsCanonical))
    return if (!clearProjection) {
        state.copy(sessions = visibleSessions, workspace = projectWorkspace)
    } else {
        state.copy(
            sessions = visibleSessions,
            workspace = projectWorkspace,
            selectedSessionId = null,
            transcript = emptyList(),
            structuredTranscript = emptyList(),
            attachments = emptyList(),
            questions = emptyList(),
            approvals = emptyList(),
            plans = emptyList(),
            queue = emptyList(),
            commandHistory = HarnessCommandHistoryUiState(),
            goal = null,
        )
    }
}

@Composable
internal fun HarnessProjectsLanding(
    projects: List<HarnessProjectUi>,
    onOpenProject: (String) -> Unit,
    onCreateProject: () -> Unit,
    modifier: Modifier = Modifier,
    onRenameProject: (HarnessProjectUi) -> Unit = {},
    onRemoveProject: (HarnessProjectUi) -> Unit = {},
    canBatchRemove: Boolean = false,
    onBatchRemove: (List<HarnessProjectUi>) -> Unit = {},
) {
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedProjectIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    androidx.compose.runtime.LaunchedEffect(projects, canBatchRemove) {
        val projectIds = projects.mapTo(mutableSetOf()) { it.id }
        selectedProjectIds = selectedProjectIds.intersect(projectIds)
        if (!canBatchRemove) selectionMode = false
    }

    fun toggleSelection(projectId: String) {
        selectedProjectIds = if (projectId in selectedProjectIds) {
            selectedProjectIds - projectId
        } else {
            selectedProjectIds + projectId
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_projects_landing"),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "projects-intro") {
            Text(
                stringResource(R.string.harness_projects_description),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        item(key = "projects-start-label") {
            HarnessPagesSectionLabel(stringResource(R.string.harness_pages_start_project))
        }
        item(key = "projects-start-group") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onCreateProject)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("harness_project_create"),
                ) {
                    Text(
                        stringResource(R.string.harness_pages_new_empty_project),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.harness_pages_new_empty_project_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (projects.isEmpty()) {
            item(key = "projects-empty") {
                AppStatePanel(
                    kind = AppStateKind.Empty,
                    title = stringResource(R.string.harness_projects_empty_title),
                    message = stringResource(R.string.harness_projects_empty_description),
                    actionLabel = stringResource(R.string.harness_project_create),
                    onAction = onCreateProject,
                )
            }
        } else {
            item(key = "projects-count") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HarnessPagesSectionLabel(
                        stringResource(R.string.harness_projects_count, projects.size),
                        modifier = Modifier.weight(1f),
                    )
                    if (canBatchRemove) {
                        TextButton(
                            onClick = {
                                selectionMode = !selectionMode
                                selectedProjectIds = emptySet()
                            },
                            modifier = Modifier.testTag("harness_project_batch_select"),
                        ) {
                            Text(
                                stringResource(
                                    if (selectionMode) R.string.harness_project_batch_cancel_selection
                                    else R.string.harness_project_batch_select,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (selectionMode) {
                            TextButton(
                                onClick = { selectedProjectIds = projects.mapTo(mutableSetOf()) { it.id } },
                                modifier = Modifier.testTag("harness_project_batch_select_all"),
                            ) {
                                Text(
                                    stringResource(R.string.harness_project_batch_select_all),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (selectionMode) {
                item(key = "projects-batch") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(R.string.harness_project_batch_selected_count, selectedProjectIds.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                onBatchRemove(projects.filter { it.id in selectedProjectIds })
                                selectionMode = false
                                selectedProjectIds = emptySet()
                            },
                            enabled = selectedProjectIds.size >= 2,
                            modifier = Modifier.testTag("harness_project_batch_remove"),
                        ) {
                            Text(stringResource(R.string.harness_project_batch_remove), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            items(projects, key = { "project-${it.id}" }) { project ->
                var actionsExpanded by remember(project.id) { mutableStateOf(false) }
                val openDescription = stringResource(R.string.harness_project_open, project.title)
                val actionsDescription = stringResource(R.string.harness_project_actions, project.title)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                role = Role.Button,
                                onClick = {
                                    if (selectionMode) toggleSelection(project.id)
                                    else onOpenProject(project.id)
                                },
                            )
                            .semantics(mergeDescendants = true) {
                                contentDescription = openDescription
                            }
                            .testTag("harness_project_${project.id}")
                            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (selectionMode) {
                            Checkbox(
                                checked = project.id in selectedProjectIds,
                                onCheckedChange = { toggleSelection(project.id) },
                                modifier = Modifier.testTag("harness_project_batch_check_${project.id}"),
                            )
                        } else {
                            Icon(
                                Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                project.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.harness_project_threads, project.threadIds.size) +
                                    " \u00B7 " + project.projectFolder,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { actionsExpanded = true },
                                modifier = Modifier.testTag("harness_project_actions_${project.id}"),
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = actionsDescription)
                            }
                            DropdownMenu(
                                expanded = actionsExpanded,
                                onDismissRequest = { actionsExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_rename)) },
                                    onClick = {
                                        actionsExpanded = false
                                        onRenameProject(project)
                                    },
                                    modifier = Modifier.testTag("harness_project_rename_${project.id}"),
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_remove)) },
                                    onClick = {
                                        actionsExpanded = false
                                        onRemoveProject(project)
                                    },
                                    modifier = Modifier.testTag("harness_project_remove_${project.id}"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HarnessPagesSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(start = 8.dp, top = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Deep-link / attention destination for [initialTab]; null when unknown. Requests and plans are inline in the chat now. */
internal fun harnessInitialSurface(initialTab: String?): HarnessSurfaceTab? = when (initialTab?.trim()?.lowercase()) {
    "requests", "plan", "conversation" -> HarnessSurfaceTab.CONVERSATION
    "settings" -> HarnessSurfaceTab.SETTINGS
    "runtime" -> HarnessSurfaceTab.RUNTIME // installation-wide, like settings
    "projects" -> HarnessSurfaceTab.PROJECTS
    else -> null
}

/** Work tabs: Chat, Files (with attachment count), Terminal and Jobs (with running count). */
@Composable
internal fun HarnessWorkTabs(
    selectedTab: HarnessSurfaceTab,
    onSelected: (HarnessSurfaceTab) -> Unit,
    modifier: Modifier = Modifier,
    attachmentCount: Int = 0,
    runningJobCount: Int = 0,
) {
    val filesLabel = stringResource(R.string.harness_tab_files).let { label ->
        if (attachmentCount > 0) stringResource(R.string.harness_shell_tab_files_count, label, attachmentCount) else label
    }
    val tabs = listOf(
        HarnessSurfaceTab.CONVERSATION to stringResource(R.string.harness_tab_conversation),
        HarnessSurfaceTab.FILES to filesLabel,
        HarnessSurfaceTab.TERMINAL to stringResource(R.string.harness_tab_terminal),
        HarnessSurfaceTab.JOBS to stringResource(R.string.harness_jobs_title).let { label ->
            if (runningJobCount > 0) stringResource(R.string.harness_shell_tab_files_count, label, runningJobCount) else label
        },
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .testTag("harness_work_tabs"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { (tab, label) ->
                val selected = selectedTab == tab
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
                    modifier = Modifier
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelected(tab) })
                        .testTag("harness_work_tab_${tab.name.lowercase()}"),
                ) {
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** "<session title> · <environment>" header subtitle; omits whichever part is unknown. */
@Composable
internal fun harnessHeaderSubtitle(sessionTitle: String?, environmentName: String?): String? {
    val session = sessionTitle?.takeIf { it.isNotBlank() }
    val environment = environmentName?.takeIf { it.isNotBlank() }
    return when {
        session != null && environment != null ->
            stringResource(R.string.harness_header_subtitle_env, session, environment)
        else -> session ?: environment
    }
}

@Composable
internal fun HarnessPlanTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showGoalEditor by rememberSaveable(state.selectedSessionId) { mutableStateOf(false) }
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_plan_tab"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "plan-goal") {
            HarnessGoalDisclosure(state.goal, showGoalEditor) { showGoalEditor = it }
        }
        if (showGoalEditor) item(key = "plan-goal-editor") {
            HarnessGoalPanel(goal = state.goal, onAction = onAction)
        }
        if (state.plans.isEmpty()) {
            item(key = "plan-empty") {
                AppStatePanel(
                    kind = AppStateKind.Empty,
                    title = stringResource(R.string.harness_plan_empty_title),
                    message = stringResource(R.string.harness_plan_empty_description),
                )
            }
        } else {
            items(state.plans, key = { "plan-${it.id}" }) { plan ->
                HarnessPlanCard(plan = plan, onAction = onAction)
            }
        }
    }
}

@Composable
internal fun HarnessRequestsTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_requests_tab"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.notice?.let { notice -> item(key = "requests-notice") { HarnessNoticeBanner(notice, onAction) } }
        if (state.questions.isNotEmpty()) {
            item(key = "requests-questions-title") {
                HarnessSectionHeading(stringResource(R.string.harness_questions_title), Icons.Default.PendingActions)
            }
            items(state.questions, key = { "request-question-${it.id}" }) { HarnessQuestionCard(it, onAction) }
        }
        if (state.approvals.isNotEmpty()) {
            item(key = "requests-approvals-title") {
                HarnessSectionHeading(stringResource(R.string.harness_approvals_title), Icons.Default.Settings)
            }
            items(state.approvals, key = { "request-approval-${it.id}" }) { HarnessApprovalCard(it, onAction) }
        }
        if (state.queue.isNotEmpty()) {
            item(key = "requests-queue-title") {
                HarnessSectionHeading(stringResource(R.string.harness_queue_title), Icons.Default.PendingActions)
            }
            items(state.queue, key = { "request-queue-${it.id}" }) { HarnessQueueCard(it, onAction) }
        }
        if (state.questions.isEmpty() && state.approvals.isEmpty() && state.queue.isEmpty()) {
            item(key = "requests-empty") {
                AppStatePanel(
                    kind = AppStateKind.Empty,
                    title = stringResource(R.string.harness_requests_empty_title),
                    message = stringResource(R.string.harness_requests_empty_description),
                )
            }
        }
    }
}

@Composable
internal fun HarnessFilesTab(
    state: NativeHarnessUiState,
    workspaceId: String,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    /** The embedded project file browser; null (previews, tests) falls back to the attachment list. */
    filesContent: (@Composable (String) -> Unit)? = null,
) {
    if (filesContent != null) {
        Column(modifier = modifier.fillMaxWidth().testTag("harness_files_tab")) {
            if (state.attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.attachments.forEach { attachment ->
                        AssistChip(
                            onClick = { onAction(NativeHarnessUiAction.OpenAttachment(attachment.id)) },
                            enabled = !attachment.isUploading,
                            label = { Text(attachment.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.widthIn(max = 220.dp),
                            leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) },
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { filesContent(workspaceId) }
        }
        return
    }
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_files_tab"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.attachments.isNotEmpty()) {
            item(key = "files-thread-title") {
                HarnessSectionHeading(stringResource(R.string.harness_files_thread_title), Icons.Default.Description)
            }
            items(state.attachments, key = { "attachment-${it.id}" }) { attachment ->
                AppSectionCard(shape = AppChromeDefaults.CompactShape) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.Description, contentDescription = null)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(attachment.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(attachment.mediaType, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (attachment.isUploading) {
                            Text(stringResource(R.string.harness_files_uploading), style = MaterialTheme.typography.labelSmall)
                        } else {
                            OutlinedButton(onClick = { onAction(NativeHarnessUiAction.OpenAttachment(attachment.id)) }) {
                                Text(stringResource(R.string.harness_files_attached))
                            }
                        }
                    }
                }
            }
        }
        if (state.attachments.isEmpty()) {
            item(key = "files-thread-empty") {
                Text(
                    stringResource(R.string.harness_files_thread_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun HarnessChangesFallback(
    state: NativeHarnessUiState,
    modifier: Modifier = Modifier,
) {
    val changedFiles = remember(state.structuredTranscript) {
        state.structuredTranscript.flatMap { item ->
            item.parts.filterIsInstance<NativeHarnessStructuredTranscriptPart.File>().map { it.attachment }
        }.distinctBy { it.attachmentId }
    }
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_changes_tab"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "changes-heading") {
            AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
                Text(stringResource(R.string.harness_changes_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.harness_changes_description), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (changedFiles.isEmpty()) item(key = "changes-empty") {
            AppStatePanel(
                kind = AppStateKind.Empty,
                title = stringResource(R.string.harness_changes_empty_title),
                message = stringResource(R.string.harness_changes_empty_description),
            )
        } else items(changedFiles, key = { "changed-file-${it.attachmentId}" }) { file ->
            AppSectionCard(shape = AppChromeDefaults.CompactShape) {
                Text(file.name ?: file.attachmentId, maxLines = 1, overflow = TextOverflow.Ellipsis)
                file.mediaType?.takeIf(String::isNotBlank)?.let { mediaType ->
                    Text(mediaType, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
