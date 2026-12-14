package com.example.llamadroid.ui.ai

/** Parses the `type` argument of the `sd_models?type=` route; null for blank or unknown names. */
internal fun sdModelSelectionTypeOrNull(name: String?): SDModelSelectionType? =
    SDModelSelectionType.entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) }

/** Bundle folder the Discover tab opens for a routed [type] (detectors only today); null keeps the folder list. */
internal fun sdModelsDiscoverFolderIdFor(type: SDModelSelectionType): String? =
    if (type == SDModelSelectionType.ADETAILER) com.example.llamadroid.data.model.BundleCategory.DETECTORS.name else null
