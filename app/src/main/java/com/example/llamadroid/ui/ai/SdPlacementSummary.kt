package com.example.llamadroid.ui.ai

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.llamadroid.R
import com.example.llamadroid.service.SdPlacementPolicy
import com.example.llamadroid.service.SdPlacementPolicy.DeviceLabel

@Composable
internal fun sdDeviceLabel(device: String): String = stringResource(
    when (SdPlacementPolicy.deviceLabel(device)) {
        DeviceLabel.CPU -> R.string.sd_device_cpu
        DeviceLabel.GPU_VULKAN -> R.string.sd_device_gpu_vulkan
        DeviceLabel.GPU_OPENCL -> R.string.sd_device_gpu_opencl
        DeviceLabel.NPU -> R.string.sd_device_npu
    }
)

/**
 * One line under the Engine row: "Text encoder: CPU · Diffusion: NPU · VAE: NPU". Pass the effective VAE
 * (see [SdPlacementPolicy.restoredVaePlacement]); renders nothing on CPU engines.
 */
@Composable
fun SdPlacementSummary(accelerator: String?, textEncoder: String, diffusion: String, vae: String) {
    if (accelerator == null) return
    Text(
        text = stringResource(R.string.sd_placement_summary, sdDeviceLabel(textEncoder), sdDeviceLabel(diffusion), sdDeviceLabel(vae)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}
