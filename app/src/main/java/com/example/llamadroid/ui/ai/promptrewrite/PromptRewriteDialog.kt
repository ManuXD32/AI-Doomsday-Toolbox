package com.example.llamadroid.ui.ai.promptrewrite

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.prompt.rewrite.PromptRewriteContext
import com.example.llamadroid.prompt.rewrite.PromptRewriteGuides
import com.example.llamadroid.prompt.rewrite.PromptRewriteSession
import com.example.llamadroid.prompt.rewrite.PromptRewriteSessions
import com.example.llamadroid.prompt.rewrite.PromptRewriteState
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Outlives the composition so a session can still stop its server after the screen is gone. */
private val rewriteScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/**
 * Preview dialog: guide name, progress/error state, original (collapsed) and rewritten text in a
 * scrollable area. Every exit path closes the session, which stops the server only when the
 * session started it.
 */
@Composable
internal fun PromptRewriteDialog(
    server: UnifiedServer,
    target: PromptRewriteTarget,
    original: String,
    rewriteContext: PromptRewriteContext,
    positiveForReference: String?,
    onReplace: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val session: PromptRewriteSession = remember {
        PromptRewriteSessions.open(appContext, server, rewriteContext, rewriteScope)
    }
    val guideName = remember { PromptRewriteGuides.guideFor(appContext, rewriteContext).displayName }
    val state by session.state.collectAsState()
    var showOriginal by remember { mutableStateOf(false) }

    LaunchedEffect(session) { session.rewrite(original, target, positiveForReference) }
    DisposableEffect(session) {
        onDispose {
            session.cancel()
            rewriteScope.launch { session.close() }
        }
    }

    fun exit(after: () -> Unit) {
        session.cancel()
        rewriteScope.launch { session.close() }
        after()
    }

    val negative = target == PromptRewriteTarget.NEGATIVE
    val result = (state as? PromptRewriteState.Result)?.text
    val busy = state is PromptRewriteState.StartingServer || state is PromptRewriteState.Generating

    AlertDialog(
        onDismissRequest = { exit(onDismiss) },
        title = {
            Text(
                stringResource(
                    if (negative) R.string.prompt_rewrite_dialog_title_negative else R.string.prompt_rewrite_dialog_title
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.prompt_rewrite_guide_label, guideName),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                when (val s = state) {
                    is PromptRewriteState.StartingServer -> ProgressLine(
                        stringResource(R.string.prompt_rewrite_starting_server, s.serverName)
                    )
                    PromptRewriteState.Generating -> ProgressLine(stringResource(R.string.prompt_rewrite_generating))
                    is PromptRewriteState.Failed -> Text(
                        stringResource(R.string.prompt_rewrite_failed, s.message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    else -> Unit
                }
                if (original.isNotBlank()) {
                    TextButton(onClick = { showOriginal = !showOriginal }) {
                        Text(
                            stringResource(
                                if (showOriginal) R.string.prompt_rewrite_original_hide else R.string.prompt_rewrite_original_show
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (showOriginal) {
                        TextBlock(stringResource(R.string.prompt_rewrite_original), original)
                    }
                }
                if (result != null) {
                    TextBlock(stringResource(R.string.prompt_rewrite_rewritten), result)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { exit { onReplace(result.orEmpty()); onDismiss() } }, enabled = !result.isNullOrBlank()) {
                Text(stringResource(R.string.prompt_rewrite_replace), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { session.rewrite(original, target, positiveForReference) }, enabled = !busy) {
                    Text(stringResource(R.string.prompt_rewrite_try_again), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { exit(onDismiss) }) {
                    Text(stringResource(R.string.prompt_rewrite_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    )
}

@Composable
private fun ProgressLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TextBlock(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
