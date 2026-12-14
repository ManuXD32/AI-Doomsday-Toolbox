package com.example.llamadroid.ui.components

import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.util.DynamicFeatureManager
import com.example.llamadroid.util.UpscalerAssetPackSupport
import com.example.llamadroid.util.UpscalerAssetPackSupport.PreparationState
import com.example.llamadroid.util.AssetDownloadErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.ui.window.DialogProperties

/**
 * Dialog shown when the upscaler runtime needs its transient Play-delivered assets.
 */
@Composable
fun AssetDownloadDialog(
    onDismiss: () -> Unit,
    onDownloadAll: () -> Unit,
    onSkip: () -> Unit,
    /** Offered after a failed Play download; opens the GitHub-release fallback. */
    onFallback: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var currentState by remember { mutableStateOf<PreparationState>(PreparationState.Pending) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var errorKind by remember { mutableStateOf<AssetDownloadErrors.Kind?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        isDownloading = false
        downloadProgress = 0
        currentState = PreparationState.Pending
        errorMessage = null
        errorKind = null
    }

    fun startDownload() {
        downloadJob?.cancel()
        isDownloading = true
        downloadProgress = 0
        currentState = PreparationState.Pending
        errorMessage = null
        errorKind = null
        downloadJob = scope.launch {
            UpscalerAssetPackSupport.prepareForUse(context).collectLatest { state ->
                currentState = state
                when (state) {
                    is PreparationState.Downloading -> downloadProgress = state.progress
                    is PreparationState.Completed -> {
                        isDownloading = false
                        downloadJob = null
                        onDownloadAll()
                    }
                    is PreparationState.Failed -> {
                        errorMessage = state.error
                        errorKind = state.kind ?: AssetDownloadErrors.Kind.UNKNOWN
                        isDownloading = false
                        downloadJob = null
                    }
                    else -> {}
                }
            }
            // The flow ended without a terminal state: never leave the dialog spinning.
            if (isDownloading) {
                errorKind = AssetDownloadErrors.Kind.UNKNOWN
                isDownloading = false
                downloadJob = null
            }
        }
    }

    val featureInstalled = remember(isDownloading) {
        DynamicFeatureManager.isModuleInstalled(context, DynamicFeatureManager.MODULE_UPSCALER)
    }
    val modelsReady = remember(isDownloading) {
        UpscalerAssetPackSupport.areModelsReady(context)
    }

    AlertDialog(
        onDismissRequest = { if (isDownloading) cancelDownload() else onDismiss() },
        title = {
            Text(
                text = stringResource(R.string.feature_upscaler_download_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (isDownloading) {
                    val statusText = when (currentState) {
                        is PreparationState.Pending -> stringResource(R.string.feature_status_pending)
                        is PreparationState.InstallingFeature -> stringResource(R.string.feature_status_installing_feature)
                        is PreparationState.Downloading -> stringResource(R.string.feature_downloading)
                        is PreparationState.Extracting -> stringResource(R.string.feature_status_extracting)
                        is PreparationState.RemovingPack -> stringResource(R.string.feature_status_removing_pack)
                        is PreparationState.Completed -> stringResource(R.string.feature_status_completed)
                        is PreparationState.Failed -> stringResource(R.string.feature_status_failed)
                    }

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (currentState is PreparationState.Downloading) {
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "$downloadProgress%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = when (currentState) {
                                is PreparationState.InstallingFeature -> stringResource(R.string.feature_status_installing_feature_desc)
                                is PreparationState.Extracting -> stringResource(R.string.feature_status_extracting_desc)
                                is PreparationState.RemovingPack -> stringResource(R.string.feature_status_removing_pack_desc)
                                else -> stringResource(R.string.feature_status_pending_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (errorKind != null) {
                    Text(
                        text = stringResource(assetDownloadErrorRes(errorKind!!)),
                        color = MaterialTheme.colorScheme.error
                    )
                    val detail = errorMessage
                    if (!detail.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (onFallback != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onFallback) {
                            Text(
                                stringResource(R.string.upscaler_release_action),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.feature_upscaler_download_description),
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AssetPackItem(
                        title = stringResource(R.string.feature_upscaler_runtime_module),
                        description = stringResource(R.string.feature_upscaler_runtime_module_desc),
                        isInstalled = featureInstalled
                    )
                    AssetPackItem(
                        title = stringResource(R.string.feature_upscaler_runtime_models),
                        description = stringResource(R.string.feature_upscaler_runtime_models_desc),
                        isInstalled = modelsReady
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = stringResource(
                            R.string.feature_download_size_warning,
                            UpscalerAssetPackSupport.estimatedDownloadSizeMb()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(stringResource(R.string.feature_upscaler_download_required_force))
                }
            }
        },
        confirmButton = {
            if (!isDownloading) {
                Button(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { startDownload() }
                ) {
                    Text(
                        text = stringResource(
                            if (errorKind != null) R.string.action_retry else R.string.feature_download_all
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        dismissButton = {
            if (isDownloading) {
                TextButton(onClick = { cancelDownload() }) {
                    Text(stringResource(R.string.action_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else if (errorKind != null) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                TextButton(onClick = onSkip) {
                    Text(stringResource(R.string.action_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    )
}

private fun assetDownloadErrorRes(kind: AssetDownloadErrors.Kind): Int = when (kind) {
    AssetDownloadErrors.Kind.PLAY_STORE_REQUIRED -> R.string.asset_download_error_play_store_required
    AssetDownloadErrors.Kind.NETWORK -> R.string.asset_download_error_network
    AssetDownloadErrors.Kind.STORAGE -> R.string.asset_download_error_storage
    AssetDownloadErrors.Kind.PLAY_STORE_MISSING -> R.string.asset_download_error_play_store_missing
    AssetDownloadErrors.Kind.NOT_OWNED -> R.string.asset_download_error_not_owned
    AssetDownloadErrors.Kind.UNAVAILABLE -> R.string.asset_download_error_unavailable
    AssetDownloadErrors.Kind.TIMEOUT -> R.string.asset_download_error_timeout
    AssetDownloadErrors.Kind.INTERNAL -> R.string.asset_download_error_internal
    AssetDownloadErrors.Kind.UNKNOWN -> R.string.asset_download_error_unknown
}

@Composable
private fun AssetPackItem(
    title: String,
    description: String,
    isInstalled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isInstalled) Icons.Default.CheckCircle else Icons.Default.Extension,
            contentDescription = null,
            tint = if (isInstalled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isInstalled) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
