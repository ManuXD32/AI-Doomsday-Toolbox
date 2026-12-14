package com.example.llamadroid.ui.agent.harness

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.llamadroid.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val DRAWER_NEEDS_YOU_MAX_CARDS = 3
private const val DRAWER_TASK_MAX_CHARS = 4000

/**
 * Sessions drawer body: header, sessions title row (search, sort/group menu, overflow), compact
 * status and project filter chips, NEEDS YOU cards, date- or project-grouped rows and a bottom
 * "Start a task" pill with a project chip. [secondaryMenu] is the existing overflow
 * (HarnessSecondaryDestinationMenu, which hosts the Projects page entry). [state] carries the
 * sessions of every project; rows of other projects switch the project through [onAction].
 */
@Composable
internal fun HarnessSessionDrawerContent(
    state: NativeHarnessUiState,
    projects: List<HarnessProjectUi>,
    selectedProjectId: String?,
    onAction: (NativeHarnessUiAction) -> Unit,
    onNavigate: (HarnessSurfaceTab) -> Unit,
    secondaryMenu: @Composable () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialGroupByProject: Boolean = false,
    /** Opens the one-sheet "New project" flow (name, import folder/zip, clone). */
    onCreateProject: () -> Unit = {},
) {
    LocalHarnessRecompositionProbe.current?.let { probe -> SideEffect { probe("drawer") } }
    var filter by rememberSaveable { mutableStateOf(HarnessDrawerFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(HarnessDrawerSort.RECENT) }
    var groupByProject by rememberSaveable { mutableStateOf(initialGroupByProject) }
    var projectFilterId by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { onAction(NativeHarnessUiAction.RefreshSessions) }

    val projectFilter = if (groupByProject) null else projects.firstOrNull { it.id == projectFilterId }
    val scopedSessions = remember(state.sessions, projectFilter) {
        harnessDrawerProjectSessions(state.sessions, projectFilter)
    }
    val counts = remember(scopedSessions, state.sessionAttention) {
        harnessDrawerCounts(scopedSessions, state.sessionAttention)
    }
    val visible = remember(scopedSessions, state.sessionAttention, filter, query, sort) {
        harnessDrawerFilter(scopedSessions, state.sessionAttention, filter, query, sort)
    }
    val nowMs = remember(visible) { System.currentTimeMillis() }
    // Projects without chats stay listed (with their "+") in the unfiltered overview.
    val groups = remember(visible, scopedSessions, sort, nowMs, groupByProject, projects, projectFilter, filter, query) {
        val shown = if (projectFilter != null) listOf(projectFilter) else projects
        if (groupByProject) {
            harnessDrawerProjectGroups(
                visible,
                shown,
                includeEmptyProjects = filter == HarnessDrawerFilter.ALL && query.isBlank(),
            )
        } else {
            harnessDrawerGroups(visible, sort, nowMs, ZoneId.systemDefault()) +
                harnessDrawerEmptyProjectGroups(scopedSessions, shown, filter, query)
        }
    }
    val needsYou = remember(scopedSessions, state.sessionAttention, filter, query) {
        if (filter == HarnessDrawerFilter.ALL || filter == HarnessDrawerFilter.NEEDS_YOU) {
            harnessDrawerFilter(scopedSessions, state.sessionAttention, HarnessDrawerFilter.NEEDS_YOU, query, HarnessDrawerSort.RECENT)
                .take(DRAWER_NEEDS_YOU_MAX_CARDS)
        } else {
            emptyList()
        }
    }

    Column(modifier = modifier.fillMaxSize().imePadding().padding(top = 12.dp)) {
        DrawerHeader(state.runtime, onAction, onNavigate, onClose)
        // One tap each: an empty chat in the current project, or the new-project sheet.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val chatProjectId = selectedProjectId?.takeIf { id -> projects.any { it.id == id } }
                ?: projectFilter?.id ?: projects.firstOrNull()?.id
            val newChatLabel = stringResource(R.string.harness_drawer_new_chat)
            val newProjectLabel = stringResource(R.string.harness_drawer_new_project)
            Button(
                onClick = {
                    onAction(
                        chatProjectId?.let { NativeHarnessUiAction.CreateSessionIn(it) }
                            ?: NativeHarnessUiAction.CreateSession,
                    )
                    onClose()
                },
                modifier = Modifier.weight(1f).testTag("harness_drawer_new_chat").semantics {
                    contentDescription = newChatLabel
                },
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.harness_drawer_new_chat_short), maxLines = 1)
            }
            OutlinedButton(
                onClick = { onCreateProject(); onClose() },
                modifier = Modifier.weight(1f).testTag("harness_drawer_new_project").semantics {
                    contentDescription = newProjectLabel
                },
            ) {
                Icon(Icons.Default.CreateNewFolder, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.harness_drawer_new_project_short), maxLines = 1)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.harness_drawer_sessions_title),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { searching = !searching; if (!searching) query = "" },
                modifier = Modifier.testTag("harness_drawer_search"),
            ) {
                Icon(
                    if (searching) Icons.Default.Close else Icons.Default.Search,
                    stringResource(if (searching) R.string.harness_drawer_search_close else R.string.harness_drawer_search),
                )
            }
            Box {
                IconButton(onClick = { sortMenu = true }, modifier = Modifier.testTag("harness_drawer_sort")) {
                    Icon(Icons.Default.SwapVert, stringResource(R.string.harness_drawer_sort))
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.harness_drawer_sort_recent)) },
                        onClick = { sort = HarnessDrawerSort.RECENT; sortMenu = false },
                        trailingIcon = if (sort == HarnessDrawerSort.RECENT) { { Icon(Icons.Default.Check, null) } } else null,
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.harness_drawer_sort_title)) },
                        onClick = { sort = HarnessDrawerSort.TITLE; sortMenu = false },
                        trailingIcon = if (sort == HarnessDrawerSort.TITLE) { { Icon(Icons.Default.Check, null) } } else null,
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.harness_drawer_group_by_project)) },
                        onClick = { groupByProject = !groupByProject; sortMenu = false },
                        trailingIcon = if (groupByProject) { { Icon(Icons.Default.Check, null) } } else null,
                        modifier = Modifier.testTag("harness_drawer_group_by_project"),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.harness_drawer_manage_sessions), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = { sortMenu = false; onNavigate(HarnessSurfaceTab.SESSIONS); onClose() },
                        modifier = Modifier.testTag("harness_drawer_manage_sessions"),
                    )
                }
            }
            secondaryMenu()
        }
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(120) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.harness_drawer_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("harness_drawer_search_field"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HarnessDrawerFilter.entries.forEach { entry ->
                val label = when (entry) {
                    HarnessDrawerFilter.ALL -> R.string.harness_drawer_filter_all
                    HarnessDrawerFilter.RUNNING -> R.string.harness_drawer_filter_running
                    HarnessDrawerFilter.NEEDS_YOU -> R.string.harness_drawer_filter_needs_you
                    HarnessDrawerFilter.ARCHIVED -> R.string.harness_drawer_filter_archived
                }
                val count = counts.of(entry)
                DrawerChip(
                    label = stringResource(label, count),
                    selected = filter == entry,
                    onClick = { filter = entry },
                    accent = if (entry == HarnessDrawerFilter.NEEDS_YOU && count > 0) MaterialTheme.colorScheme.tertiary else null,
                    tag = "harness_drawer_filter_${entry.name.lowercase()}",
                )
            }
        }
        // Grouped by project, the headings already name every project: the chip row would repeat them.
        if (projects.size > 1 && !groupByProject) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp).padding(bottom = 4.dp)
                    .testTag("harness_drawer_project_filters"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DrawerChip(
                    label = stringResource(R.string.harness_drawer_all_projects),
                    selected = projectFilter == null,
                    onClick = { projectFilterId = null },
                    tag = "harness_drawer_project_all",
                )
                projects.forEach { project ->
                    DrawerChip(
                        label = project.title,
                        selected = projectFilter?.id == project.id,
                        onClick = { projectFilterId = project.id },
                        tag = "harness_drawer_project_${project.id}",
                    )
                }
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("harness_drawer_list"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(needsYou, key = { "needs_${it.id}" }) { session ->
                NeedsYouCard(
                    session = session,
                    attention = state.sessionAttention[session.id],
                    onReview = { onAction(NativeHarnessUiAction.SelectSession(session.id)); onClose() },
                )
            }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.harness_drawer_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            groups.forEach { group ->
                if (group.bucket != HarnessDrawerBucket.Flat) {
                    item(key = "bucket_${group.bucket}") {
                        val bucket = group.bucket
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                bucketLabel(bucket),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                            )
                            if (bucket is HarnessDrawerBucket.Project) {
                                IconButton(
                                    onClick = {
                                        onAction(NativeHarnessUiAction.CreateSessionIn(bucket.id))
                                        onClose()
                                    },
                                    modifier = Modifier.size(36.dp).testTag("harness_drawer_project_new_chat_${bucket.id}"),
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        stringResource(R.string.harness_drawer_new_chat_in, bucket.name),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (group.sessions.isEmpty() && group.bucket is HarnessDrawerBucket.Project) {
                    item(key = "no_chats_${group.bucket.id}") {
                        Text(
                            stringResource(R.string.harness_drawer_project_no_chats),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, bottom = 6.dp)
                                .testTag("harness_drawer_project_no_chats_${group.bucket.id}"),
                        )
                    }
                }
                items(group.sessions, key = { "row_${it.id}" }) { session ->
                    SessionRow(
                        session = session,
                        projectName = harnessDrawerProjectName(session, projects),
                        attention = state.sessionAttention[session.id],
                        nowMs = nowMs,
                        deleting = session.id in state.deletingSessionIds,
                        deletionFailed = session.id in state.failedSessionDeletionIds,
                        onSelect = { onAction(NativeHarnessUiAction.SelectSession(session.id)); onClose() },
                        onAction = onAction,
                    )
                }
            }
        }
        StartTaskPill(
            projects = projects,
            defaultProjectId = selectedProjectId ?: projectFilter?.id,
            onStart = { text, projectId ->
                onAction(NativeHarnessUiAction.StartTask(text, projectId))
                onClose()
            },
        )
    }
}

@Composable
private fun DrawerChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    accent: Color? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
        border = BorderStroke(1.dp, accent?.copy(alpha = 0.7f) ?: MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 32.dp).testTag(tag),
    ) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = accent ?: if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
        }
    }
}

