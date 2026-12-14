package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.example.llamadroid.R
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.sd.SdBundleDefaultsChoiceStore
import com.example.llamadroid.sd.SdDefaultsChoice
import com.example.llamadroid.sd.sdDefaultsChoices
import com.example.llamadroid.sd.sdPreferredChoice
import com.example.llamadroid.sd.sdResolveDefaults
import com.example.llamadroid.sd.SdComponentFit
import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdImageDefaults
import com.example.llamadroid.sd.SdImg2ImgBlock
import com.example.llamadroid.sd.sdComponentCandidates
import com.example.llamadroid.sd.sdImg2ImgBlock

/** Installed files of [role] for [main], family matches first, never hiding unverified files. */
internal fun imageGenComponentModels(
    main: ModelEntity?,
    pool: List<ModelEntity>,
    role: SdComponentRole
): List<ModelEntity> = sdComponentCandidates(main, pool, role).map { it.model }

/** Path of the first family-matching file of [role]; never auto-picks an unverified file. */
internal fun firstMatchPath(main: ModelEntity?, pool: List<ModelEntity>, role: SdComponentRole): String? =
    sdComponentCandidates(main, pool, role).firstOrNull { it.fit == SdComponentFit.MATCH }?.model?.path

/** Remembered defaults choice for [main]; the chips and the model-switch effect share it. */
internal class ImageGenDefaultsState(
    private val store: SdBundleDefaultsChoiceStore,
    val main: ModelEntity?,
    val installed: List<ModelEntity>
) {
    var pickedId by mutableStateOf(main?.filename?.let(store::get))
    val choices: List<SdDefaultsChoice> get() = sdDefaultsChoices(main, installed)

    val effectiveId: String? get() = choices.takeIf { it.size > 1 }
        ?.let { sdPreferredChoice(it, main?.filename, pickedId)?.id }

    fun resolve(): SdImageDefaults? = sdResolveDefaults(main, installed, pickedId)

    fun pick(id: String) {
        pickedId = id
        main?.filename?.let { store.set(it, id) }
    }
}

@Composable
internal fun rememberImageGenDefaultsState(main: ModelEntity?, installed: List<ModelEntity>): ImageGenDefaultsState {
    val context = LocalContext.current
    val store = remember { SdBundleDefaultsChoiceStore(context) }
    val key = installed.joinToString("|") { it.path }
    return remember(main?.path, key) { ImageGenDefaultsState(store, main, installed) }
}

/**
 * On a real main-model switch calls [onModelSwitch] (reset sticky options) and then [onApply]
 * with the resolved defaults. The path present at first composition (draft restore) is skipped
 * so restored settings survive; picking a model on a fresh screen applies the defaults.
 */
@Composable
internal fun ImageGenBundleDefaultsEffect(
    selectedPath: String?,
    state: ImageGenDefaultsState,
    onModelSwitch: () -> Unit,
    onApply: (SdImageDefaults) -> Unit
) {
    val currentState by rememberUpdatedState(state)
    val currentSwitch by rememberUpdatedState(onModelSwitch)
    val currentOnApply by rememberUpdatedState(onApply)
    var initialSeen by remember { mutableStateOf(false) }
    LaunchedEffect(selectedPath) {
        if (!initialSeen) {
            initialSeen = true
            if (!selectedPath.isNullOrBlank()) return@LaunchedEffect
        }
        currentSwitch()
        val s = currentState
        s.resolve()?.takeIf { s.main?.path == selectedPath }?.let(currentOnApply)
    }
}

/** "Defaults" chips shown only when the selected file belongs to several installed bundles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenDefaultsChips(state: ImageGenDefaultsState, onApply: (SdImageDefaults) -> Unit) {
    val choices = state.choices
    if (choices.size < 2) return
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            stringResource(R.string.imagegen_defaults_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { choice ->
                FilterChip(
                    selected = choice.id == state.effectiveId,
                    onClick = { state.pick(choice.id); onApply(choice.defaults) },
                    label = {
                        Text(
                            stringResource(
                                if (choice.usesLora) choice.bundle.titleRes else R.string.imagegen_defaults_plain
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    }
}

/** Why img2img cannot run with [main] (null = allowed): the block plus its inline hint and launch-error strings. */
internal class ImageGenImg2ImgBlock(val hintRes: Int, val errorRes: Int)

internal fun imageGenImg2ImgBlock(main: ModelEntity?, llmVisionPath: String?): ImageGenImg2ImgBlock? =
    when (sdImg2ImgBlock(main, llmVisionPath.orEmpty())) {
        null -> null
        SdImg2ImgBlock.NOT_SUPPORTED -> ImageGenImg2ImgBlock(
            R.string.media_picker_img2img_not_supported, R.string.sd_dist_error_img2img_not_supported
        )
        SdImg2ImgBlock.NEEDS_VISION_PROJECTOR -> ImageGenImg2ImgBlock(
            R.string.media_picker_img2img_needs_projector, R.string.sd_dist_error_img2img_needs_projector
        )
    }

@Composable
internal fun ImageGenImg2ImgHint(block: ImageGenImg2ImgBlock) {
    Text(
        text = stringResource(block.hintRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 8.dp)
    )
}
