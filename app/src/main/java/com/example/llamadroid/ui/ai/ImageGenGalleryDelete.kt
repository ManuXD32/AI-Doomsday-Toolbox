package com.example.llamadroid.ui.ai

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.llamadroid.R
import com.example.llamadroid.service.SdGeneratedImageMetadata
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog
import java.io.File

/** Deletes a generated image and its `.json` metadata sidecar. Returns true when the image itself is gone. */
internal fun deleteGeneratedImageWithSidecar(imageFile: File): Boolean {
    val deleted = imageFile.delete() || !imageFile.exists()
    if (deleted) {
        runCatching {
            val sidecar = SdGeneratedImageMetadata.metadataFileForImage(imageFile)
            if (sidecar.exists()) sidecar.delete()
        }
    }
    return deleted
}

/** Confirmation shown before the gallery Delete action removes an image. */
@Composable
internal fun ImageGenDeleteConfirmDialog(
    file: File,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.imagegen_delete_dialog_title)) },
        text = {
            Text(
                stringResource(R.string.imagegen_delete_dialog_text, file.name),
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
