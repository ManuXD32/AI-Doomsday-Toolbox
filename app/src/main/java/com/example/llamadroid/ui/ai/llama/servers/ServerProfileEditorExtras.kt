package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog

/**
 * Per-server "Remote access" switch (host 0.0.0.0 vs 127.0.0.1). [apiKeyPort] is the port of a running
 * server whose generated API key can be shown; null hides the key block.
 */
@Composable
internal fun ServerRemoteAccessCard(remote: Boolean, onRemoteChange: (Boolean) -> Unit, apiKeyPort: Int?) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.spe_remote_title), fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(R.string.spe_remote_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = remote, onCheckedChange = onRemoteChange)
            }
            if (remote) {
                Text(
                    stringResource(R.string.spe_remote_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (apiKeyPort != null) ServerApiKeyBlock(port = apiKeyPort, running = true)
            }
        }
    }
}

/** New-server only: copy every option of an existing local server into the draft (instead of built-in defaults). */
@Composable
internal fun CopyFromServerCard(
    servers: List<com.example.llamadroid.data.repository.UnifiedServer>,
    showDialog: Boolean,
    onShowDialog: (Boolean) -> Unit,
    onPick: (com.example.llamadroid.data.repository.UnifiedServer) -> Unit
) {
    val candidates = servers.filter { it.cardId != null && !it.isEasy }
    if (candidates.isEmpty()) return
    OutlinedButton(onClick = { onShowDialog(true) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.spe_copy_from), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (showDialog) {
        WalkthroughAlertDialog(
            onDismissRequest = { onShowDialog(false) },
            title = { Text(stringResource(R.string.spe_copy_from)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        stringResource(R.string.spe_copy_from_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    candidates.forEach { server ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clickable { onPick(server) }.padding(vertical = 8.dp)
                        ) {
                            Text(server.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            server.modelName?.let {
                                Text(
                                    it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { onShowDialog(false) }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}