@Composable
private fun DrawerHeader(
    runtime: HarnessRuntimeUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onNavigate: (HarnessSurfaceTab) -> Unit,
    onClose: () -> Unit,
) {
    val dot = when (runtime.status) {
        HarnessRuntimeStatus.RUNNING -> MaterialTheme.colorScheme.primary
        HarnessRuntimeStatus.STARTING, HarnessRuntimeStatus.STOPPING -> MaterialTheme.colorScheme.tertiary
        HarnessRuntimeStatus.ERROR, HarnessRuntimeStatus.INTERRUPTED -> MaterialTheme.colorScheme.error
        HarnessRuntimeStatus.STOPPED -> MaterialTheme.colorScheme.outline
    }
    var runtimeMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.harness_drawer_app_name),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box {
            Surface(
                onClick = { runtimeMenu = true },
                shape = RoundedCornerShape(50),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 168.dp).testTag("harness_drawer_runtime_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                    Text(
                        runtime.endpointLabel ?: runtime.instanceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(Icons.Default.ArrowDropDown, null, modifier = Modifier.size(16.dp))
                }
            }
            DropdownMenu(expanded = runtimeMenu, onDismissRequest = { runtimeMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.harness_drawer_environment_details), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { runtimeMenu = false; onNavigate(HarnessSurfaceTab.RUNTIME); onClose() },
                )
                if (runtime.canStop) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.harness_drawer_stop_harness),
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = { runtimeMenu = false; onAction(NativeHarnessUiAction.StopRuntime); onClose() },
                        modifier = Modifier.testTag("harness_drawer_stop_harness"),
                    )
                }
            }
        }
    }
}

