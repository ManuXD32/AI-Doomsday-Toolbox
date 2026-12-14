package com.example.llamadroid.harness

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.llamadroid.R
import com.example.llamadroid.ui.agent.AgentWorkspaceScreen

/**
 * Harness Files tab body: the shared workspace file browser, embedded for the active project.
 * [folders] remembers the last folder per project so it survives switching tabs; a project without
 * an entry opens at its root.
 */
@Composable
fun HarnessProjectFilesPane(
    navController: NavController,
    runtimeId: String,
    workspaceId: String,
    folders: MutableMap<String, String>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var readyFor by remember { mutableStateOf<String?>(null) }
    var failedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(runtimeId, workspaceId) {
        readyFor = null
        failedFor = null
        if (HarnessProjectFilesNavigator.selectProject(context, runtimeId, workspaceId)) readyFor = workspaceId
        else failedFor = workspaceId
    }
    Box(modifier = modifier.fillMaxSize().testTag("harness_files_browser")) {
        when {
            readyFor == workspaceId -> key(runtimeId, workspaceId) {
                AgentWorkspaceScreen(
                    navController = navController,
                    embedded = true,
                    savedPath = folders[workspaceId].orEmpty(),
                    onPathChange = { folders[workspaceId] = it },
                )
            }
            failedFor == workspaceId -> Text(
                stringResource(R.string.harness_files_open_failed),
                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                color = MaterialTheme.colorScheme.error,
            )
            else -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }
    }
}
