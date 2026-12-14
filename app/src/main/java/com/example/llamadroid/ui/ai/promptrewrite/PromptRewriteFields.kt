package com.example.llamadroid.ui.ai.promptrewrite

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.prompt.rewrite.PromptRewriteContext
import com.example.llamadroid.prompt.rewrite.PromptRewriteMode
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.sd.SdModelFamily
import com.example.llamadroid.sd.resolvedSdFamily

/** Builds the rewrite context for an SD-style surface. [family] null means unknown (fallback guide). */
fun sdRewriteContext(
    family: SdModelFamily?,
    variant: String?,
    modelName: String?,
    mode: PromptRewriteMode,
    cfgScale: Float?,
): PromptRewriteContext = PromptRewriteContext(
    family = family,
    variant = variant,
    modelName = modelName,
    mode = mode,
    cfgScale = cfgScale,
)

/** Image mode for the Create/Transform/Repair/ADetailer tabs; edit families use EDIT for reference-image tabs. */
fun sdImageRewriteMode(
    family: SdModelFamily?,
    transform: Boolean = false,
    repair: Boolean = false,
    detail: Boolean = false,
): PromptRewriteMode {
    val edit = family == SdModelFamily.QWEN_IMAGE_EDIT || family == SdModelFamily.FLUX_KONTEXT
    return when {
        detail -> PromptRewriteMode.DETAIL
        repair -> PromptRewriteMode.INPAINT
        transform && edit -> PromptRewriteMode.EDIT
        transform -> PromptRewriteMode.IMAGE_TO_IMAGE
        else -> PromptRewriteMode.TEXT_TO_IMAGE
    }
}

/** True when the family has no text prompt at all (SVD), so no rewrite button is shown. */
fun sdRewriteHidden(family: SdModelFamily?): Boolean = family == SdModelFamily.SVD

/** Right-aligned compact rewrite button to place directly under a prompt field. */
@Composable
fun PromptRewriteRow(
    target: PromptRewriteTarget,
    text: String,
    context: PromptRewriteContext,
    onReplace: (String) -> Unit,
    modifier: Modifier = Modifier,
    positiveForReference: String? = null,
    enabled: Boolean = true,
) {
    if (sdRewriteHidden(context.family)) return
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        PromptRewriteButton(
            target = target,
            currentText = text,
            context = context,
            positiveForReference = positiveForReference,
            enabled = enabled,
            onReplace = onReplace,
        )
    }
}

/** ONNX Runtime SD models are SD1.5-class; QNN passes "sd1" or "sd2" explicitly. */
fun onnxRewriteContext(
    modelName: String?,
    img2img: Boolean,
    cfgText: String,
    variant: String = "sd1",
): PromptRewriteContext = sdRewriteContext(
    family = SdModelFamily.CHECKPOINT,
    variant = variant,
    modelName = modelName,
    mode = if (img2img) PromptRewriteMode.IMAGE_TO_IMAGE else PromptRewriteMode.TEXT_TO_IMAGE,
    cfgScale = cfgText.toFloatOrNull(),
)

/** Rewrite row for screens that only know the selected model path: resolves family/variant/name from [models]. */
@Composable
fun ModelPromptRewriteRow(
    target: PromptRewriteTarget,
    text: String,
    models: List<ModelEntity>,
    modelPath: String?,
    cfgScale: Float?,
    onReplace: (String) -> Unit,
    mode: PromptRewriteMode = PromptRewriteMode.TEXT_TO_IMAGE,
    positiveForReference: String? = null,
    enabled: Boolean = true,
) {
    val context = remember(models, modelPath, cfgScale, mode) {
        val model = models.firstOrNull { it.path == modelPath }
        val (family, variant) = model?.resolvedSdFamily() ?: (null to null)
        sdRewriteContext(family, variant, model?.filename ?: modelPath?.substringAfterLast('/'), mode, cfgScale)
    }
    PromptRewriteRow(target, text, context, onReplace, positiveForReference = positiveForReference, enabled = enabled)
}
