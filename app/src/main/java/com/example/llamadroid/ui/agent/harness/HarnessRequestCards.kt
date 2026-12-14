package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard

@Composable
internal fun HarnessQuestionCard(
    question: HarnessQuestionUi,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    var answer by rememberSaveable(question.id) { mutableStateOf("") }
    var selectedOptions by remember(question.id) { mutableStateOf(emptySet<String>()) }
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        Text(
            question.title.ifBlank { stringResource(R.string.harness_question_default_title) },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(question.prompt, style = MaterialTheme.typography.bodyMedium)
        if (question.options.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                question.options.forEach { option ->
                    if (question.multiSelect) {
                        FilterChip(
                            selected = option in selectedOptions,
                            onClick = {
                                selectedOptions = if (option in selectedOptions) {
                                    selectedOptions - option
                                } else {
                                    selectedOptions + option
                                }
                            },
                            label = {
                                Text(option, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedButton(
                            onClick = {
                                onAction(
                                    NativeHarnessUiAction.AnswerQuestion(
                                        questionId = question.id,
                                        answer = option,
                                        selected = listOf(option)
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(option, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (question.allowsFreeText) {
            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.harness_request_type_answer)) },
                minLines = 2,
                maxLines = 5
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onAction(
                            NativeHarnessUiAction.AnswerQuestion(
                                questionId = question.id,
                                answer = "",
                                custom = true
                            )
                        )
                        answer = ""
                        selectedOptions = emptySet()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.harness_request_skip), maxLines = 1)
                }
                Button(
                    onClick = {
                        onAction(
                            NativeHarnessUiAction.AnswerQuestion(
                                questionId = question.id,
                                answer = answer.trim(),
                                custom = true,
                                selected = selectedOptions.toList()
                            )
                        )
                        answer = ""
                        selectedOptions = emptySet()
                    },
                    enabled = answer.isNotBlank() || selectedOptions.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.harness_request_submit), maxLines = 1)
                }
            }
        }
    }
}
@Composable
internal fun HarnessApprovalCard(
    approval: HarnessApprovalUi,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    AppSectionCard(
        shape = AppChromeDefaults.InnerCardShape,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.56f)
    ) {
        Text(
            approval.title.ifBlank { stringResource(R.string.harness_approval_default_title) },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            approval.summary.ifBlank { stringResource(R.string.harness_approval_default_summary) },
            style = MaterialTheme.typography.bodyMedium
        )
        approval.riskLabel?.let {
            Text(
                stringResource(R.string.harness_risk_label, it),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
        approval.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            SelectionContainer {
                Text(
                    boundedHarnessMessage(detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onAction(NativeHarnessUiAction.Approve(approval.id)) },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.harness_request_allow_once))
            }
            OutlinedButton(
                onClick = { onAction(NativeHarnessUiAction.Reject(approval.id)) },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.harness_request_deny), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
@Composable
internal fun HarnessPlanCard(
    plan: HarnessPlanUi,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        Text(
            plan.title.ifBlank { stringResource(R.string.harness_plan_default_title) },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        if (plan.summary.isNotBlank()) Text(plan.summary, style = MaterialTheme.typography.bodyMedium)
        if (plan.steps.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                plan.steps.forEachIndexed { index, step ->
                    Text(
                        text = stringResource(R.string.harness_plan_step, index + 1, step),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onAction(NativeHarnessUiAction.ApprovePlan(plan.id)) },
                enabled = plan.canApprove && !plan.isApproved,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(if (plan.isApproved) R.string.harness_approved else R.string.harness_approve_plan))
            }
            OutlinedButton(
                onClick = { onAction(NativeHarnessUiAction.RejectPlan(plan.id)) },
                enabled = plan.canReject && !plan.isApproved,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.harness_reject_plan))
            }
        }
    }
}

/**
 * Docked request panel: shows the newest approval (else the newest question) above the composer,
 * outside the transcript stream. Renders nothing when no request is pending.
 */
@Composable
internal fun HarnessDockedRequestPanel(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val approval = state.approvals.lastOrNull()
    val question = state.questions.lastOrNull()
    if (approval == null && question == null) return
    val pending = state.approvals.size + state.questions.size
    // Cap at 45% of the window; an unmeasured (0) container must not collapse the panel.
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val maxPanelHeight = if (windowHeightPx > 0) with(LocalDensity.current) { windowHeightPx.toDp() } * 0.45f else Dp.Infinity
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("harness_docked_request"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = maxPanelHeight)
                .verticalScroll(rememberScrollState()),
        ) {
            if (approval != null) HarnessDockedApproval(approval, pending, onAction)
            else if (question != null) HarnessDockedQuestion(question, pending, onAction)
        }
    }
}

@Composable
private fun HarnessDockedHeader(
    title: String,
    pending: Int,
    trailing: String? = null,
    icon: ImageVector = Icons.Outlined.WarningAmber,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            icon, contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp),
        )
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val extra = if (pending > 1) pluralStringResource(R.plurals.harness_v2_more_requests, pending - 1, pending - 1) else trailing
        extra?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HarnessDockedApproval(
    approval: HarnessApprovalUi,
    pending: Int,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    HarnessDockedHeader(
        title = approval.title.ifBlank { stringResource(R.string.harness_approval_default_title) },
        pending = pending,
        trailing = approval.riskLabel?.let { stringResource(R.string.harness_v2_risk_chip, it) },
    )
    Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (approval.summary.isNotBlank()) {
            Text(
                approval.summary,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        approval.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                SelectionContainer {
                    Text(
                        boundedHarnessMessage(detail),
                        modifier = Modifier
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { onAction(NativeHarnessUiAction.Reject(approval.id)) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.harness_request_deny), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = { onAction(NativeHarnessUiAction.Approve(approval.id)) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) {
                Text(stringResource(R.string.harness_request_allow_once), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HarnessDockedQuestion(
    question: HarnessQuestionUi,
    pending: Int,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    var answer by rememberSaveable(question.id) { mutableStateOf("") }
    var selected by remember(question.id) { mutableStateOf(emptySet<String>()) }
    HarnessDockedHeader(
        title = question.title.ifBlank { stringResource(R.string.harness_question_default_title) },
        pending = pending,
        icon = Icons.AutoMirrored.Outlined.HelpOutline,
    )
    Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            question.prompt,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (question.options.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                question.options.forEach { option ->
                    FilterChip(
                        selected = option in selected,
                        onClick = {
                            if (question.multiSelect) {
                                selected = if (option in selected) selected - option else selected + option
                            } else {
                                onAction(
                                    NativeHarnessUiAction.AnswerQuestion(
                                        questionId = question.id, answer = option, selected = listOf(option),
                                    ),
                                )
                            }
                        },
                        label = { Text(option, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        ),
                    )
                }
            }
        }
        if (question.allowsFreeText) {
            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.harness_request_type_answer)) },
                shape = RoundedCornerShape(14.dp),
                minLines = 1,
                maxLines = 4,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onAction(NativeHarnessUiAction.AnswerQuestion(question.id, answer = "", custom = true))
                        answer = ""
                        selected = emptySet()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.harness_request_skip), maxLines = 1) }
                Button(
                    onClick = {
                        onAction(
                            NativeHarnessUiAction.AnswerQuestion(
                                questionId = question.id,
                                answer = answer.trim(),
                                custom = true,
                                selected = selected.toList(),
                            ),
                        )
                        answer = ""
                        selected = emptySet()
                    },
                    enabled = answer.isNotBlank() || selected.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.harness_request_submit), maxLines = 1) }
            }
        }
    }
}