@Composable
private fun NeedsYouCard(
    session: HarnessSessionUiState,
    attention: HarnessSessionAttentionUi?,
    onReview: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.tertiary
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.harness_drawer_needs_you_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    modifier = Modifier.weight(1f),
                )
                RelativeTime(session.updatedAtMs, System.currentTimeMillis())
            }
            Text(
                attention?.previewTitle ?: session.title.ifBlank { stringResource(R.string.harness_drawer_needs_you_fallback) },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(
                onClick = onReview,
                modifier = Modifier.fillMaxWidth().testTag("harness_drawer_review_${session.id}"),
            ) { Text(stringResource(R.string.harness_drawer_review)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    session: HarnessSessionUiState,
    projectName: String,
    attention: HarnessSessionAttentionUi?,
    nowMs: Long,
    deleting: Boolean,
    deletionFailed: Boolean,
    onSelect: () -> Unit,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    val status = harnessRowStatus(session, attention)
    val accent = if (status == HarnessSessionStatusKind.NEEDS_YOU) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
    val statusText = stringResource(
        when (status) {
            HarnessSessionStatusKind.WORKING -> R.string.harness_drawer_status_working
            HarnessSessionStatusKind.NEEDS_YOU -> R.string.harness_drawer_status_needs_you
            HarnessSessionStatusKind.STOPPING -> R.string.harness_drawer_status_stopping
            HarnessSessionStatusKind.IDLE -> R.string.harness_drawer_status_idle
        },
    )
    var menuOpen by remember(session.id) { mutableStateOf(false) }
    var renaming by rememberSaveable(session.id) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(session.id) { mutableStateOf(false) }
    val labelRename = stringResource(R.string.harness_rename)
    val labelFork = stringResource(R.string.harness_fork)
    val labelArchive = stringResource(R.string.harness_archive)
    val labelUnarchive = stringResource(R.string.harness_unarchive)
    val labelExport = stringResource(R.string.harness_session_export)
    val labelDelete = stringResource(R.string.harness_session_delete)
    val actionsLabel = stringResource(R.string.harness_drawer_row_menu)
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (session.isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
                .combinedClickable(
                    onClick = onSelect,
                    onLongClick = { menuOpen = true },
                    onLongClickLabel = actionsLabel,
                )
                .semantics {
                    // Long-press menu actions are also exposed to TalkBack and other services.
                    customActions = buildList {
                        if (session.canRename) add(CustomAccessibilityAction(labelRename) { renaming = true; true })
                        if (session.canFork) add(CustomAccessibilityAction(labelFork) { onAction(NativeHarnessUiAction.ForkSession(session.id)); true })
                        if (session.canArchive) add(CustomAccessibilityAction(labelArchive) { onAction(NativeHarnessUiAction.ArchiveSession(session.id)); true })
                        if (session.canUnarchive) add(CustomAccessibilityAction(labelUnarchive) { onAction(NativeHarnessUiAction.UnarchiveSession(session.id)); true })
                        add(CustomAccessibilityAction(labelExport) { onAction(NativeHarnessUiAction.ExportSessionLog(session.id)); true })
                        add(CustomAccessibilityAction(labelDelete) { confirmDelete = true; true })
                    }
                }
                .padding(start = 8.dp, end = 10.dp)
                .testTag("harness_drawer_row_${session.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                when (status) {
                    HarnessSessionStatusKind.WORKING, HarnessSessionStatusKind.STOPPING ->
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    HarnessSessionStatusKind.NEEDS_YOU ->
                        Box(Modifier.size(9.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                    HarnessSessionStatusKind.IDLE ->
                        Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
                }
            }
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp, horizontal = 8.dp)) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.harness_drawer_row_subtitle, statusText, projectName),
                    style = MaterialTheme.typography.bodySmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RelativeTime(session.updatedAtMs, nowMs)
        }
        HarnessSessionRowMenu(
            session = session,
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            deleting = deleting,
            deletionFailed = deletionFailed,
            onRename = { renaming = true },
            onFork = { onAction(NativeHarnessUiAction.ForkSession(session.id)) },
            onArchive = { onAction(NativeHarnessUiAction.ArchiveSession(session.id)) },
            onUnarchive = { onAction(NativeHarnessUiAction.UnarchiveSession(session.id)) },
            onExport = { onAction(NativeHarnessUiAction.ExportSessionLog(session.id)) },
            onDelete = { confirmDelete = true },
        )
    }
    if (renaming) {
        HarnessRenameSessionDialog(
            initialTitle = session.title,
            onDismiss = { renaming = false },
            onConfirm = { title ->
                renaming = false
                onAction(NativeHarnessUiAction.RenameSession(session.id, title))
            },
        )
    }
    if (confirmDelete) {
        HarnessDeleteSessionDialog(
            deletionFailed = deletionFailed,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                if (!deleting || deletionFailed) onAction(NativeHarnessUiAction.DeleteSession(session.id))
            },
        )
    }
}

