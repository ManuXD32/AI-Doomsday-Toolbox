package com.example.llamadroid.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DynamicFeatureManager

/**
 * The Hexagon (NPU) engines are a manual, experimental choice: the option only exists when the SoC has a
 * packaged HTP skel (`DeviceAcceleration.hexagonHtpArch()`), and it is enabled once its module is installed.
 */
@Composable
internal fun hexagonNativeBinaryOption(value: String, supported: Boolean, installed: Boolean): NativeBinaryOption? {
    if (!supported) return null
    return NativeBinaryOption(
        value = value,
        label = stringResource(R.string.general_native_binary_hexagon_experimental),
        detail = if (installed) {
            stringResource(R.string.general_native_binary_available_npu_engine)
        } else {
            stringResource(R.string.general_native_binary_hexagon_module_missing)
        },
        enabled = installed
    )
}

internal fun isHexagonSelectionSupported(isSnapdragonCompatible: Boolean): Boolean =
    isSnapdragonCompatible && DeviceAcceleration.hexagonHtpArch() != null

internal fun isHexagonModuleInstalled(context: Context, moduleName: String): Boolean =
    DynamicFeatureManager.isModuleInstalled(context, moduleName)

@Composable
internal fun HexagonEngineInstallButton(context: Context, llmInstalled: Boolean, mediaInstalled: Boolean) {
    if (llmInstalled && mediaInstalled) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick = {
                if (!llmInstalled) DynamicFeatureManager.installModule(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_HEXAGON)
                if (!mediaInstalled) DynamicFeatureManager.installModule(context, DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_HEXAGON)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.general_native_binary_hexagon_install))
        }
        Text(
            stringResource(R.string.general_native_binary_hexagon_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
        )
    }
}
