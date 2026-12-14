package com.example.llamadroid.ui.ai

import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.coroutineScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.service.AiJobActivityTracker
import com.example.llamadroid.service.DistributedService
import com.example.llamadroid.service.OnnxBackgroundRemovalState
import com.example.llamadroid.service.OnnxBackgroundRemovalStateStore
import com.example.llamadroid.service.OnnxImageGenerationState
import com.example.llamadroid.service.OnnxTtsGenerationState
import com.example.llamadroid.service.OnnxTtsGenerationStateStore
import com.example.llamadroid.service.PDFStateHolder
import com.example.llamadroid.service.Txt2ImgWorkflowStateHolder
import com.example.llamadroid.service.VideoInterpolateUpscaleStateHolder
import com.example.llamadroid.service.VideoInterpolationStateHolder
import com.example.llamadroid.service.VideoSummaryStateHolder
import com.example.llamadroid.service.VideoUpscalerStateHolder
import com.example.llamadroid.service.WorkflowStateHolder
import com.example.llamadroid.service.OnnxImageGenerationStateStore
import com.example.llamadroid.service.SDGenerationState
import com.example.llamadroid.service.SDModeStateHolder
import com.example.llamadroid.service.VideoGenerationState
import com.example.llamadroid.service.VideoGenerationStateHolder
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Job-scoped keep-awake. The signal is the process-wide generation state holders (image, video,
 * ONNX image, workflow), which outlive any screen. While any of them is generating, the
 * "keep screen awake during generation" setting is on and the activity is resumed, one token is
 * held in [ScreenAwakeHolder]; it is independent of which screen is composed.
 */
object GenerationJobScreenAwake {
    private const val REASON = "generation_job"

    fun isAnyJobRunning(): Flow<Boolean> {
        val sd = listOf(
            SDModeStateHolder.txt2img, SDModeStateHolder.img2img, SDModeStateHolder.adetailer,
            SDModeStateHolder.upscale, SDModeStateHolder.workflowTxt2img, SDModeStateHolder.workflowUpscale
        ).map { holder -> holder.state }
        val video = listOf(VideoGenerationStateHolder.txt2vid, VideoGenerationStateHolder.img2vid)
            .map { holder -> holder.state }
        val sdRunning = combine(sd) { states -> states.any { it is SDGenerationState.Generating } }
        val videoRunning = combine(video) { states ->
            states.any {
                it is VideoGenerationState.Generating ||
                    it is VideoGenerationState.Converting ||
                    it is VideoGenerationState.Copying
            }
        }
        val onnxRunning = OnnxImageGenerationStateStore.imageGen.state.map {
            it is OnnxImageGenerationState.Preparing || it is OnnxImageGenerationState.Generating
        }
        val distributed = listOf(
            SDModeStateHolder.distributedTxt2img, SDModeStateHolder.distributedImg2img,
            SDModeStateHolder.distributedAdetailer, SDModeStateHolder.distributedUpscale
        ).map { it.state }
        val distributedVideo = listOf(
            VideoGenerationStateHolder.distributedTxt2vid, VideoGenerationStateHolder.distributedImg2vid
        ).map { it.state }
        val distributedRunning = combine(
            combine(distributed) { states -> states.any { it is SDGenerationState.Generating } },
            combine(distributedVideo) { states ->
                states.any {
                    it is VideoGenerationState.Generating ||
                        it is VideoGenerationState.Converting ||
                        it is VideoGenerationState.Copying
                }
            }
        ) { a, b -> a || b }
        val ttsRunning = OnnxTtsGenerationStateStore.state.map { it is OnnxTtsGenerationState.Running }
        val bgRunning = OnnxBackgroundRemovalStateStore.state.map { it is OnnxBackgroundRemovalState.Running }
        // Boolean "busy" flows exposed by process-wide holders and services.
        val flags: List<Flow<Boolean>> = listOf(
            VideoInterpolationStateHolder.isProcessing,
            VideoInterpolateUpscaleStateHolder.isProcessing,
            VideoUpscalerStateHolder.isProcessing,
            WorkflowStateHolder.isRunning,
            Txt2ImgWorkflowStateHolder.isRunning,
            PDFStateHolder.isProcessing,
            VideoSummaryStateHolder.isRunning,
            DistributedService.inferenceRunning,
            AiJobActivityTracker.running,
            ttsRunning,
            bgRunning,
            distributedRunning
        )
        val sources = listOf(sdRunning, videoRunning, onnxRunning) + flags
        return combine(sources) { values -> values.any { it } }.distinctUntilChanged()
    }
    private fun settingEnabled(activity: ComponentActivity): Flow<Boolean> = callbackFlow {
        val prefs = activity.getSharedPreferences(SettingsRepository.DEFAULT_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        fun read() = prefs.getBoolean("keep_screen_awake_during_generation", false)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(read()) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(read())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun install(activity: ComponentActivity) {
        activity.lifecycle.coroutineScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var token: ScreenAwakeToken? = null
                try {
                    combine(isAnyJobRunning(), settingEnabled(activity)) { running, enabled -> running && enabled }
                        .distinctUntilChanged()
                        .collect { hold ->
                            if (hold && token == null) {
                                token = ScreenAwakeHolder.acquire(activity, REASON)
                            } else if (!hold) {
                                token?.let { ScreenAwakeHolder.release(it) }
                                token = null
                            }
                        }
                } finally {
                    token?.let { ScreenAwakeHolder.release(it) }
                }
            }
        }
    }
}
