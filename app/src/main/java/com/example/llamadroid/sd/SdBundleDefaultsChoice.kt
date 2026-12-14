package com.example.llamadroid.sd

import android.content.Context
import androidx.core.content.edit
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.model.SdCuratedBundle
import com.example.llamadroid.data.model.SdCuratedBundleCatalog
import com.example.llamadroid.data.model.installedSdCuratedModel

/** One "Defaults" chip: an installed curated bundle sharing the selected main file. */
data class SdDefaultsChoice(val bundle: SdCuratedBundle, val defaults: SdImageDefaults) {
    val id: String get() = bundle.id
    /** True when applying it also adds a LoRA (the LCM bundle). */
    val usesLora: Boolean get() = defaults.loraFileId != null
}

/**
 * Defaults choices for [main]. A file shared by several curated bundles (Low-End, IP-Adapter
 * starter and SD 1.5 Fast all pin `sd15-q4`) yields one chip per distinct set of numbers, only
 * for bundles whose every file is installed in [installed]. Plain (LoRA-free) choices come first.
 * Returns fewer than two entries when there is nothing to choose.
 */
fun sdDefaultsChoices(main: ModelEntity?, installed: List<ModelEntity>): List<SdDefaultsChoice> {
    val filename = main?.filename ?: return emptyList()
    return SdCuratedBundleCatalog.bundlesForLocalFilename(filename)
        .mapNotNull { bundle ->
            val d = SdBundleGenerationDefaults.forBundle(bundle.id) ?: return@mapNotNull null
            if (bundle.files.any { it.installedSdCuratedModel(bundle, installed) == null }) return@mapNotNull null
            SdDefaultsChoice(bundle, d)
        }
        .distinctBy { it.defaults }
        .sortedBy { it.usesLora }
}

/**
 * Choice used when nothing was remembered: for a file shared by several bundles the LCM chip
 * wins only when the file name itself says "lcm"; otherwise the first (plain) choice.
 */
fun sdPreferredChoice(choices: List<SdDefaultsChoice>, filename: String?, rememberedId: String?): SdDefaultsChoice? {
    choices.firstOrNull { it.id == rememberedId }?.let { return it }
    if (filename?.contains("lcm", ignoreCase = true) == true) choices.firstOrNull { it.usesLora }?.let { return it }
    return choices.firstOrNull()
}

/**
 * Defaults to apply on a model switch: the remembered choice, else [sdPreferredChoice]; with no
 * shared-file choices it falls back to the file's own defaults ([SdBundleGenerationDefaults.forMain]),
 * then to the SDXS numbers for a file named "sdxs" that no curated bundle covers.
 */
fun sdResolveDefaults(main: ModelEntity?, installed: List<ModelEntity>, rememberedId: String?): SdImageDefaults? {
    val choices = sdDefaultsChoices(main, installed)
    if (choices.size < 2) {
        return choices.firstOrNull()?.defaults ?: SdBundleGenerationDefaults.forMain(main)
            ?: SdBundleGenerationDefaults.sdxs().takeIf { main?.filename?.contains("sdxs", ignoreCase = true) == true }
    }
    return sdPreferredChoice(choices, main?.filename, rememberedId)?.defaults
}

/** Path of the installed curated LCM-LoRA, or null when it is not installed. */
fun sdInstalledLcmLoraPath(installed: List<ModelEntity>): String? {
    val bundle = SdCuratedBundleCatalog.byId(SdBundleGenerationDefaults.SD15_LCM_BUNDLE_ID) ?: return null
    val file = bundle.files.firstOrNull { it.id == SdBundleGenerationDefaults.LCM_LORA_FILE_ID } ?: return null
    return file.installedSdCuratedModel(bundle, installed)?.path
}

/**
 * LoRA stack after applying [d]: LCM defaults put the installed LCM-LoRA first at its strength
 * (other LoRAs stay); defaults without a LoRA drop it. [lcmPath] null leaves the stack untouched.
 */
fun sdLoraStackForDefaults(stack: List<SdLoraSpec>, d: SdImageDefaults, lcmPath: String?): List<SdLoraSpec> {
    if (lcmPath == null) return stack
    val others = stack.filter { it.path != lcmPath }
    return if (d.loraFileId != null) listOf(SdLoraSpec(path = lcmPath, strength = d.loraStrength)) + others else others
}

/**
 * Fields a real main-model switch resets (E3-003); everything else, notably the seed, color and
 * the global VAE tiling, is kept. Documents the contract of `clearDiffusionModeState()`.
 */
enum class SdSwitchResetField { QUANT_TYPE, LORA_STACK, FLOW_SHIFT, CACHE, SCM, COMPONENTS, MODEL_FLAGS }

object SdModelSwitchReset {
    val reset: Set<SdSwitchResetField> = SdSwitchResetField.entries.toSet()
    val kept: Set<String> = setOf("seed", "color", "vaeTiling", "diffusionFa", "mmap", "vaeConvDirect", "controlNet")
}

/** Remembers, per main-model filename, which defaults chip the user picked. */
class SdBundleDefaultsChoiceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(filename: String): String? = prefs.getString(filename, null)

    fun set(filename: String, bundleId: String) = prefs.edit { putString(filename, bundleId) }

    private companion object {
        const val PREFS = "sd_bundle_defaults_choice"
    }
}
