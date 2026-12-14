package com.example.llamadroid.ui.ai

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.llamadroid.sd.SdCacheArchitecture
import com.example.llamadroid.sd.SdImageInputMode
import com.example.llamadroid.service.*
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.*


@Composable
internal fun buildImageGenerationHelpSections(
    selectedMode: Int,
    cacheArchitecture: SdCacheArchitecture?,
    imageInputMode: SdImageInputMode?,
    hasComponents: Boolean
): List<GenerationOptionHelpSection> {
    val currentModeTitle = when (selectedMode) {
        1 -> stringResource(R.string.imagegen_mode_img2img)
        2 -> stringResource(R.string.imagegen_mode_upscale)
        else -> stringResource(R.string.imagegen_mode_txt2img)
    }
    val currentModeBody = when (selectedMode) {
        1 -> stringResource(R.string.imagegen_help_img2img_body)
        2 -> stringResource(R.string.imagegen_help_upscale_body)
        else -> stringResource(R.string.imagegen_help_txt2img_body)
    }

    val sections = mutableListOf(
        GenerationOptionHelpSection(
            title = currentModeTitle,
            body = currentModeBody
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.imagegen_help_models_title),
            items = listOf(
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_help_model_item),
                    stringResource(R.string.imagegen_help_model_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_vae_optional),
                    stringResource(R.string.imagegen_help_vae_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_quantization_title),
                    stringResource(R.string.imagegen_help_quant_desc)
                )
            ) + if (hasComponents) {
                listOf(
                    GenerationOptionHelpItem(
                        stringResource(R.string.imagegen_components_title),
                        stringResource(R.string.imagegen_help_family_components_desc)
                    )
                )
            } else {
                emptyList()
            }
        )
    )

    sections += GenerationOptionHelpSection(
        title = stringResource(R.string.imagegen_help_families_title),
        items = listOf(
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_checkpoints_label),
                stringResource(R.string.imagegen_help_family_checkpoints_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_sd3_label),
                stringResource(R.string.imagegen_help_family_sd3_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_flux1_label),
                stringResource(R.string.imagegen_help_family_flux1_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_flux_kontext_label),
                stringResource(R.string.imagegen_help_family_flux_kontext_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_flux2_label),
                stringResource(R.string.imagegen_help_family_flux2_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_chroma_label),
                stringResource(R.string.imagegen_help_family_chroma_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_qwen_label),
                stringResource(R.string.imagegen_help_family_qwen_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_qwen_edit_label),
                stringResource(R.string.imagegen_help_family_qwen_edit_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_z_image_label),
                stringResource(R.string.imagegen_help_family_z_image_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_ovis_label),
                stringResource(R.string.imagegen_help_family_ovis_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_anima_label),
                stringResource(R.string.imagegen_help_family_anima_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_tae_label),
                stringResource(R.string.imagegen_help_family_tae_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_photomaker_label),
                stringResource(R.string.imagegen_help_family_photomaker_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_family_esrgan_label),
                stringResource(R.string.imagegen_help_family_esrgan_desc)
            )
        )
    )

    if (selectedMode != 2) {
        sections += GenerationOptionHelpSection(
            title = stringResource(R.string.imagegen_help_prompting_title),
            items = listOf(
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_prompt_label),
                    stringResource(R.string.imagegen_help_prompt_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_negative_prompt_label),
                    stringResource(R.string.imagegen_help_negative_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_width_label) + " / " + stringResource(R.string.imagegen_height_label),
                    stringResource(R.string.imagegen_help_size_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_steps_label) + " / " + stringResource(R.string.imagegen_cfg_label),
                    stringResource(R.string.imagegen_help_steps_cfg_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_sampler_label),
                    stringResource(R.string.imagegen_help_sampler_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_seed_label),
                    stringResource(R.string.imagegen_help_seed_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_threads_label),
                    stringResource(R.string.imagegen_help_threads_desc)
                )
            )
        )
        sections += GenerationOptionHelpSection(
            title = stringResource(R.string.gen_cache_title),
            items = listOf(
                GenerationOptionHelpItem(
                    stringResource(R.string.gen_cache_mode_label),
                    if (cacheArchitecture == SdCacheArchitecture.DIT) {
                        stringResource(R.string.imagegen_help_cache_dit_desc)
                    } else {
                        stringResource(R.string.imagegen_help_cache_unet_desc)
                    }
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.gen_cache_option_label),
                    stringResource(R.string.imagegen_help_cache_option_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.gen_cache_scm_policy_label) + " / " + stringResource(R.string.gen_cache_scm_mask_label),
                    stringResource(R.string.imagegen_help_cache_scm_desc)
                )
            )
        )
        sections += GenerationOptionHelpSection(
            title = stringResource(R.string.imagegen_help_runtime_title),
            items = listOf(
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_vae_tiling),
                    stringResource(R.string.imagegen_help_vae_tiling_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_flow_shift_label),
                    stringResource(R.string.imagegen_help_flow_shift_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_diffusion_fa_label),
                    stringResource(R.string.imagegen_help_diffusion_fa_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_mmap_label),
                    stringResource(R.string.imagegen_help_mmap_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_vae_conv_direct_label),
                    stringResource(R.string.imagegen_help_vae_conv_direct_desc)
                )
            )
        )
    } else {
        sections += GenerationOptionHelpSection(
            title = stringResource(R.string.gen_cache_title),
            body = stringResource(R.string.imagegen_help_cache_upscale_desc)
        )
    }

    if (selectedMode == 1) {
        sections += GenerationOptionHelpSection(
            title = stringResource(R.string.imagegen_mode_img2img),
            items = listOf(
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_select_image),
                    if (imageInputMode == SdImageInputMode.REFERENCE_IMAGE) {
                        stringResource(R.string.imagegen_help_reference_image_desc)
                    } else {
                        stringResource(R.string.imagegen_help_input_image_desc)
                    }
                ),
                GenerationOptionHelpItem(
                    "ControlNet",
                    stringResource(R.string.imagegen_help_controlnet_desc)
                ),
                GenerationOptionHelpItem(
                    "LoRA",
                    stringResource(R.string.imagegen_help_lora_desc)
                )
            ) + if (imageInputMode == SdImageInputMode.INIT_IMAGE) {
                listOf(
                    GenerationOptionHelpItem(
                        stringResource(R.string.imagegen_strength_label),
                        stringResource(R.string.imagegen_help_strength_desc)
                    )
                )
            } else {
                emptyList()
            }
        )
    }

    if (selectedMode == 2) {
        sections += GenerationOptionHelpSection(
            title = stringResource(R.string.imagegen_mode_upscale),
            items = listOf(
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_select_image),
                    stringResource(R.string.imagegen_help_upscale_input_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_upscale_factor_label),
                    stringResource(R.string.imagegen_help_upscale_factor_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_upscale_repeats),
                    stringResource(R.string.imagegen_help_upscale_repeats_desc)
                ),
                GenerationOptionHelpItem(
                    stringResource(R.string.imagegen_output_res),
                    stringResource(R.string.imagegen_help_output_res_desc)
                )
            )
        )
    }

    sections += GenerationOptionHelpSection(
        title = stringResource(R.string.imagegen_help_settings_title),
        body = stringResource(R.string.imagegen_help_settings_body)
    )

    sections += GenerationOptionHelpSection(
        title = stringResource(R.string.imagegen_help_low_ram_title),
        items = listOf(
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_low_ram_models_label),
                stringResource(R.string.imagegen_help_low_ram_models_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_low_ram_runtime_label),
                stringResource(R.string.imagegen_help_low_ram_runtime_desc)
            ),
            GenerationOptionHelpItem(
                stringResource(R.string.imagegen_help_low_ram_resolution_label),
                stringResource(R.string.imagegen_help_low_ram_resolution_desc)
            )
        )
    )

    return sections
}

