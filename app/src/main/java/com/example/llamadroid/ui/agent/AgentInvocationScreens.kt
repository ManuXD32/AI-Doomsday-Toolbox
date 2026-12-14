package com.example.llamadroid.ui.agent

import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import androidx.navigation.NavController
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.service.AgentService
import androidx.compose.ui.input.key.key

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentInvocationDetailScreen(
    navController: NavController,
    invocationId: String
) {
    val context = LocalContext.current
    val db = remember(context) { AppDatabase.getDatabase(context.applicationContext) }
    val invocationFlow = remember(invocationId) { db.agentWorkflowDao().observeInvocation(invocationId) }
    val invocation: com.example.llamadroid.data.db.AgentInvocationEntity? by invocationFlow.collectAsState(initial = null)
    val messageFlow = remember(invocationId) { db.agentChatDao().observeMessagesForInvocation(invocationId) }
    val messages by messageFlow.collectAsState(initial = emptyList())
    val liveMessages by AgentService.messages.collectAsState()
    val loadedInvocation = invocation
    if (loadedInvocation == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    actions = { com.example.llamadroid.ui.walkthrough.FeatureGuideAction() },
                    title = { Text(stringResource(R.string.agent_workspace_tab_agents)) },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                        }
                    }
                )
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.agent_invocation_messages_empty))
            }
        }
    } else {
        AgentInvocationDetailContent(
            invocation = loadedInvocation,
            messages = messages,
            liveMessages = liveMessages,
            onBack = { navController.popBackStack() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentInvocationDetailContent(
    invocation: com.example.llamadroid.data.db.AgentInvocationEntity,
    messages: List<com.example.llamadroid.data.db.AgentMessageEntity>,
    liveMessages: List<AgentService.Companion.ChatMessage>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val database = remember { com.example.llamadroid.data.db.AppDatabase.getDatabase(context.applicationContext) }
    var guidance by rememberSaveable(invocation.id) { mutableStateOf("") }
    var showContextDetails by rememberSaveable(invocation.id) { mutableStateOf(false) }
    val running = invocation.status == "RUNNING"
    val queuedInputsFlow = remember(invocation.conversationId, invocation.id) {
        database.agentWorkflowDao().observeQueuedInputs(invocation.conversationId, invocation.id)
    }
    val queuedInputs by queuedInputsFlow.collectAsState(initial = emptyList())
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    "${invocation.agentClass} - ${invocation.resolvedName}",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    invocationStatusLabel(invocation.status),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                            }
                        },
                        actions = {
                            com.example.llamadroid.ui.walkthrough.FeatureGuideAction()
                            val contextPercent = invocation.contextPercent ?: 0
                            Box(
                                modifier = Modifier.size(52.dp).clickable { showContextDetails = true },
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    progress = { (contextPercent.coerceIn(0, 100)) / 100f },
                                    modifier = Modifier.fillMaxSize().padding(4.dp),
                                    strokeWidth = 4.dp
                                )
                                Text("$contextPercent%", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    )
                },
                bottomBar = {
                    AgentComposerHost(
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (running) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = guidance,
                                    onValueChange = { guidance = it },
                                    modifier = Modifier.weight(1f),
                                    placeholder = { Text(stringResource(R.string.agent_invocation_guidance_hint)) },
                                    maxLines = 4
                                )
                                Spacer(Modifier.width(8.dp))
                                FilledIconButton(
                                    onClick = {
                                        val text = guidance.trim()
                                        if (text.isNotEmpty()) {
                                            AgentService.queueUrgentUserGuidance(
                                                AgentService.Companion.ChatMessage(
                                                    role = "user",
                                                    content = text,
                                                    invocationId = invocation.id
                                                )
                                            )
                                            guidance = ""
                                        }
                                    },
                                    enabled = guidance.isNotBlank()
                                ) { Icon(Icons.Default.Send, stringResource(R.string.action_send)) }
                            }
                        } else {
                            Text(
                                stringResource(R.string.agent_invocation_guidance_unavailable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            ) { padding ->
                val timelineMessages = remember(messages, liveMessages, queuedInputs, invocation.id) {
                    val canonicalIds = buildSet {
                        messages.forEach { add(it.originalId) }
                        liveMessages.forEach { add(it.id) }
                    }
                    val visibleQueuedMessages = queuedInputs
                        .asSequence()
                        .filter { it.content.isNotBlank() && it.id !in canonicalIds }
                        .map { AgentService.queuedInputAsChatMessage(it) }
                        .toList()
                    mergeInvocationTimelineMessages(
                        persistedMessages = messages.map { AgentService.chatMessageFromEntity(it) },
                        liveMessages = liveMessages + visibleQueuedMessages,
                        invocationId = invocation.id
                    )
                }
                val timelineState = rememberLazyListState()
                Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(invocation.task, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(
                                stringResource(
                                    R.string.agent_invocation_context_details,
                                    invocation.modelLabel ?: "—",
                                    invocation.serverPhase ?: "—",
                                    invocation.compactionCount,
                                    invocation.contextPercent ?: 0
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (timelineMessages.isEmpty()) {
                        Text(
                            stringResource(R.string.agent_invocation_messages_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        AgentChatList(
                            messages = timelineMessages,
                            listState = timelineState,
                            showAllOutput = false,
                            onApprove = {},
                            onDeny = {},
                            onDelete = {},
                            onRegenerate = {},
                            onEdit = { _, _ -> },
                            editingMessageId = null,
                            editingText = "",
                            onEditingTextChange = {},
                            onSaveEdit = {},
                            onCancelEdit = {},
                            onToggleOutput = {},
                            readOnly = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
    }
    if (showContextDetails) {
        AlertDialog(
            onDismissRequest = { showContextDetails = false },
            title = { Text(stringResource(R.string.agent_invocation_context_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.agent_invocation_context_details,
                        invocation.modelLabel ?: "—",
                        invocation.serverPhase ?: "—",
                        invocation.compactionCount,
                        invocation.contextPercent ?: 0
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { showContextDetails = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        )
    }
}

@Composable
internal fun AgentInvocationsTab(
    invocations: List<com.example.llamadroid.data.db.AgentInvocationEntity>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (invocations.isEmpty()) {
        Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.agent_invocations_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(invocations.sortedByDescending { it.startedAt }, key = { it.id }) { invocation ->
            Card(
                onClick = { onOpen(invocation.id) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${invocation.agentClass} - ${invocation.resolvedName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    AssistChip(
                        onClick = { onOpen(invocation.id) },
                        label = { Text(invocationStatusLabel(invocation.status)) }
                    )
                    Text(
                        invocation.task,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            invocation.modelLabel?.takeIf { it.isNotBlank() },
                            invocation.backend?.takeIf { it.isNotBlank() },
                            invocation.contextPercent?.let { "$it%" }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun invocationStatusLabel(status: String): String = when (status.uppercase()) {
    "RUNNING" -> stringResource(R.string.agent_invocation_status_running)
    "COMPLETED" -> stringResource(R.string.agent_invocation_status_completed)
    "FAILED" -> stringResource(R.string.agent_invocation_status_failed)
    "CANCELLED" -> stringResource(R.string.agent_invocation_status_cancelled)
    "INTERRUPTED" -> stringResource(R.string.agent_invocation_status_interrupted)
    else -> status
}

