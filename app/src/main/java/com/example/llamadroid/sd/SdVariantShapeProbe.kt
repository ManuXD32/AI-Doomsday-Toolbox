package com.example.llamadroid.sd

import java.util.Locale

/**
 * Detects the classic checkpoint variant (sd1, sd2, sdxl) from tensor shapes alone, so renamed
 * files such as "sdxs" still route correctly. The cross-attention `attn2.to_k` weight has the text
 * context width on one axis (768 sd1, 1024 sd2, 2048 sdxl); the other axis is the UNet inner width
 * (320/640/1280), so the axis order (safetensors vs reversed GGUF) does not matter.
 */
internal class SdVariantShapeProbe {
    private var contextWidth: Long? = null
    private var sdxlMarker = false

    fun observe(rawName: String, dims: List<Long>) {
        val name = rawName.lowercase(Locale.US)
        if (name.contains("lora") || name.contains("lycoris")) return
        if (name.startsWith("conditioner.embedders.1") || name.contains("label_emb") ||
            name.contains("add_embedding")
        ) {
            sdxlMarker = true
            return
        }
        if (contextWidth == null && dims.size == 2 && name.contains("attn2.to_k") && name.endsWith("weight")) {
            contextWidth = dims.firstOrNull { it == SD1_CONTEXT || it == SD2_CONTEXT || it == SDXL_CONTEXT }
        }
    }

    /** "sd1", "sd2", "sdxl" or null when the tensors give no evidence. */
    fun verdict(): String? = when {
        sdxlMarker || contextWidth == SDXL_CONTEXT -> "sdxl"
        contextWidth == SD2_CONTEXT -> "sd2"
        contextWidth == SD1_CONTEXT -> "sd1"
        else -> null
    }

    private companion object {
        const val SD1_CONTEXT = 768L
        const val SD2_CONTEXT = 1024L
        const val SDXL_CONTEXT = 2048L
    }
}
