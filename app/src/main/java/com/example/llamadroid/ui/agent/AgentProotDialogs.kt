package com.example.llamadroid.ui.agent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AgentProotEnvironmentEntity
import com.example.llamadroid.data.db.AgentProotEnvironmentSharingMode
import com.example.llamadroid.data.db.AgentProotEnvironmentStatus
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppPageHeader
import com.example.llamadroid.ui.components.AppSectionCard

/**
 * Scrollable picker used by project creation and details. A null selection
 * means “create a fresh isolated environment” and is never an existing shared
 * environment reference.
 */
@Composable
fun AgentProotEnvironmentPicker(
    environments: List<AgentProotEnvironmentEntity>,
    selectedEnvironmentId: String?,
    onSelectionChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    allowCreateIsolated: Boolean = true
) {
    val choices = environments
        .filter { it.sharingMode == AgentProotEnvironmentSharingMode.SHARED || it.id == selectedEnvironmentId }
        .sortedWith(compareBy<AgentProotEnvironmentEntity> { it.sharingMode }.thenBy { it.displayName.lowercase() })
    AppSectionCard(modifier = modifier, shape = AppChromeDefaults.InnerCardShape) {
        AppPageHeader(
            title = stringResource(R.string.agent_proot_environment_choice_title),
            subtitle = stringResource(R.string.agent_proot_environment_choice_desc)
        )
        if (allowCreateIsolated) {
            ProotRadioChoice(
                selected = selectedEnvironmentId == null,
                title = stringResource(R.string.agent_proot_create_isolated),
                detail = stringResource(R.string.agent_proot_create_isolated_desc),
                onClick = { onSelectionChange(null) }
            )
        }
        choices.forEach { environment ->
            ProotRadioChoice(
                selected = selectedEnvironmentId == environment.id,
                title = environment.displayName,
                detail = stringResource(
                    if (environment.sharingMode == AgentProotEnvironmentSharingMode.SHARED) {
                        R.string.agent_proot_shared_environment_detail
                    } else {
                        R.string.agent_proot_isolated_environment_detail
                    },
                    prootEnvironmentStatusLabel(environment.status)
                ),
                onClick = { onSelectionChange(environment.id) }
            )
        }
        if (choices.isEmpty() && !allowCreateIsolated) {
            Text(
                text = stringResource(R.string.agent_proot_no_shared_environments),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProotRadioChoice(
    selected: Boolean,
    title: String,
    detail: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun prootEnvironmentStatusLabel(status: String): String = stringResource(
    when (status) {
        AgentProotEnvironmentStatus.NOT_INSTALLED -> R.string.agent_proot_status_not_installed
        AgentProotEnvironmentStatus.INSTALLING -> R.string.agent_proot_status_installing
        AgentProotEnvironmentStatus.READY -> R.string.agent_proot_status_ready
        AgentProotEnvironmentStatus.UPDATING -> R.string.agent_proot_status_updating
        AgentProotEnvironmentStatus.BROKEN -> R.string.agent_proot_status_broken
        AgentProotEnvironmentStatus.DELETING -> R.string.agent_proot_status_deleting
        else -> R.string.agent_proot_status_unknown
    }
)
