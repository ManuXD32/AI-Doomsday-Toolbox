package com.example.llamadroid.sd

import com.example.llamadroid.data.db.ModelEntity

/**
 * True when an IP-Adapter or CLIP-Vision [component] may be used with [main].
 *
 * The decision is made on the checkpoint's detected generation (sd1/sd2/sdxl from the stored
 * variant, tensor-shape inspection, or filename/repo inference), never on the coarse "Classic
 * checkpoint" family label. An unresolved variant accepts any checkpoint-family component and
 * a missing main model accepts everything; a known variant requires an exact generation match,
 * so an SD 1.5 adapter is rejected for SDXL and vice versa.
 */
fun sdIpAdapterComponentMatchesMain(main: ModelEntity?, component: ModelEntity): Boolean {
    main ?: return true
    val (family, variant) = main.resolvedSdFamily()
    if (family == null) return true
    return component.matchesSdFamily(family, variant)
}
