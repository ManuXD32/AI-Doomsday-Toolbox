package com.example.llamadroid.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenPhaseCModeTest {
    @Test fun `phase c routes preserve existing mode ids`() {
        assertEquals(0, IMAGE_GEN_MODE_TXT2IMG)
        assertEquals(1, IMAGE_GEN_MODE_IMG2IMG)
        assertEquals(2, IMAGE_GEN_MODE_UPSCALE)
        assertEquals(3, IMAGE_GEN_MODE_INPAINT)
        assertEquals(4, IMAGE_GEN_MODE_ADETAILER)
    }

    @Test fun `inpaint and both ADetailer workflows become ready from their actual requirements`() {
        val base = ImageGenReadinessInput(
            operation = ImageGenOperation.INPAINT,
            hasReadableModel = true,
            hasPrompt = true,
            hasReadableSourceImage = true,
            hasReadableMask = true,
            hasReadableDetector = false,
            supportsTxt2Img = true,
            supportsImg2Img = true,
            hasRequiredComponents = true
        )
        assertTrue(resolveImageGenReadiness(base).isReady)
        assertFalse(resolveImageGenReadiness(base.copy(hasReadableMask = false)).isReady)

        val existing = base.copy(
            operation = ImageGenOperation.ADETAILER_EXISTING,
            hasReadableMask = false,
            hasReadableDetector = true
        )
        assertTrue(resolveImageGenReadiness(existing).isReady)
        assertFalse(resolveImageGenReadiness(existing.copy(hasReadableSourceImage = false)).isReady)

        val generated = existing.copy(
            operation = ImageGenOperation.ADETAILER_GENERATED,
            hasReadableSourceImage = false,
            supportsImg2Img = false,
            supportsTxt2Img = true
        )
        assertTrue(resolveImageGenReadiness(generated).isReady)
    }

    @Test fun `ADetailer operation preserves selected input intent`() {
        assertEquals(
            ImageGenOperation.ADETAILER_EXISTING,
            resolveImageGenOperation(IMAGE_GEN_MODE_ADETAILER, ADetailerInputMode.EXISTING_IMAGE)
        )
        assertEquals(
            ImageGenOperation.ADETAILER_GENERATED,
            resolveImageGenOperation(IMAGE_GEN_MODE_ADETAILER, ADetailerInputMode.GENERATED_IMAGE)
        )
    }

    @Test fun `adetailer is blocked on a checkpoint with unknown variant`() {
        val input = ImageGenReadinessInput(
            operation = ImageGenOperation.ADETAILER_GENERATED,
            hasReadableModel = true,
            hasPrompt = true,
            hasReadableSourceImage = false,
            hasReadableMask = false,
            hasReadableDetector = true,
            supportsTxt2Img = true,
            supportsImg2Img = true,
            hasRequiredComponents = true,
            dglFeatures = setOf(com.example.llamadroid.sd.dgl.SdDglFeature.ADETAILER),
            family = com.example.llamadroid.sd.SdModelFamily.CHECKPOINT,
            variant = null,
            mainLayout = com.example.llamadroid.sd.SdMainLayout.FULL_MODEL
        )
        assertTrue(ImageGenReadinessIssue.FAMILY_SUPPORT in resolveImageGenReadiness(input).issues)
        assertTrue(resolveImageGenReadiness(input.copy(variant = "sd1")).isReady)
    }

    private fun createInput(gates: ImageGenDglGateInput, operation: ImageGenOperation = ImageGenOperation.CREATE) =
        ImageGenReadinessInput(
            operation = operation, hasReadableModel = true, hasPrompt = true, hasReadableSourceImage = true,
            hasReadableMask = true, hasReadableDetector = true, supportsTxt2Img = true, supportsImg2Img = true,
            hasRequiredComponents = true, family = com.example.llamadroid.sd.SdModelFamily.CHECKPOINT,
            variant = "sdxl", mainLayout = com.example.llamadroid.sd.SdMainLayout.FULL_MODEL, dglGates = gates
        )

    @Test fun `dgl feature combinations and photomaker inputs become readiness issues`() {
        val v2 = "/m/photomaker-v2.safetensors"
        val ids = SdDglImageOptions(idImagesDir = "/ids", embeddingPath = "/emb")
        val ok = createInput(ImageGenDglGateInput(false, v2, ids, 1))
        assertTrue(resolveImageGenReadiness(ok).isReady)
        val combined = createInput(ImageGenDglGateInput(true, v2, ids, 1))
        assertTrue(ImageGenReadinessIssue.FEATURE_COMBINATION in resolveImageGenReadiness(combined).issues)
        val slg = createInput(ImageGenDglGateInput(true, null, SdDglImageOptions(slgEnabled = true), 1))
        assertTrue(ImageGenReadinessIssue.FEATURE_COMBINATION in resolveImageGenReadiness(slg).issues)
        assertTrue(resolveImageGenReadiness(slg.copy(operation = ImageGenOperation.INPAINT)).issues
            .none { it == ImageGenReadinessIssue.FEATURE_COMBINATION })
        val missing = createInput(ImageGenDglGateInput(false, v2, SdDglImageOptions(), 1))
        assertTrue(ImageGenReadinessIssue.PHOTOMAKER_INPUTS in resolveImageGenReadiness(missing).issues)
        val v1 = createInput(ImageGenDglGateInput(false, "/m/photomaker-v1.bin", ids, 1))
        assertTrue(ImageGenReadinessIssue.PHOTOMAKER_INPUTS in resolveImageGenReadiness(v1).issues)
    }

    @Test fun `reference options count as a feature only on reference families and need a standalone layout`() {
        val opts = SdDglImageOptions(refIndexMode = "fixed")
        val qwen = createInput(ImageGenDglGateInput(false, null, opts, 2), ImageGenOperation.TRANSFORM).copy(
            family = com.example.llamadroid.sd.SdModelFamily.QWEN_IMAGE_EDIT, variant = null,
            mainLayout = com.example.llamadroid.sd.SdMainLayout.STANDALONE_DIFFUSION
        )
        assertTrue(resolveImageGenReadiness(qwen).isReady)
        val full = qwen.copy(mainLayout = com.example.llamadroid.sd.SdMainLayout.FULL_MODEL)
        assertTrue(ImageGenReadinessIssue.REF_IMAGE_LAYOUT in resolveImageGenReadiness(full).issues)
        // Stale options on a checkpoint are not a DGL feature.
        val checkpoint = createInput(ImageGenDglGateInput(false, null, opts, 2), ImageGenOperation.TRANSFORM)
        assertTrue(resolveImageGenReadiness(checkpoint).isReady)
    }

    @Test fun `photomaker is only allowed in text to image`() {
        assertTrue(imageGenPhotoMakerAllowed(IMAGE_GEN_MODE_TXT2IMG, controlNetEnabled = false))
        assertFalse(imageGenPhotoMakerAllowed(IMAGE_GEN_MODE_IMG2IMG, controlNetEnabled = false))
        assertFalse(imageGenPhotoMakerAllowed(IMAGE_GEN_MODE_INPAINT, controlNetEnabled = false))
        assertFalse(imageGenPhotoMakerAllowed(IMAGE_GEN_MODE_ADETAILER, controlNetEnabled = false))
    }
}
