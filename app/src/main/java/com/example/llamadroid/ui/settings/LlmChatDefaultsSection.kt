package com.example.llamadroid.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.EffectiveLlamaBinary
import com.example.llamadroid.service.LlamaExtraArgs
import com.example.llamadroid.service.LlamaExtraOptions
import com.example.llamadroid.service.LlamaReasoning

/** Chat defaults & temperature; [extra] adds host-specific items (the server editor's chat-tool defaults). */
internal fun LazyListScope.llmChatDefaultsItems(settingsRepo: SettingsRepository, extra: (LazyListScope.() -> Unit)?) {
    llmSectionHeader("chat", R.string.llm_r42_sec_chat_title, R.string.llm_r42_sec_chat_desc)
    item {
        val temp by settingsRepo.temperature.collectAsState()
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                val tempAuto = temp < 0f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.llm_temperature),
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (tempAuto) stringResource(R.string.llm_temperature_auto)
                        else String.format(java.util.Locale.getDefault(), "%.2f", temp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = tempAuto,
                        onCheckedChange = { auto ->
                            settingsRepo.setTemperature(if (auto) -1f else LLM_TEMPERATURE_START)
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Slider(
                    value = if (tempAuto) LLM_TEMPERATURE_START else temp,
                    // Two decimals so the stored value is 0.6, never 0.6000001.
                    onValueChange = { settingsRepo.setTemperature(roundLaunchTemperature(it)) },
                    enabled = !tempAuto,
                    valueRange = 0f..2f,
                    steps = 19
                )
                Text(
                    stringResource(R.string.llm_temperature_auto_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    extra?.invoke(this)
}
