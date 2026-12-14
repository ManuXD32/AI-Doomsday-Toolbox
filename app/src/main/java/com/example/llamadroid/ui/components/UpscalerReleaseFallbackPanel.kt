package com.example.llamadroid.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.service.DownloadableMediaAsset
import com.example.llamadroid.service.MediaAssetDownloader
import com.example.llamadroid.service.MediaModelDownloadPhase
import com.example.llamadroid.service.MediaModelManager
import com.example.llamadroid.service.MediaModelRegistry
import com.example.llamadroid.service.UpscalerModels
import com.example.llamadroid.util.FormatUtils
import com.example.llamadroid.util.UpscalerReleaseModels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Downloads video-upscaler model folders from the GitHub release through the canonical
 * media model manager. Place it inside an already scrollable parent.
 *
 * @param selectedFolder when set, only that model folder is offered (with its size); otherwise
 * every available folder is listed. Pack-only folders show "Needs the Play Store version".
 * @param onInstalled called after a folder finished installing.
 */
@Composable
fun UpscalerReleaseFallbackPanel(
    selectedFolder: String?,
    onInstalled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloader = remember { MediaAssetDownloader(context) }
    var version by remember { mutableIntStateOf(0) }
    var activeId by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var verifying by remember { mutableStateOf(false) }
    var errorId by remember { mutableStateOf<String?>(null) }
    var errorStatus by remember { mutableStateOf<Int?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun start(asset: DownloadableMediaAsset) {
        job?.cancel()
        errorId = null
        errorStatus = null
        progress = 0f
        verifying = false
        activeId = asset.id
        job = scope.launch {
            try {
                downloader.download(asset).collect { p ->
                    progress = p.progress
                    verifying = p.phase == MediaModelDownloadPhase.VALIDATING
                    if (p.phase == MediaModelDownloadPhase.COMPLETED) {
                        version++
                        onInstalled()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorId = asset.id
                errorStatus = UpscalerReleaseModels.httpStatusOf(e.message)
            } finally {
                activeId = null
                job = null
            }
        }
    }

    fun cancel(asset: DownloadableMediaAsset) {
        downloader.cancel(asset)
        job?.cancel()
        job = null
        activeId = null
        MediaModelManager.cleanupIncomplete(context, asset)
    }

    val assets = MediaModelRegistry.upscalerModels
    val shown = if (selectedFolder == null) assets else assets.filter { it.id == selectedFolder }
    val others = if (selectedFolder == null) emptyList() else assets.filter { it.id != selectedFolder }

    Card(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.upscaler_release_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.upscaler_release_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (selectedFolder != null && UpscalerReleaseModels.isPackOnly(selectedFolder)) {
                Text(
                    stringResource(R.string.upscaler_release_pack_only),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            shown.forEach { asset ->
                ReleaseRow(asset, version, activeId, progress, verifying, errorId, errorStatus, ::start, ::cancel)
            }
            if (others.isNotEmpty()) {
                Text(
                    stringResource(R.string.upscaler_release_other_models),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp)
                )
                others.forEach { asset ->
                    ReleaseRow(asset, version, activeId, progress, verifying, errorId, errorStatus, ::start, ::cancel)
                }
            }
            if (selectedFolder == null) {
                UpscalerModels.models.filter { UpscalerReleaseModels.isPackOnly(it.name) }.forEach { model ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            model.displayName,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(R.string.upscaler_release_pack_only),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseRow(
    asset: DownloadableMediaAsset,
    version: Int,
    activeId: String?,
    progress: Float,
    verifying: Boolean,
    errorId: String?,
    errorStatus: Int?,
    onStart: (DownloadableMediaAsset) -> Unit,
    onCancel: (DownloadableMediaAsset) -> Unit
) {
    val context = LocalContext.current
    val installed = remember(asset, version, activeId) {
        UpscalerReleaseModels.isFallbackInstalled(context, asset.id)
    }
    val active = activeId == asset.id
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                asset.displayName,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            when {
                active -> TextButton(onClick = { onCancel(asset) }) {
                    Text(stringResource(R.string.upscaler_release_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                installed -> Text(
                    stringResource(R.string.upscaler_release_installed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
                else -> Button(
                    enabled = activeId == null,
                    onClick = { onStart(asset) }
                ) {
                    Text(
                        stringResource(R.string.upscaler_release_download, FormatUtils.Technical.formatBytes(asset.estimatedBytes)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (errorId == asset.id && !active) {
            Text(
                errorStatus?.let { stringResource(R.string.upscaler_release_failed_http, it) }
                    ?: stringResource(R.string.upscaler_release_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (active) {
            Text(
                if (verifying) stringResource(R.string.upscaler_release_verifying, asset.displayName)
                else stringResource(R.string.upscaler_release_progress, asset.displayName, (progress * 100).toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}
