package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.util.Downloader
import com.example.llamadroid.util.FormatUtils
import com.example.llamadroid.util.SafeZipExtractor
import com.example.llamadroid.util.UpscalerReleaseEntry
import com.example.llamadroid.util.UpscalerReleaseModels
import com.example.llamadroid.util.UpscalerReleaseTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class DownloadableMediaAsset(
    val id: String,
    val displayName: String,
    val version: String,
    val type: MediaAssetType,
    val backend: String,
    val installDirectory: String,
    val files: List<DownloadableMediaFile>,
    val estimatedBytes: Long,
    val licenseName: String?,
    val licenseUrl: String?,
    /** When set, [files] are the expected contents of this zip (SHA-256 checked, then safely extracted). */
    val archive: DownloadableMediaArchive? = null
)

/** A single zip that unpacks to `<installDirectory>` (entries are `<last path segment>/<file>`). */
data class DownloadableMediaArchive(
    val url: String,
    val sizeBytes: Long,
    val sha256: String
)

data class DownloadableMediaFile(
    val relativePath: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String? = null
)

enum class MediaAssetType {
    RIFE_INTERPOLATION,
    UPSCALER_NCNN
}

sealed interface MediaModelValidationResult {
    data class Installed(val modelDir: File, val sizeBytes: Long) : MediaModelValidationResult
    data class Missing(val missingPaths: List<String>) : MediaModelValidationResult
    data class Incomplete(val partialPaths: List<String>) : MediaModelValidationResult
    data class ChecksumMismatch(val relativePath: String) : MediaModelValidationResult
}

data class MediaModelDownloadProgress(
    val asset: DownloadableMediaAsset,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val currentFile: String,
    val progress: Float,
    val speedBytesPerSecond: Long,
    val phase: MediaModelDownloadPhase
) {
    val downloadedFormatted: String get() = FormatUtils.Technical.formatBytes(downloadedBytes)
    val totalFormatted: String get() = FormatUtils.Technical.formatBytes(totalBytes)
    val speedFormatted: String get() = "${FormatUtils.Technical.formatBytes(speedBytesPerSecond)}/s"
}

enum class MediaModelDownloadPhase {
    DOWNLOADING,
    VALIDATING,
    COMPLETED
}

object MediaModelRegistry {
    // This release contains the three small model directories exposed in the UI.
    // A release tag is intentionally used instead of a hand-copied commit SHA so
    // download links stay stable and cannot fail because of a malformed revision.
    private const val RIFE_RELEASE = "20221029"
    private const val RIFE_RAW_BASE =
        "https://raw.githubusercontent.com/nihui/rife-ncnn-vulkan/$RIFE_RELEASE/models"

    val rifeModels: List<DownloadableMediaAsset> = listOf(
        rifeAsset(
            id = "rife-v4.6",
            displayName = "RIFE v4.6",
            version = "4.6",
            estimatedBytes = 15L * 1024L * 1024L
        ),
        rifeAsset(
            id = "rife-v4",
            displayName = "RIFE v4",
            version = "4.0",
            estimatedBytes = 15L * 1024L * 1024L
        ),
        rifeAsset(
            id = "rife-anime",
            displayName = "RIFE Anime",
            version = "1.8",
            estimatedBytes = 15L * 1024L * 1024L
        )
    )

    val defaultRifeModel: DownloadableMediaAsset = rifeModels.first()

    /** Video-upscaler model folders published on the GitHub release (fallback to the Play pack). */
    val upscalerModels: List<DownloadableMediaAsset> =
        UpscalerReleaseTable.entries.map(::upscalerAsset)

    fun upscalerByFolder(folder: String): DownloadableMediaAsset? =
        upscalerModels.firstOrNull { it.id == folder }

    private fun upscalerAsset(entry: UpscalerReleaseEntry): DownloadableMediaAsset {
        val cugan = entry.license == "cugan"
        return DownloadableMediaAsset(
            id = entry.folder,
            displayName = entry.folder.removePrefix("models-"),
            version = UpscalerReleaseTable.TAG,
            type = MediaAssetType.UPSCALER_NCNN,
            backend = "ncnn",
            installDirectory = "${UpscalerReleaseModels.INSTALL_PARENT}/${entry.folder}",
            estimatedBytes = entry.sizeBytes,
            licenseName = if (cugan) "MIT" else "BSD-3-Clause",
            licenseUrl = if (cugan) {
                "https://github.com/nihui/realcugan-ncnn-vulkan/blob/master/LICENSE"
            } else {
                "https://github.com/xinntao/Real-ESRGAN/blob/master/LICENSE"
            },
            files = entry.files.map { (name, size) ->
                DownloadableMediaFile(relativePath = name, url = "", sizeBytes = size)
            },
            archive = DownloadableMediaArchive(
                url = UpscalerReleaseModels.downloadUrl(entry),
                sizeBytes = entry.sizeBytes,
                sha256 = entry.sha256
            )
        )
    }

    fun rifeById(id: String): DownloadableMediaAsset? = rifeModels.firstOrNull { it.id == id }

