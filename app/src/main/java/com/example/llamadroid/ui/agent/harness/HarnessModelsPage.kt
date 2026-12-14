package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.harness.HarnessToolsMode
import com.example.llamadroid.ui.components.AppSectionCard

/**
 * The one Models page: local models first, then the providers the user added, with
 * "Add provider" on top. Unconfigured cloud catalog entries live only inside Add provider.
 */
@Composable
internal fun HarnessModelsListPage(
    provider: HarnessProviderUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onOpenProvider: (String) -> Unit,
    onAddProvider: () -> Unit,
    modifier: Modifier = Modifier,
    toolsMode: HarnessToolsMode = HarnessToolsMode.AUTO,
    subagents: com.example.llamadroid.harness.HarnessSubagentConfig = com.example.llamadroid.harness.HarnessSubagentConfig(),
) {
    val sections = remember(provider.providers, provider.configs, provider.catalogFailures) {
        harnessModelsSections(provider)
    }
    Column(
        modifier = modifier.fillMaxWidth().testTag("harness_models_page"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.harness_models_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(R.string.harness_models_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onAddProvider,
            modifier = Modifier.fillMaxWidth().testTag("harness_models_add_provider"),
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.harness_models_add_provider))
        }
        SectionTitle(stringResource(R.string.harness_models_local_title))
        if (sections.local.isEmpty()) {
            Text(
                stringResource(R.string.harness_models_local_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            sections.local.forEach { row -> HarnessProviderListRow(row, onClick = { onOpenProvider(row.id) }) }
        }
        OutlinedButton(
            onClick = { onAction(NativeHarnessUiAction.OpenManagedLocalServers) },
            modifier = Modifier.fillMaxWidth().testTag("harness_models_manage_local"),
        ) {
            Icon(Icons.Default.Settings, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.harness_models_manage_local),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SectionTitle(stringResource(R.string.harness_models_yours_title))
        if (sections.yours.isEmpty()) {
            Text(
                stringResource(R.string.harness_models_yours_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("harness_models_yours_empty"),
            )
        } else {
            sections.yours.forEach { row -> HarnessProviderListRow(row, onClick = { onOpenProvider(row.id) }) }
        }
        HarnessToolsModeSection(toolsMode, onAction, subagents = subagents)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun HarnessProviderListRow(row: HarnessProviderRow, onClick: () -> Unit) {
    val count = pluralStringResource(R.plurals.harness_models_count, row.modelCount, row.modelCount)
    val summary = row.host?.let { stringResource(R.string.harness_models_row_summary, it, count) } ?: count
    val statusText = when (row.status) {
        HarnessProviderRowStatus.READY -> null
        HarnessProviderRowStatus.NEEDS_KEY -> stringResource(R.string.harness_models_status_needs_key)
        HarnessProviderRowStatus.NEEDS_SIGN_IN -> stringResource(R.string.harness_models_status_needs_signin)
        HarnessProviderRowStatus.UNREACHABLE -> stringResource(R.string.harness_models_status_unreachable)
    }
    AppSectionCard(shape = com.example.llamadroid.ui.components.AppChromeDefaults.InnerCardShape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .testTag("harness_models_row_${harnessStableDestinationPart(row.id)}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    row.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                statusText?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (row.needsContextCount > 0) {
                    Text(
                        pluralStringResource(
                            R.plurals.harness_models_need_context, row.needsContextCount, row.needsContextCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}
