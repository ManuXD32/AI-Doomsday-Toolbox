package com.example.llamadroid.ui.ai

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import java.io.File

/**
 * Image picker contract backed by the Storage Access Framework (ACTION_OPEN_DOCUMENT).
 *
 * `GetContent` with an image MIME type is routed to the system Photo Picker on Android 13+, which only lists
 * MediaStore gallery items and cannot browse Downloads/other folders; the picker then closes with a
 * null result and the screen looks unchanged. DocumentsUI offers Recent, Images and Downloads.
 */
internal class PickImageDocumentContract : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: Context, input: String): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = input
        }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null
}

/** Unique cache file per pick so the preview (keyed on path) refreshes when a new image is chosen. */
internal fun freshImageInputFile(context: Context, prefix: String): File {
    context.cacheDir.listFiles { f -> f.name.startsWith("${prefix}_") && f.name.endsWith(".png") }
        ?.forEach { it.delete() }
    return File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.png")
}

/** Copies [uri] into [target]; throws when the stream is missing or the result is empty/undecodable. */
internal fun copyAndValidateImage(context: Context, uri: Uri, target: File) {
    val input = context.contentResolver.openInputStream(uri) ?: error("Unable to open selected image")
    input.use { source -> target.outputStream().use { out -> source.copyTo(out) } }
    require(target.isFile && target.length() > 0L) { "Selected image is empty" }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(target.absolutePath, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Selected file is not a readable image" }
}

/** User-facing text for a failed image pick: unreadable/invalid inputs get one clear message. */
internal fun imageInputFailureMessage(resources: android.content.res.Resources, failure: Throwable): String =
    if (failure is IllegalArgumentException || failure is IllegalStateException) {
        resources.getString(com.example.llamadroid.R.string.imagegen_input_image_unreadable)
    } else {
        failure.message ?: resources.getString(com.example.llamadroid.R.string.error_generic)
    }