    private fun rifeAsset(
        id: String,
        displayName: String,
        version: String,
        estimatedBytes: Long
    ): DownloadableMediaAsset = DownloadableMediaAsset(
        id = id,
        displayName = displayName,
        version = version,
        type = MediaAssetType.RIFE_INTERPOLATION,
        backend = "ncnn",
        installDirectory = "media_models/rife/$id",
        estimatedBytes = estimatedBytes,
        licenseName = "MIT",
        licenseUrl = "https://github.com/nihui/rife-ncnn-vulkan/blob/master/LICENSE",
        files = listOf(
            DownloadableMediaFile(
                relativePath = "flownet.param",
                url = "$RIFE_RAW_BASE/$id/flownet.param",
                sizeBytes = 128L * 1024L
            ),
            DownloadableMediaFile(
                relativePath = "flownet.bin",
                url = "$RIFE_RAW_BASE/$id/flownet.bin",
                sizeBytes = estimatedBytes - (128L * 1024L)
            )
        )
    )
}

object MediaModelManager {
    fun modelDir(context: Context, asset: DownloadableMediaAsset): File =
        File(context.filesDir, asset.installDirectory)

    fun validate(context: Context, asset: DownloadableMediaAsset): MediaModelValidationResult {
        return validateDirectory(modelDir(context, asset), asset)
    }

    fun validateDirectory(dir: File, asset: DownloadableMediaAsset): MediaModelValidationResult {
        val partials = asset.files
            .map { File(dir, "${it.relativePath}.part") }
            .filter { it.exists() }
            .map { it.absolutePath }
        if (partials.isNotEmpty()) {
            return MediaModelValidationResult.Incomplete(partials)
        }

        val missing = asset.files
            .map { File(dir, it.relativePath) to it.relativePath }
            .filterNot { (file, _) -> file.isFile && file.length() > 0L }
            .map { (_, relativePath) -> relativePath }
        if (missing.isNotEmpty()) {
            return MediaModelValidationResult.Missing(missing)
        }

        if (asset.archive != null) {
            asset.files.forEach { entry ->
                if (File(dir, entry.relativePath).length() != entry.sizeBytes) {
                    return MediaModelValidationResult.ChecksumMismatch(entry.relativePath)
                }
            }
        }

        asset.files.forEach { entry ->
            val expected = entry.sha256 ?: return@forEach
            val actual = sha256(File(dir, entry.relativePath))
            if (!actual.equals(expected, ignoreCase = true)) {
                return MediaModelValidationResult.ChecksumMismatch(entry.relativePath)
            }
        }

        return MediaModelValidationResult.Installed(dir, diskUsageBytes(dir))
    }

    fun isInstalled(context: Context, asset: DownloadableMediaAsset): Boolean =
        validate(context, asset) is MediaModelValidationResult.Installed

    fun installedSizeBytes(context: Context, asset: DownloadableMediaAsset): Long =
        (validate(context, asset) as? MediaModelValidationResult.Installed)?.sizeBytes ?: 0L

