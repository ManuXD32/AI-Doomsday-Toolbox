package com.example.llamadroid.ui.ai

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.llamadroid.service.SamplingMethod
import com.example.llamadroid.service.SdCacheMode
import com.example.llamadroid.service.SdCacheScmPolicy
import com.example.llamadroid.service.SdScheduler
import com.example.llamadroid.service.VideoRuntimeOptions
import com.example.llamadroid.service.parseVideoRuntimeOptions
import com.example.llamadroid.service.toJsonString
import com.example.llamadroid.sd.SdLoraApplyMode
import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.SdVideoComponentPaths
import com.example.llamadroid.sd.SdVideoInputs
import com.example.llamadroid.sd.SdVideoWorkflow
import com.example.llamadroid.sd.VideoDecoderDefaults
import com.example.llamadroid.sd.sanitizedForFamily
import com.example.llamadroid.sd.toJsonArray
import com.example.llamadroid.sd.toSdLoraSpecs
import org.json.JSONObject

/**
 * Plain holder for every editable Video Generation form field. It replaces ~50 separate
 * `var x by remember { mutableStateOf(...) }` locals in `VideoGenScreen` (MQ-E4-001: that single huge
 * composable crashed on device with a null remembered State). Create it once with
 * `remember { VideoGenFormState(restoredDraft, acceleratorPlacement) }`.
 */
