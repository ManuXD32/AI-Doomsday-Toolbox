package com.example.llamadroid.ui.ai

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.VideoOutputPreview
import com.example.llamadroid.ui.components.VideoThumbnail
import com.example.llamadroid.util.FormatUtils
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared progress/result cards for the Video Interpolation and Video Upscaler screens (M13/M14). */

/** Thumbnail of the picked input video (non-interactive). */
@Composable
fun VideoInputThumbnail(path: String?, modifier: Modifier = Modifier) {
    val file = path?.let { File(it) }?.takeIf { it.isFile } ?: return
    VideoThumbnail(file, modifier.fillMaxWidth().height(160.dp))
}

/**
 * Tracks the wall-clock time of a job. Returns elapsed millis once [running] turned true and then
 * false (kept until the next run); null if the screen never saw the job run.
 */
@Composable
fun rememberJobElapsedMs(running: Boolean): Long? {
    var start by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(running) {
        if (running) {
            start = System.currentTimeMillis()
            elapsed = -1L
        } else if (start > 0L) {
            elapsed = System.currentTimeMillis() - start
            start = 0L
        }
    }
    return elapsed.takeIf { it >= 0L }
}

@Composable
fun VideoJobProgressCard(
    stage: String,
    framesDone: Int?,
    framesTotal: Int?,
    progress: Float,
    eta: String?,
    modifier: Modifier = Modifier
) {
    val percent = (progress * 100).toInt().coerceIn(0, 100)
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.video_job_progress_title), style = MaterialTheme.typography.titleMedium)
            Text(stage, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            if (framesDone != null && framesTotal != null && framesTotal > 0) {
                Text(stringResource(R.string.video_job_frames_done, framesDone, framesTotal),
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(
                if (eta.isNullOrBlank()) stringResource(R.string.video_job_percent_only, percent)
                else stringResource(R.string.video_job_percent_eta, percent, eta),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class VideoFileMeta(val resolution: String?, val fps: String?)

private fun readVideoMeta(file: File): VideoFileMeta {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(file.absolutePath)
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val fps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
            ?: run {
                val frames = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toFloatOrNull()
                } else null
                val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull()
                if (frames != null && ms != null && ms > 0f) frames * 1000f / ms else null
            }
        val res = if (w != null && h != null) (if (rot == 90 || rot == 270) "${h}x$w" else "${w}x$h") else null
        VideoFileMeta(res, fps?.let { String.format(java.util.Locale.US, "%.2f", it).trimEnd('0').trimEnd('.') })
    } catch (_: Exception) {
        VideoFileMeta(null, null)
    } finally {
        runCatching { r.release() }
    }
}

private fun formatJobTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun VideoJobResultCard(
    title: String,
    file: File,
    elapsedMs: Long?,
    backend: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.action_share)
    val meta by produceState(VideoFileMeta(null, null), file.absolutePath, file.lastModified()) {
        value = withContext(Dispatchers.IO) { readVideoMeta(file) }
    }
    fun send(action: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = if (action == Intent.ACTION_SEND) {
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                shareTitle
            )
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, R.string.video_job_open_failed, Toast.LENGTH_SHORT).show()
        }
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            if (file.isFile) VideoOutputPreview(file, Modifier.fillMaxWidth().height(180.dp))
            Text(stringResource(R.string.video_job_result_title), style = MaterialTheme.typography.labelLarge)
            meta.resolution?.let { Text(stringResource(R.string.video_job_meta_resolution, it), style = MaterialTheme.typography.bodySmall) }
            meta.fps?.let { Text(stringResource(R.string.video_job_meta_fps, it), style = MaterialTheme.typography.bodySmall) }
            Text(stringResource(R.string.video_job_meta_size, FormatUtils.Technical.formatBytes(file.length())),
                style = MaterialTheme.typography.bodySmall)
            elapsedMs?.let { Text(stringResource(R.string.video_job_meta_time, formatJobTime(it)), style = MaterialTheme.typography.bodySmall) }
            backend?.takeIf { it.isNotBlank() }?.let {
                Text(stringResource(R.string.video_job_meta_backend, it), style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { send(Intent.ACTION_VIEW) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_open), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = { send(Intent.ACTION_SEND) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_share), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
