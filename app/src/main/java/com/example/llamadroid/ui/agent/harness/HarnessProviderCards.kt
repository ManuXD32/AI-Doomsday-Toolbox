package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard

@Composable
internal fun HarnessProviderFieldControl(
    field: HarnessSchemaField,
    providerId: String,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    when (field.type) {
        HarnessSchemaFieldType.TOGGLE -> HarnessSwitchRow(
            title = field.label,
            description = field.description,
            checked = field.value.equals("true", ignoreCase = true),
            enabled = field.enabled,
            onCheckedChange = {
                onAction(NativeHarnessUiAction.UpdateProviderField(providerId, field.key, it.toString()))
            }
        )
        HarnessSchemaFieldType.TEXT,
        HarnessSchemaFieldType.INTEGER,
        HarnessSchemaFieldType.DECIMAL,
        HarnessSchemaFieldType.JSON -> {
            var draft by rememberSaveable(providerId, field.key) { mutableStateOf(field.value) }
            var upstream by rememberSaveable(providerId, field.key, "upstream") {
                mutableStateOf(field.value)
            }
            LaunchedEffect(providerId, field.key, field.value) {
                // Adopt refreshed values only while the local draft is clean.
                // This keeps a failed or pending save visible to the user.
                if (draft == upstream) draft = field.value
                upstream = field.value
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = field.enabled,
                label = { Text(field.label) },
                supportingText = field.description?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(
                    keyboardType = when (field.type) {
                        HarnessSchemaFieldType.INTEGER -> KeyboardType.Number
                        HarnessSchemaFieldType.DECIMAL -> KeyboardType.Decimal
                        else -> KeyboardType.Text
                    }
                ),
                singleLine = field.type != HarnessSchemaFieldType.JSON,
                minLines = if (field.type == HarnessSchemaFieldType.JSON) 3 else 1
            )
            if (draft != field.value) {
                OutlinedButton(
                    onClick = {
                        onAction(NativeHarnessUiAction.UpdateProviderField(providerId, field.key, draft))
                    },
                    enabled = field.enabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.harness_save))
                }
            }
        }
        HarnessSchemaFieldType.CHOICE -> {
            var expanded by remember(providerId, field.key) { mutableStateOf(false) }
            HarnessChoiceField(
                label = field.label,
                value = field.value,
                expanded = expanded,
                onExpandedChange = { expanded = it },
                options = field.options,
                enabled = field.enabled,
                onOptionSelected = {
                    onAction(NativeHarnessUiAction.UpdateProviderField(providerId, field.key, it))
                    expanded = false
                }
            )
        }
    }
}
@Composable
internal fun HarnessSchemaSectionCard(
    section: HarnessSchemaSection,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        Text(section.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        section.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        section.fields.forEach { field ->
            HarnessSchemaFieldControl(field = field, onAction = onAction)
        }
    }
}
@Composable
internal fun HarnessSchemaFieldControl(
    field: HarnessSchemaField,
    onAction: (NativeHarnessUiAction) -> Unit,
    onFieldChange: ((String, String) -> Unit)? = null
) {
    val update = { value: String ->
        onFieldChange?.invoke(field.key, value)
            ?: onAction(NativeHarnessUiAction.UpdateSchemaField(field.key, value))
    }
    when (field.type) {
        HarnessSchemaFieldType.TOGGLE -> HarnessSwitchRow(
            title = field.label,
            description = field.description,
            checked = field.value.equals("true", ignoreCase = true),
            enabled = field.enabled,
            onCheckedChange = { update(it.toString()) }
        )
        HarnessSchemaFieldType.CHOICE -> {
            var expanded by remember(field.key) { mutableStateOf(false) }
            HarnessChoiceField(
                label = field.label,
                value = field.value.ifBlank { stringResource(R.string.harness_choose_value) },
                expanded = expanded,
                onExpandedChange = { expanded = it },
                options = field.options,
                enabled = field.enabled,
                onOptionSelected = {
                    update(it)
                    expanded = false
                }
            )
            field.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        HarnessSchemaFieldType.TEXT,
        HarnessSchemaFieldType.INTEGER,
        HarnessSchemaFieldType.DECIMAL,
        HarnessSchemaFieldType.JSON -> {
            if (onFieldChange == null) {
                var draft by rememberSaveable(field.key) { mutableStateOf(field.value) }
                var upstream by rememberSaveable(field.key, "upstream") {
                    mutableStateOf(field.value)
                }
                LaunchedEffect(field.key, field.value) {
                    if (draft == upstream) draft = field.value
                    upstream = field.value
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = field.enabled,
                    label = { Text(field.label) },
                    supportingText = field.description?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = when (field.type) {
                            HarnessSchemaFieldType.INTEGER -> KeyboardType.Number
                            HarnessSchemaFieldType.DECIMAL -> KeyboardType.Decimal
                            else -> KeyboardType.Text
                        }
                    ),
                    singleLine = field.type != HarnessSchemaFieldType.JSON,
                    minLines = if (field.type == HarnessSchemaFieldType.JSON) 3 else 1
                )
                if (draft != field.value) {
                    OutlinedButton(
                        onClick = { onAction(NativeHarnessUiAction.UpdateSchemaField(field.key, draft)) },
                        enabled = field.enabled,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.harness_save))
                    }
                }
            } else {
                OutlinedTextField(
                    value = field.value,
                    onValueChange = update,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = field.enabled,
                    label = { Text(field.label) },
                    supportingText = field.description?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = when (field.type) {
                            HarnessSchemaFieldType.INTEGER -> KeyboardType.Number
                            HarnessSchemaFieldType.DECIMAL -> KeyboardType.Decimal
                            else -> KeyboardType.Text
                        }
                    ),
                    singleLine = field.type != HarnessSchemaFieldType.JSON,
                    minLines = if (field.type == HarnessSchemaFieldType.JSON) 3 else 1
                )
            }
        }
    }
    HarnessSchemaFieldReset(field = field, enabled = onFieldChange == null, onAction = onAction)
}
@Composable
internal fun HarnessCapabilitySectionCard(
    section: HarnessCapabilitySectionUi,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        HarnessSectionHeading(title = section.title, icon = Icons.Default.Tune)
        section.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        section.actions.forEach { capability ->
            HarnessCapabilityActionCard(capability = capability, onAction = onAction)
        }
    }
}
@Composable
internal fun HarnessCapabilityActionCard(
    capability: HarnessCapabilityActionUi,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    val values = remember(capability.id) {
        mutableStateMapOf<String, String>().also { map ->
            capability.fields.forEach { field -> map[field.key] = field.value }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(capability.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(capability.summary, style = MaterialTheme.typography.bodySmall)
        capability.fields.forEach { field ->
            HarnessSchemaFieldControl(
                field = field.copy(value = values[field.key] ?: field.value),
                onAction = onAction,
                onFieldChange = { key, value -> values[key] = value }
            )
        }
        Button(
            onClick = {
                onAction(NativeHarnessUiAction.InvokeCapability(capability.id, values.toMap()))
            },
            enabled = capability.enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                stringResource(
                    if (capability.requiresApproval) R.string.harness_run_capability_approval
                    else R.string.harness_run_capability
                )
            )
        }
    }
}
@Composable
internal fun HarnessChoiceField(
    label: String,
    value: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    options: List<String>,
    onOptionSelected: (String) -> Unit,
    enabled: Boolean = true,
    actionText: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    statusText: String? = null,
    statusIsError: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { onExpandedChange(true) },
            enabled = enabled && (options.isNotEmpty() || onAction != null),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            if (onAction != null && actionText != null) {
                DropdownMenuItem(
                    text = { Text(actionText, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = onAction,
                    enabled = actionEnabled,
                )
            }
            statusText?.takeIf(String::isNotBlank)?.let { status ->
                DropdownMenuItem(
                    text = {
                        Text(
                            status,
                            color = if (statusIsError) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {},
                    enabled = false,
                )
            }
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = { onOptionSelected(option) }
                )
            }
        }
    }
}
