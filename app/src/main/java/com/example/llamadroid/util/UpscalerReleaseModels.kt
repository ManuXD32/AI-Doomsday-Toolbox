package com.example.llamadroid.util

import android.content.Context
import com.example.llamadroid.service.UpscalerModelCapability
import java.io.File

/**
 * GitHub-release fallback for the video upscaler models, used when the Play asset pack
 * is unavailable (sideloaded install) or failed. Install state lives in the canonical
 * `MediaModelManager` (`MediaModelRegistry.upscalerModels`); this object adds lookup and
 * the models-root resolver the upscaler uses.
 */
object UpscalerReleaseModels {
    const val INSTALL_PARENT = "media_models/upscaler"
    private const val RELEASE_BASE = "https://github.com/ManuXD32/AI-Doomsday-Toolbox/releases/download"

    fun entryFor(folder: String): UpscalerReleaseEntry? =
        UpscalerReleaseTable.entries.firstOrNull { it.folder == folder }

    /** Folders that exist only inside the Play pack (unclear license, not on the release). */
    fun isPackOnly(folder: String): Boolean = entryFor(folder) == null

    fun downloadUrl(entry: UpscalerReleaseEntry): String =
        "$RELEASE_BASE/${UpscalerReleaseTable.TAG}/${entry.asset}"

    /** HTTP status embedded in a downloader failure ("... (404)"), or null when none. */
    fun httpStatusOf(message: String?): Int? =
        message?.let { Regex("""\((\d{3})\)\s*$""").find(it.trim())?.groupValues?.get(1)?.toIntOrNull() }

    fun fallbackRoot(context: Context): File = File(context.filesDir, INSTALL_PARENT)

    fun isFallbackInstalled(context: Context, folder: String): Boolean =
        hasModelFiles(File(fallbackRoot(context), folder))

    fun anyFallbackInstalled(context: Context): Boolean =
        UpscalerReleaseTable.entries.any { isFallbackInstalled(context, it.folder) }

    /**
     * Models root to use for [model]: the Play pack location (`upscaler_models`) takes
     * precedence; the app-private fallback root is used only when the pack copy is absent.
     */
    fun resolveModelsRoot(context: Context, model: UpscalerModelCapability): File =
        pickRoot(UpscalerAssetPackSupport.getModelsDir(context), fallbackRoot(context), model.name)

    internal fun pickRoot(packRoot: File, fallbackRoot: File, folder: String): File = when {
        hasModelFiles(File(packRoot, folder)) -> packRoot
        hasModelFiles(File(fallbackRoot, folder)) -> fallbackRoot
        else -> packRoot
    }

    private fun hasModelFiles(dir: File): Boolean =
        dir.isDirectory && (dir.listFiles()?.any { it.isFile && it.name.endsWith(".param") } == true)
}
