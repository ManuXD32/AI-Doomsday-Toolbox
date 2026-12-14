package com.example.llamadroid.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R

/**
 * PhotoMaker v2 identity inputs: the ID photos folder and the precomputed InsightFace `.npy` embedding.
 * Reuses [VideoInputPicker], which copies the chosen file or folder into app storage so the native
 * process can read it and restored drafts keep working. Hosts add it next to the PhotoMaker model picker
 * and persist the paths in `SDConfig.photoMakerIdImagesDir` / `photoMakerIdEmbeddingPath`.
 */
@Composable
fun SdPhotoMakerIdInputs(
    embeddingPath: String?,
    idImagesDir: String?,
    onEmbeddingPathChange: (String?) -> Unit,
    onIdImagesDirChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.sd_photomaker_section_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.sd_photomaker_embedding_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        VideoInputPicker(
            label = stringResource(R.string.sd_photomaker_embedding_label),
            paths = listOfNotNull(embeddingPath?.takeIf { it.isNotBlank() }),
            mimeTypes = arrayOf("*/*"),
            multiple = false,
            enabled = enabled,
            onPathsChange = { onEmbeddingPathChange(it.firstOrNull()) }
        )
        VideoInputPicker(
            label = stringResource(R.string.sd_photomaker_images_label),
            paths = listOfNotNull(idImagesDir?.takeIf { it.isNotBlank() }),
            mimeTypes = arrayOf("image/*"),
            multiple = false,
            directorySelection = true,
            enabled = enabled,
            onPathsChange = { onIdImagesDirChange(it.firstOrNull()) }
        )
    }
}
