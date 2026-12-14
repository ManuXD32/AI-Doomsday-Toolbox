package com.example.llamadroid.ui.ai

/** Steps of Enhance details, in display order. The image-source step only exists for an existing image. */
internal enum class ADetailerStep { WORKFLOW, SOURCE, DETECTOR, PROMPT }

/** Consecutive 1-based number of [step] among the steps visible for [inputMode], or null when hidden. */
internal fun adetailerStepNumber(step: ADetailerStep, inputMode: ADetailerInputMode): Int? {
    val visible = ADetailerStep.entries.filter {
        it != ADetailerStep.SOURCE || inputMode == ADetailerInputMode.EXISTING_IMAGE
    }
    return visible.indexOf(step).takeIf { it >= 0 }?.plus(1)
}

private val leadingStepNumber = Regex("""^\s*\d+\.\s*""")

/** Replaces the "N. " prefix baked into a step label with [number]. */
internal fun renumberStepLabel(label: String, number: Int): String =
    "$number. " + label.replace(leadingStepNumber, "")
