package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.service.SdCpuRerunOffer
import com.example.llamadroid.service.SdCpuRerunTimeClass
import com.example.llamadroid.service.VideoGenerationService
import java.util.Locale

/** Video error card; after an accelerator failure it asks before rerunning the whole job on the CPU. */
@Composable
internal fun VideoGenErrorCard(error: String, offer: SdCpuRerunOffer?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val batteryGateState = rememberBatteryOptimizationGateState()
    BatteryOptimizationWarningDialog(state = batteryGateState)
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(error, color = MaterialTheme.colorScheme.onErrorContainer)
            val config = offer?.retryConfig
            if (offer != null && offer.cpuRetryAvailable && config != null) {
                val needGiB = String.format(Locale.US, "%.1f", offer.cpuRetryEstimate.peakGiB)
                val timeText = stringResource(
                    if (offer.cpuRetryEstimate.timeClass == SdCpuRerunTimeClass.HOURS) R.string.video_cpu_retry_time_hours
                    else R.string.video_cpu_retry_time_minutes
                )
                Text(
                    stringResource(R.string.video_cpu_retry_estimate, needGiB, timeText),
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                if (!offer.cpuRetryFits) {
                    val freeGiB = String.format(Locale.US, "%.1f", (offer.availableMiB ?: 0L) / 1024.0)
                    Text(
                        stringResource(R.string.video_cpu_retry_no_ram, needGiB, freeGiB),
                        modifier = Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Button(
                    onClick = {
                        // One-run override: the saved engine setting is untouched; CPU decode needs tiling.
                        val retry = config.copy(forceCpuEngine = true, vaeTiling = true)
                        batteryGateState.runAfterCheck {
                            context.startForegroundService(VideoGenerationService.createStartIntent(context, retry))
                        }
                    },
                    enabled = offer.cpuRetryFits,
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text(stringResource(R.string.video_cpu_retry_button), maxLines = 1)
                }
            }
        }
    }
}
