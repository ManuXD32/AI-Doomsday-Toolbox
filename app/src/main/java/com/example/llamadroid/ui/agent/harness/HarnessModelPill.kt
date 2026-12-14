package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.llamadroid.R

/** Display name and effort label of the selected model; the single formatter for pill, Details row and status line. */
internal fun harnessModelPillParts(provider: HarnessProviderUiState): Pair<String?, String?> {
    val selectedProvider = provider.providers.firstOrNull { it.id == provider.selectedProviderId }
    val model = selectedProvider?.let { option -> provider.selectedModel?.let { harnessModelOptionLabel(option, it) } }
        ?: provider.selectedModel
    val efforts = harnessSelectedModelEfforts(provider)
    val effort = provider.selectedReasoningEffort?.let { current ->
        efforts.firstOrNull { it.id == current }?.name ?: current
    }
    return model to effort
}

/**
 * Rounded outlined "<model> · <effort>" pill for the chat top bar. It takes the free width and
 * ellipsizes only the model name, so the effort stays readable. A tap calls [onOpenModelPicker]
 * (the shell hosts the one picker sheet). It takes only the provider slice of the state so
 * unrelated streaming updates skip it. The pill stays
 * tappable while the runtime is stopped; the sheet explains why changes are disabled.
 */
@Composable
fun HarnessModelPill(
    provider: HarnessProviderUiState,
    onOpenModelPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (shownModel, effortLabel) = harnessModelPillParts(provider)
    val modelLabel = shownModel ?: stringResource(R.string.harness_choose_model)
    val applying = provider.applyingModelKey != null || provider.applyingEffort != null ||
        provider.isPreparingModel
    val openLabel = stringResource(R.string.harness_model_picker_open)
    Surface(
        onClick = onOpenModelPicker,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .semantics { contentDescription = listOfNotNull(openLabel, modelLabel, effortLabel).joinToString(", ") }
            .testTag("harness_model_pill"),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Effort is measured first, so only the model name loses width when the bar is tight.
            Text(
                modelLabel,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            effortLabel?.let {
                Text(
                    "· $it",
                    modifier = Modifier.padding(start = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (applying) {
                val applyingLabel = stringResource(R.string.harness_model_picker_applying)
                CircularProgressIndicator(
                    modifier = Modifier.padding(start = 6.dp).size(14.dp)
                        .semantics { contentDescription = applyingLabel }
                        .testTag("harness_model_pill_applying"),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 2.dp).size(18.dp),
                )
            }
        }
    }
}