internal fun copyUriToFile(context: Context, uri: Uri, targetFile: File) {
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(targetFile).use { output ->
            input.copyTo(output)
        }
    }
}

internal fun readImageResolution(context: Context, uri: Uri): Pair<Int, Int>? {
    val options = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, options)
    }
    return if (options.outWidth > 0 && options.outHeight > 0) {
        options.outWidth to options.outHeight
    } else {
        null
    }
}

internal fun decodePreviewImage(path: String?, maxDimension: Int = 256): ImageBitmap? {
    if (path.isNullOrBlank()) return null

    return runCatching {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        BitmapFactory.decodeFile(path, options)?.asImageBitmap()
    }.getOrNull()
}

@Composable
internal fun rememberPreviewImageBitmap(
    path: String?,
    maxDimension: Int = 256
): State<ImageBitmap?> = produceState<ImageBitmap?>(initialValue = null, key1 = path, key2 = maxDimension) {
    value = loadPreviewImageBitmap(path, maxDimension)
}

internal suspend fun loadPreviewImageBitmap(
    path: String?,
    maxDimension: Int = 256
): ImageBitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    decodePreviewImage(path, maxDimension)
}

internal fun readImageFileResolution(path: String?): Pair<Int, Int>? {
    if (path.isNullOrBlank()) return null

    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeFile(path, bounds)
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        bounds.outWidth to bounds.outHeight
    } else {
        null
    }
}
