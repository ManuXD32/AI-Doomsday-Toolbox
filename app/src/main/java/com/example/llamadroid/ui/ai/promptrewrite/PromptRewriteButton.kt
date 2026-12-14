package com.example.llamadroid.ui.ai.promptrewrite

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.llamadroid.R
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.prompt.rewrite.PromptRewriteContext
import com.example.llamadroid.prompt.rewrite.PromptRewriteGuides
import com.example.llamadroid.prompt.rewrite.PromptRewriteSessions
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.ui.ai.llama.servers.ServerPickerSheet
import com.example.llamadroid.ui.ai.llama.servers.ServerRegistryViewModel

/**
 * "Rewrite the prompt" entry point shared by every prompt field. Tap opens the shared
 * [ServerPickerSheet] (last used server preselected), then the preview dialog. After a
 * replacement an inline Undo row restores the previous text.
 */
@Composable
fun PromptRewriteButton(
    target: PromptRewriteTarget,
    currentText: String,
    context: PromptRewriteContext,
    onReplace: (String) -> Unit,
    modifier: Modifier = Modifier,
    positiveForReference: String? = null,
    enabled: Boolean = true,
) {
    val appContext = LocalContext.current
    val negative = target == PromptRewriteTarget.NEGATIVE
    val negativeSupported = remember(context) {
        !negative || PromptRewriteGuides.negativeSupported(appContext, context)
    }
    var showPicker by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<UnifiedServer?>(null) }
    var undoText by remember { mutableStateOf<String?>(null) }
    // The undo offer disappears once the field returns to the old text (or the user edits further).
    LaunchedEffect(currentText) {
        if (undoText != null && currentText == undoText) undoText = null
    }
    val textOk = negative || currentText.isNotBlank()
    val active = enabled && negativeSupported && textOk

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextButton(onClick = { showPicker = true }, enabled = active) {
            Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(
                    if (negative) R.string.prompt_rewrite_button_negative else R.string.prompt_rewrite_button_positive
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!negativeSupported) {
            Text(
                text = stringResource(R.string.prompt_rewrite_negative_ignored),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        undoText?.let { previous ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.prompt_rewrite_undo_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    undoText = null
                    onReplace(previous)
                }) {
                    Text(stringResource(R.string.prompt_rewrite_undo), maxLines = 1)
                }
            }
        }
    }

    if (showPicker) {
        val registry: ServerRegistryViewModel = viewModel()
        val servers by registry.servers.collectAsState()
        val lastKey = remember { PromptRewriteSessions.lastServerKey(appContext) }
        val preselected = servers.firstOrNull { PromptRewriteSessions.serverKey(it) == lastKey }?.rowId
        ServerPickerSheet(
            viewModel = registry,
            selectedRowId = preselected,
            title = stringResource(R.string.prompt_rewrite_picker_title),
            onDismiss = { showPicker = false },
            onPick = {},
            onPickServer = { server ->
                PromptRewriteSessions.rememberServer(appContext, server)
                showPicker = false
                chosen = server
            }
        )
    }

    chosen?.let { server ->
        PromptRewriteDialog(
            server = server,
            target = target,
            original = currentText,
            rewriteContext = context,
            positiveForReference = positiveForReference,
            onReplace = { text ->
                undoText = currentText
                onReplace(text)
            },
            onDismiss = { chosen = null }
        )
    }
}