    fun delete(context: Context, asset: DownloadableMediaAsset): Boolean {
        val dir = modelDir(context, asset)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    fun cleanupIncomplete(context: Context, asset: DownloadableMediaAsset) {
        val dir = modelDir(context, asset)
        asset.files.forEach { entry ->
            File(dir, "${entry.relativePath}.part").delete()
        }
        asset.archive?.let {
            val zip = archiveFile(context, asset)
            zip.delete()
            File(zip.parentFile, "${zip.name}.part").delete()
        }
    }

    /** Staging zip next to (not inside) the install dir so a failed run never leaves a half-installed folder. */
    fun archiveFile(context: Context, asset: DownloadableMediaAsset): File {
        val dir = modelDir(context, asset)
        return File(dir.parentFile, "${dir.name}.zip")
    }

    private fun diskUsageBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

class MediaAssetDownloader(private val context: Context) {
    fun download(asset: DownloadableMediaAsset): Flow<MediaModelDownloadProgress> =
        if (asset.archive != null) downloadArchive(asset, asset.archive) else downloadFiles(asset)

    private fun downloadArchive(
        asset: DownloadableMediaAsset,
        archive: DownloadableMediaArchive
    ): Flow<MediaModelDownloadProgress> = flow {
        val totalBytes = archive.sizeBytes.coerceAtLeast(1L)
        val dir = MediaModelManager.modelDir(context, asset)
        val zip = MediaModelManager.archiveFile(context, asset)
        zip.parentFile?.mkdirs()
        val startedAt = System.currentTimeMillis()
        fun progress(downloaded: Long, fraction: Float, phase: MediaModelDownloadPhase) =
            MediaModelDownloadProgress(
                asset = asset,
                downloadedBytes = downloaded.coerceIn(0L, totalBytes),
                totalBytes = totalBytes,
                currentFile = archive.url.substringAfterLast('/'),
                progress = fraction.coerceIn(0f, 1f),
                speedBytesPerSecond = downloaded / ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(1L),
                phase = phase
            )
        try {
            Downloader.download(
                url = archive.url,
                destFile = zip,
                context = context,
                downloadId = "${asset.id}:archive"
            ).collect { fileProgress ->
                coroutineContext.ensureActive()
                val downloaded = if (fileProgress >= 0f) (totalBytes * fileProgress).toLong() else zip.length()
                emit(progress(downloaded, downloaded.toFloat() / totalBytes * 0.9f, MediaModelDownloadPhase.DOWNLOADING))
            }
            coroutineContext.ensureActive()
            emit(progress(totalBytes, 0.92f, MediaModelDownloadPhase.VALIDATING))
            if (!zip.isFile || zip.length() != archive.sizeBytes) {
                throw IllegalStateException("Incomplete download")
            }
            if (!MediaModelManager.sha256(zip).equals(archive.sha256, ignoreCase = true)) {
                throw IllegalStateException("Checksum mismatch: ${zip.name}")
            }
            SafeZipExtractor.extractFolder(
                zip = zip,
                destRoot = dir.parentFile ?: throw IllegalStateException("Invalid install directory"),
                folder = dir.name,
                expectedFiles = asset.files.associate { it.relativePath to it.sizeBytes }
            )
        } catch (t: Throwable) {
            MediaModelManager.cleanupIncomplete(context, asset)
            throw t
        }
        zip.delete()
        when (val validation = MediaModelManager.validate(context, asset)) {
            is MediaModelValidationResult.Installed -> emit(progress(totalBytes, 1f, MediaModelDownloadPhase.COMPLETED))
            is MediaModelValidationResult.ChecksumMismatch ->
                throw IllegalStateException("Checksum mismatch: ${validation.relativePath}")
            is MediaModelValidationResult.Incomplete -> throw IllegalStateException("Incomplete download")
            is MediaModelValidationResult.Missing ->
                throw IllegalStateException("Missing model files: ${validation.missingPaths.joinToString()}")
        }
    }.flowOn(Dispatchers.IO)

    private fun downloadFiles(asset: DownloadableMediaAsset): Flow<MediaModelDownloadProgress> = flow {
        val totalBytes = asset.files.sumOf { it.sizeBytes }.coerceAtLeast(asset.estimatedBytes)
        val dir = MediaModelManager.modelDir(context, asset).apply { mkdirs() }
        val startedAt = System.currentTimeMillis()
        var completedBytes = 0L

        asset.files.forEach { fileEntry ->
            coroutineContext.ensureActive()
            val outputFile = File(dir, fileEntry.relativePath)
            outputFile.parentFile?.mkdirs()
            val downloadId = "${asset.id}:${fileEntry.relativePath}"
            Downloader.download(
                url = fileEntry.url,
                destFile = outputFile,
                context = context,
                downloadId = downloadId
            ).collect { fileProgress ->
                coroutineContext.ensureActive()
                val fileDownloaded = when {
                    fileProgress >= 0f -> (fileEntry.sizeBytes * fileProgress).toLong()
                    outputFile.exists() -> outputFile.length()
                    else -> File(outputFile.parentFile, "${outputFile.name}.part").length()
                }.coerceIn(0L, fileEntry.sizeBytes)
                val downloaded = (completedBytes + fileDownloaded).coerceAtMost(totalBytes)
                val elapsedSeconds = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(1L)
                emit(
                    MediaModelDownloadProgress(
                        asset = asset,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes,
                        currentFile = fileEntry.relativePath,
                        progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f),
                        speedBytesPerSecond = downloaded / elapsedSeconds,
                        phase = MediaModelDownloadPhase.DOWNLOADING
                    )
                )
            }
            completedBytes += outputFile.length().coerceAtLeast(fileEntry.sizeBytes)
        }

        emit(
            MediaModelDownloadProgress(
                asset = asset,
                downloadedBytes = totalBytes,
                totalBytes = totalBytes,
                currentFile = "",
                progress = 0.98f,
                speedBytesPerSecond = 0L,
                phase = MediaModelDownloadPhase.VALIDATING
            )
        )

        when (val validation = MediaModelManager.validate(context, asset)) {
            is MediaModelValidationResult.Installed -> emit(
                MediaModelDownloadProgress(
                    asset = asset,
                    downloadedBytes = validation.sizeBytes.coerceAtMost(totalBytes),
                    totalBytes = totalBytes,
                    currentFile = "",
                    progress = 1f,
                    speedBytesPerSecond = 0L,
                    phase = MediaModelDownloadPhase.COMPLETED
                )
            )
            is MediaModelValidationResult.ChecksumMismatch -> {
                throw IllegalStateException("Checksum mismatch: ${validation.relativePath}")
            }
            is MediaModelValidationResult.Incomplete -> {
                throw IllegalStateException("Incomplete download")
            }
            is MediaModelValidationResult.Missing -> {
                throw IllegalStateException("Missing model files: ${validation.missingPaths.joinToString()}")
            }
        }
    }.flowOn(Dispatchers.IO)

    fun cancel(asset: DownloadableMediaAsset) {
        asset.files.forEach { file ->
            Downloader.cancelDownload("${asset.id}:${file.relativePath}")
        }
        if (asset.archive != null) Downloader.cancelDownload("${asset.id}:archive")
    }
}
