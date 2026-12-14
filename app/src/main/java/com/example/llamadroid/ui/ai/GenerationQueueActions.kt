package com.example.llamadroid.ui.ai

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.llamadroid.R
import com.example.llamadroid.ui.navigation.Screen

@Composable
fun GenerationQueueHeaderAction(navController: NavController, pendingCount: Int = 0) {
    IconButton(onClick = { navController.navigate(Screen.GenerationQueue.route) }) {
        BadgedBox(badge = {
            if (pendingCount > 0) {
                Badge { Text(if (pendingCount > 99) "99+" else pendingCount.toString()) }
            }
        }) {
            Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.generation_queue_title))
        }
    }
}

/** Gear action that opens the shared image/video generation settings. */
@Composable
fun GenerationSettingsHeaderAction(navController: NavController) {
    IconButton(onClick = { navController.navigate("settings_imagegen") }) {
        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.ui_redesign_gen_settings))
    }
}

/** Keeps both actions readable beside each other or stacked on compact phones. */
@Composable
fun GenerationStartAndQueueButtons(
    startLabel: String,
    startEnabled: Boolean,
    addEnabled: Boolean,
    onStart: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    /** Last run's failure, repeated next to the buttons so it is visible even when the form is scrolled away. */
    errorMessage: String? = null,
    /** When set, the error row shows a dismiss button. */
    onDismissError: (() -> Unit)? = null
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        errorMessage?.takeIf { it.isNotBlank() }?.let { error ->
            var expanded by remember(error) { mutableStateOf(false) }
            var overflowing by remember(error) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = if (expanded) 12 else 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflowing = it.hasVisualOverflow }
                    )
                    if (overflowing || expanded) {
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                            Text(
                                stringResource(if (expanded) R.string.gen_error_show_less else R.string.gen_error_show_more),
                                style = MaterialTheme.typography.labelSmall, maxLines = 1
                            )
                        }
                    }
                }
                onDismissError?.let {
                    IconButton(onClick = it, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.gen_error_dismiss),
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.3f
            if (compact) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onStart, enabled = startEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text(startLabel, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onAdd, enabled = addEnabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Default.Queue, contentDescription = null)
                        Text(stringResource(R.string.generation_queue_add), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onStart, enabled = startEnabled,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text(startLabel, maxLines = 2, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onAdd, enabled = addEnabled,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Icon(Icons.Default.Queue, contentDescription = null)
                        Text(stringResource(R.string.generation_queue_add), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