internal class VideoGenFormState(
    restoredDraft: JSONObject?,
    acceleratorPlacement: String?
) {
    var reuseBackendOverrides by mutableStateOf<JSONObject?>(
        restoredDraft?.takeIf { it.has("reuseSdParamsBackendMode") }?.let { JSONObject(it.toString()) }
    )
    var selectedMode by mutableIntStateOf(restoredDraft?.optInt("mode", 0) ?: 0)
    var selectedVideoModelPath by mutableStateOf<String?>(restoredDraft?.optString("model").orEmpty().ifBlank { null })

    var prompt by mutableStateOf(restoredDraft?.optString("prompt").orEmpty())
    var negativePrompt by mutableStateOf(restoredDraft?.optString("negativePrompt").orEmpty())
    var selectedSampler by mutableStateOf(SamplingMethod.entries.firstOrNull { it.name == restoredDraft?.optString("sampler") } ?: SamplingMethod.EULER)
    var selectedScheduler by mutableStateOf(SdScheduler.fromCliName(restoredDraft?.optString("scheduler")))

    var useVae by mutableStateOf(restoredDraft?.optBoolean("useVae", false) ?: false)
    var selectedVaePath by mutableStateOf<String?>(restoredDraft?.optString("vae").orEmpty().ifBlank { null })
    var useT5xxl by mutableStateOf(restoredDraft?.optBoolean("useT5", false) ?: false)
    var selectedT5xxlPath by mutableStateOf<String?>(restoredDraft?.optString("t5").orEmpty().ifBlank { null })
    var videoLoras by mutableStateOf<List<SdLoraSpec>>(restoredDraft?.optJSONArray("loras")?.toSdLoraSpecs().orEmpty())
    var videoHighNoiseLoras by mutableStateOf<List<SdLoraSpec>>(restoredDraft?.optJSONArray("highNoiseLoras")?.toSdLoraSpecs().orEmpty())
    var videoLoraApplyMode by mutableStateOf(SdLoraApplyMode.fromStoredValue(restoredDraft?.optString("loraApplyMode")))
    /** True only after the user switched the TAE decoder on by hand; drafts without it drop stale TAE. */
    var taeExplicit by mutableStateOf(restoredDraft?.optBoolean("taeExplicit", false) ?: false)
    var videoRuntimeOptions by mutableStateOf(
        parseVideoRuntimeOptions(restoredDraft?.optString("videoAdvancedJson").orEmpty())
            ?.takeIf {
                val raw = restoredDraft?.optString("videoAdvancedJson").orEmpty().trim()
                raw.isNotBlank() && raw != "{}"
            }
            ?.let { saved ->
                saved.copy(
                    useTae = VideoDecoderDefaults.resolveUseTae(
                        saved.videoFamily, saved.videoComponents, saved.useTae, taeExplicit
                    )
                ).sanitizedForFamily() // drops LingBot prompt format / unsupported workflow and inputs of an older draft
            }
            ?: VideoRuntimeOptions(
                workflow = if ((restoredDraft?.optInt("mode", 0) ?: 0) == 1) {
                    SdVideoWorkflow.IMAGE_TO_VIDEO
                } else {
                    SdVideoWorkflow.TEXT_TO_VIDEO
                },
                videoComponents = SdVideoComponentPaths(
                    diffusionModelPath = restoredDraft?.optString("model").orEmpty().ifBlank { null },
                    vaePath = restoredDraft?.optString("vae").orEmpty().ifBlank { null },
                    t5xxlPath = restoredDraft?.optString("t5").orEmpty().ifBlank { null }
                ),
                videoInputs = SdVideoInputs(
                    initImagePath = restoredDraft?.optString("input").orEmpty().ifBlank { null }
                ),
                seed = restoredDraft?.optLong("seed", -1L) ?: -1L,
                useTae = false
            )
    )

    var selectedImageUri by mutableStateOf<Uri?>(null)
    // Keep an unavailable saved path visible so the picker can explain or replace it; the
    // generation gate performs the asynchronous readability check.
    var selectedImagePath by mutableStateOf<String?>(restoredDraft?.optString("input").orEmpty().ifBlank { null })
    var imageResolution by mutableStateOf<Pair<Int, Int>?>(null)

    var videoFramesText by mutableStateOf(restoredDraft?.optString("frames", "8") ?: "8")
    var fpsText by mutableStateOf(restoredDraft?.optString("fps", "5") ?: "5")
    var widthText by mutableStateOf(restoredDraft?.optString("width", "480") ?: "480")
    var heightText by mutableStateOf(restoredDraft?.optString("height", "832") ?: "832")
    var stepsText by mutableStateOf(restoredDraft?.optString("steps", "18") ?: "18")
    var cfgScaleText by mutableStateOf(restoredDraft?.optString("cfg", "6.0") ?: "6.0")
    var threadsText by mutableStateOf(restoredDraft?.optString("threads", "-1") ?: "-1")
    var flowShiftEnabled by mutableStateOf(restoredDraft?.optBoolean("flowShiftEnabled", false) ?: false)
    var flowShiftText by mutableStateOf(restoredDraft?.optString("flowShift").orEmpty())
    var vaeTileSize by mutableStateOf(restoredDraft?.optString("vaeTileSize", "24x24") ?: "24x24")
    var vaeTiling by mutableStateOf(restoredDraft?.optBoolean("vaeTiling", true) ?: true)
    var diffusionFa by mutableStateOf(restoredDraft?.optBoolean("diffusionFa", true) ?: true)
    var diffusionConvDirect by mutableStateOf(restoredDraft?.optBoolean("diffConv", false) ?: false)
    var vaeConvDirect by mutableStateOf(restoredDraft?.optBoolean("vaeConv", false) ?: false)
    var mmap by mutableStateOf(restoredDraft?.optBoolean("mmap", true) ?: true)
    var textEncoderPlacement by mutableStateOf(com.example.llamadroid.service.SdPlacementPolicy.normalizeLegacyDevices(restoredDraft?.optString("tePlacement").orEmpty().ifBlank { "cpu" }))
    var diffusionPlacement by mutableStateOf(com.example.llamadroid.service.SdPlacementPolicy.normalizeLegacyDevices(restoredDraft?.optString("diffusionPlacement").orEmpty().ifBlank { acceleratorPlacement ?: "cpu" }))
    var vaePlacementExplicit by mutableStateOf(restoredDraft?.optBoolean("vaePlacementExplicit", false) ?: false)
    var vaePlacement by mutableStateOf(com.example.llamadroid.service.SdPlacementPolicy.restoredVaePlacement(restoredDraft?.optString("vaePlacement"), vaePlacementExplicit, acceleratorPlacement))

    /**
     * The user's own scalar values from before a preset card applied its defaults; restored when a card
     * without defaults is picked. Persisted in the draft so the restore survives leaving the screen.
     */
    var scalarSnapshot by mutableStateOf<JSONObject?>(
        restoredDraft?.optJSONObject("scalarSnapshot")?.let { JSONObject(it.toString()) }
    )

    var errorMessage by mutableStateOf<String?>(null)
    var cpuRetryOffer by mutableStateOf<com.example.llamadroid.service.SdCpuRerunOffer?>(null)
    var warningMessage by mutableStateOf<String?>(null)
    var cacheMode by mutableStateOf(SdCacheMode.fromStoredValue(restoredDraft?.optString("cacheMode").orEmpty().ifBlank { null }))
    var cacheOption by mutableStateOf(restoredDraft?.optString("cacheOption").orEmpty())
    var scmMask by mutableStateOf(restoredDraft?.optString("scmMask").orEmpty())
    var scmPolicy by mutableStateOf(SdCacheScmPolicy.fromStoredValue(restoredDraft?.optString("scmPolicy").orEmpty().ifBlank { null }))
    var manualCommandFlags by mutableStateOf(restoredDraft?.optString("flags").orEmpty())

    fun captureDraft(): JSONObject = JSONObject().apply {
        put("mode", selectedMode); put("model", selectedVideoModelPath); put("prompt", prompt); put("negativePrompt", negativePrompt)
        put("useVae", useVae); put("vae", selectedVaePath); put("useT5", useT5xxl); put("t5", selectedT5xxlPath); put("input", selectedImagePath)
        put("frames", videoFramesText); put("fps", fpsText); put("width", widthText); put("height", heightText); put("steps", stepsText); put("cfg", cfgScaleText); put("threads", threadsText); put("sampler", selectedSampler.name); put("scheduler", selectedScheduler?.cliName)
        put("flowShiftEnabled", flowShiftEnabled); put("flowShift", flowShiftText); put("vaeTileSize", vaeTileSize); put("vaeTiling", vaeTiling); put("diffusionFa", diffusionFa); put("mmap", mmap); put("cacheMode", cacheMode?.cliName); put("cacheOption", cacheOption); put("scmMask", scmMask); put("scmPolicy", scmPolicy?.cliName); put("diffConv", diffusionConvDirect); put("vaeConv", vaeConvDirect); put("flags", manualCommandFlags)
        put("loras", videoLoras.toJsonArray()); put("highNoiseLoras", videoHighNoiseLoras.toJsonArray()); put("loraApplyMode", videoLoraApplyMode?.cliName)
        put("tePlacement", textEncoderPlacement); put("diffusionPlacement", diffusionPlacement); put("vaePlacement", vaePlacement); put("vaePlacementExplicit", vaePlacementExplicit)
        put("videoAdvancedJson", videoRuntimeOptions.toJsonString())
        put("taeExplicit", taeExplicit)
        scalarSnapshot?.let { put("scalarSnapshot", it) }
        reuseBackendOverrides?.let { overrides ->
            listOf("reuseSdParamsBackendMode", "reuseSdParamsBackendSpec", "reuseSdRuntimeBackendMode", "reuseMaxVramCpuGiB").forEach { key ->
                if (overrides.has(key)) put(key, overrides.optString(key))
            }
        }
    }

    /** Applies a typed-options change from the model section / options editor to the legacy scalar fields. */
    fun onVideoOptionsChange(next: VideoRuntimeOptions) {
        taeExplicit = VideoDecoderDefaults.isExplicitTaeToggle(
            videoRuntimeOptions.useTae, next.useTae, videoRuntimeOptions.videoComponents, next.videoComponents
        ) || (taeExplicit && next.useTae && videoRuntimeOptions.videoComponents == next.videoComponents)
        videoRuntimeOptions = next
        selectedVideoModelPath = videoMainModelPathForSelection(next)
        selectedVaePath = next.videoComponents.vaePath
        useVae = selectedVaePath != null && !next.useTae
        selectedT5xxlPath = next.videoComponents.t5xxlPath
        useT5xxl = selectedT5xxlPath != null
        selectedImagePath = next.videoInputs.initImagePath
        selectedMode = if (next.workflow in setOf(SdVideoWorkflow.IMAGE_TO_VIDEO,
            SdVideoWorkflow.FIRST_LAST_FRAME, SdVideoWorkflow.IMAGE_TO_AUDIO_VIDEO,
            SdVideoWorkflow.FIRST_LAST_TO_AUDIO_VIDEO)) 1 else 0
    }

    private fun captureScalarSnapshot(): JSONObject = JSONObject().apply {
        put("useVae", useVae); put("frames", videoFramesText); put("fps", fpsText); put("width", widthText)
        put("height", heightText); put("steps", stepsText); put("cfg", cfgScaleText); put("threads", threadsText)
        put("flowShiftEnabled", flowShiftEnabled); put("flowShift", flowShiftText); put("mmap", mmap)
        put("diffusionFa", diffusionFa); put("sampler", selectedSampler.name); put("scheduler", selectedScheduler?.cliName)
    }

    private fun restoreScalarSnapshot(snapshot: JSONObject) {
        useVae = snapshot.optBoolean("useVae", useVae)
        videoFramesText = snapshot.optString("frames", videoFramesText)
        fpsText = snapshot.optString("fps", fpsText)
        widthText = snapshot.optString("width", widthText)
        heightText = snapshot.optString("height", heightText)
        stepsText = snapshot.optString("steps", stepsText)
        cfgScaleText = snapshot.optString("cfg", cfgScaleText)
        threadsText = snapshot.optString("threads", threadsText)
        flowShiftEnabled = snapshot.optBoolean("flowShiftEnabled", flowShiftEnabled)
        flowShiftText = snapshot.optString("flowShift", flowShiftText)
        mmap = snapshot.optBoolean("mmap", mmap)
        diffusionFa = snapshot.optBoolean("diffusionFa", diffusionFa)
        SamplingMethod.entries.firstOrNull { it.name == snapshot.optString("sampler") }?.let { selectedSampler = it }
        selectedScheduler = SdScheduler.fromCliName(snapshot.optString("scheduler").ifBlank { null })
    }

    /**
     * Preset cards keep the user's prompt; only the scalar form defaults of the preset are applied.
     * The user's previous scalars are snapshotted first (once: switching between two preset cards keeps
     * the original snapshot) and a card without defaults (`null`) restores them.
     */
    fun applyVideoScalarDefaults(defaults: VideoScalarDefaults?) {
        if (defaults == null) {
            scalarSnapshot?.let { restoreScalarSnapshot(it) }
            scalarSnapshot = null
            return
        }
        if (scalarSnapshot == null) scalarSnapshot = captureScalarSnapshot()
        reuseBackendOverrides = null
        useVae = defaults.useVae
        selectedVaePath = null
        useT5xxl = false
        selectedT5xxlPath = null
        videoFramesText = defaults.frames.toString()
        fpsText = defaults.fps.toString()
        widthText = defaults.width.toString()
        heightText = defaults.height.toString()
        stepsText = defaults.steps.toString()
        cfgScaleText = defaults.cfgScaleText
        flowShiftEnabled = true
        flowShiftText = defaults.flowShiftText
        threadsText = defaults.threads.toString()
        mmap = defaults.mmap
        diffusionFa = defaults.diffusionFa
        selectedSampler = defaults.sampler
        selectedScheduler = defaults.scheduler
        videoLoras = emptyList()
        videoHighNoiseLoras = emptyList()
        errorMessage = null
        warningMessage = null
    }
}
