package com.example.llamadroid.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.graphics.scale
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.llamadroid.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The one shared video thumbnail + player used by every list of generated videos that has no
 * richer detail screen (Video Interpolation gallery, completed-run cards, Video Upscaler result).
 * Thumbnails are decoded off the main thread, bounded to [THUMB_MAX_EDGE] px and cached in an
 * in-memory LRU (about 12 MB). Playback opens a dialog with a [VideoView] and an "Open with"
 * fallback that hands the file to another app through the app FileProvider.
 */
private const val THUMB_MAX_EDGE = 480
private val thumbnailCache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

/** Decodes (or returns the cached) bounded frame of [file]; null when the file is missing or undecodable. */
suspend fun loadVideoThumbnail(file: File): Bitmap? = withContext(Dispatchers.IO) {
    if (!file.isFile) return@withContext null
    val key = "${file.absolutePath}:${file.lastModified()}:${file.length()}"
    thumbnailCache.get(key)?.let { return@withContext it }
    val bitmap = runCatching {
        if (file.extension.equals("webp", ignoreCase = true)) {
            decodeBounded(file)
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                // Frame 0 is often black (fades, generated clips): use ~1/3 of the clip, at most 1 s in.
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val timeUs = minOf(1_000_000L, durationMs * 1000L / 3L)
                val frame = if (android.os.Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(
                        timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMB_MAX_EDGE, THUMB_MAX_EDGE
                    )
                } else {
                    retriever.getFrameAtTime(timeUs)?.let { scaleDown(it) }
                }
                frame
            } finally {
                runCatching { retriever.release() }
            }
        }
    }.getOrNull()
    if (bitmap != null) thumbnailCache.put(key, bitmap)
    bitmap
}

private fun scaleDown(source: Bitmap): Bitmap {
    val longest = maxOf(source.width, source.height)
    if (longest <= THUMB_MAX_EDGE) return source
    val ratio = THUMB_MAX_EDGE.toFloat() / longest
    return source.scale((source.width * ratio).toInt().coerceAtLeast(1), (source.height * ratio).toInt().coerceAtLeast(1))
}

private fun decodeBounded(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
    val sample = generateSequence(1) { it * 2 }.first { longest / it <= THUMB_MAX_EDGE }
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Thumbnail box with a play badge. [onClick] null makes it non-interactive. */
@Composable
fun VideoThumbnail(file: File, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    var loaded by remember(file.absolutePath) { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(null, file.absolutePath, file.lastModified()) {
        value = loadVideoThumbnail(file)
        loaded = true
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        when {
            bitmap == null && !loaded -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            bitmap == null -> Icon(
                Icons.Default.Movie, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp)
            )
        }
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = stringResource(R.string.video_output_play_description),
                tint = MaterialTheme.colorScheme.surface,
                modifier = Modifier.padding(8.dp).size(28.dp)
            )
        }
    }
}

/** Thumbnail that opens [VideoPlayerDialog] when tapped. */
@Composable
fun VideoOutputPreview(file: File, modifier: Modifier = Modifier) {
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    VideoThumbnail(file, modifier, onClick = { playing = true })
    if (playing) VideoPlayerDialog(file) { playing = false }
}

/** In-app player dialog (scrollable on small phones) with an "Open with" fallback. */
@Composable
fun VideoPlayerDialog(file: File, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var failed by remember(file.absolutePath) { mutableStateOf(!file.isFile) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 560.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (failed) {
                    Text(
                        stringResource(R.string.video_output_play_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 360.dp),
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setOnErrorListener { _, _, _ -> failed = true; true }
                                setVideoURI(Uri.fromFile(file))
                                setOnPreparedListener { it.isLooping = true; start() }
                            }
                        },
                        onRelease = { it.stopPlayback() }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { openVideoWithChooser(context, file) },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.media_gallery_open_with), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close), maxLines = 1) }
                }
            }
        }
    }
}

/** Inline looping player (no dialog) that swaps its source when [file] changes. Size it through [modifier]. */
@Composable
fun VideoInlinePlayer(file: File, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            VideoView(ctx).apply {
                tag = file.absolutePath
                setVideoURI(Uri.fromFile(file))
                setOnPreparedListener { it.isLooping = true; start() }
            }
        },
        onRelease = { it.stopPlayback() },
        update = { view ->
            if (view.tag != file.absolutePath) {
                view.tag = file.absolutePath
                view.setVideoURI(Uri.fromFile(file))
            }
        }
    )
}

/** Hands [file] to another app via the app FileProvider; failures surface as a toast. */
fun openVideoWithChooser(context: Context, file: File) {
    runCatching {
        check(file.isFile) { context.getString(R.string.video_output_play_failed) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = if (file.extension.equals("webm", true)) "video/webm" else "video/mp4"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.media_gallery_open_with)))
    }.onFailure {
        Toast.makeText(context, context.getString(R.string.media_gallery_open_failed, it.message.orEmpty()), Toast.LENGTH_SHORT).show()
    }
}
