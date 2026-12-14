package com.example.llamadroid.ui.ai

import org.json.JSONObject

/**
 * Repair (inpaint) keeps its own strength, separate from Transform (img2img).
 * Before 1.00046 both modes shared the draft key "strength", so a value tuned in
 * Transform (e.g. 0.40) showed up in Repair instead of the 0.75 default.
 */
internal const val REPAIR_STRENGTH_DRAFT_KEY = "repairStrength"
internal const val DEFAULT_REPAIR_STRENGTH = 0.75f

internal fun restoreRepairStrength(draft: JSONObject?): Float =
    (draft?.optDouble(REPAIR_STRENGTH_DRAFT_KEY, DEFAULT_REPAIR_STRENGTH.toDouble())
        ?: DEFAULT_REPAIR_STRENGTH.toDouble()).toFloat().coerceIn(0.1f, 1.0f)

/** Strength used by [mode]: Repair uses its own value, every other mode the Transform value. */
internal fun modeStrength(mode: Int, transformStrength: Float, repairStrength: Float): Float =
    if (mode == IMAGE_GEN_MODE_INPAINT) repairStrength else transformStrength