@Composable
private fun RelativeTime(updatedAtMs: Long?, nowMs: Long) {
    if (updatedAtMs == null) return
    Text(
        DateUtils.getRelativeTimeSpanString(
            updatedAtMs,
            nowMs,
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

@Composable
private fun bucketLabel(bucket: HarnessDrawerBucket): String = when (bucket) {
    HarnessDrawerBucket.Today -> stringResource(R.string.harness_drawer_bucket_today)
    HarnessDrawerBucket.Yesterday -> stringResource(R.string.harness_drawer_bucket_yesterday)
    is HarnessDrawerBucket.Date -> bucket.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    is HarnessDrawerBucket.Project -> bucket.name
    HarnessDrawerBucket.NoProject -> stringResource(R.string.harness_drawer_no_project)
    HarnessDrawerBucket.Unknown, HarnessDrawerBucket.Flat -> stringResource(R.string.harness_drawer_bucket_earlier)
}

/** "Start a task..." pill: one rounded container with the field and a project chip + send button. */
@Composable
private fun StartTaskPill(
    projects: List<HarnessProjectUi>,
    defaultProjectId: String?,
    onStart: (text: String, projectId: String?) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var chosenProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var projectMenu by remember { mutableStateOf(false) }
    val effectiveId = (chosenProjectId ?: defaultProjectId)?.takeIf { id -> projects.any { it.id == id } }
        ?: projects.firstOrNull()?.id
    val project = projects.firstOrNull { it.id == effectiveId }
    val submit = {
        val trimmed = text.trim()
        if (trimmed.isNotEmpty()) {
            text = ""
            onStart(trimmed, effectiveId)
        }
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column {
            TextField(
                value = text,
                onValueChange = { text = it.take(DRAWER_TASK_MAX_CHARS) },
                placeholder = { Text(stringResource(R.string.harness_drawer_start_task_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().testTag("harness_drawer_start_task"),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (projects.isNotEmpty()) {
                        Surface(
                            onClick = { projectMenu = true },
                            shape = RoundedCornerShape(50),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.widthIn(max = 200.dp).testTag("harness_drawer_start_task_project"),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Outlined.Folder, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    project?.title ?: stringResource(R.string.harness_drawer_start_task_choose_project),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(Icons.Default.ArrowDropDown, null, modifier = Modifier.size(16.dp))
                            }
                        }
                        DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                            projects.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = { Icon(Icons.Outlined.Folder, null) },
                                    trailingIcon = if (item.id == effectiveId) { { Icon(Icons.Default.Check, null) } } else null,
                                    onClick = { chosenProjectId = item.id; projectMenu = false },
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = { submit() },
                    enabled = text.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(),
                    modifier = Modifier.size(36.dp).testTag("harness_drawer_start_task_send"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.harness_drawer_start_task_send), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
