package com.example.llamadroid.ui.ai.llama.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import com.example.llamadroid.service.compaction.NativeChatOverflowChoices
import com.example.llamadroid.service.compaction.OverflowChoice
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog

/**
 * "Ask" policy dialog: shown while a send waits for Compact / Trim / Cancel. Closing it counts as
 * Cancel. Only requests for [chatId] are shown.
 */
@Composable
internal fun ChatContextOverflowDialog(chatId: Long) {
    val request by NativeChatOverflowChoices.pending.collectAsState()
    val current = request?.takeIf { it.chatId == chatId } ?: return
    AlertDialog(
        onDismissRequest = { current.resolve(OverflowChoice.CANCEL) },
        title = { Text(stringResource(R.string.native_chat_overflow_dialog_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.native_chat_overflow_dialog_body,
                        current.promptTokens,
                        current.contextTokens
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { current.resolve(OverflowChoice.COMPACT) }) {
                Text(stringResource(R.string.native_chat_overflow_compact))
            }
        },
        dismissButton = {
            Column {
                TextButton(onClick = { current.resolve(OverflowChoice.TRIM) }) {
                    Text(stringResource(R.string.native_chat_overflow_trim))
                }
                TextButton(onClick = { current.resolve(OverflowChoice.CANCEL) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}
