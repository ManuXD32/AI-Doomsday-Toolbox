package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdResolvedPipeline
import com.example.llamadroid.sd.resolveValidatedSdPipeline
import com.example.llamadroid.service.SDConfig
import com.example.llamadroid.service.SDMode
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.SdMissingComponentsException
import com.example.llamadroid.service.buildSdCommandArgs
import java.io.File

/**
 * How an image request launches: plain native `-M img_gen` arguments, or a DGL job whose script is written
 * to disk by [prepare]. Callers run [SdDglRunner.check] on a DGL plan before starting the real process.
 */
class SdLaunchPlan private constructor(
    private val nativeArgs: List<String>?,
    val dglJob: SdDglJob?
) {
    /** Script written by [prepare]; null for native plans. */
    var scriptFile: File? = null
        private set

    /** Arguments after the executable. A DGL plan writes its script into [scriptDir] first. */
    fun prepare(scriptDir: File): List<String> {
        val job = dglJob ?: return requireNotNull(nativeArgs)
        val file = SdDglRunner.writeScript(scriptDir, job)
        scriptFile = file
        return job.runArgs(file.absolutePath)
    }

    companion object {
        fun ofNative(args: List<String>) = SdLaunchPlan(args, null)

        fun ofDgl(job: SdDglJob) = SdLaunchPlan(null, job)
    }
}

/**
 * Route an image request: native `img_gen` unless a DGL-only feature (IP-Adapter, PhotoMaker, ADetailer, SLG,
 * reference-image options) is used. A null [pipeline] is resolved from [config]; upscaling needs none.
 */
fun planSdLaunch(
    config: SDConfig,
    pipeline: SdResolvedPipeline? = null,
    binaryCapabilities: SdBinaryCapabilities? = null,
    seedProvider: () -> Long = ::randomSdDglSeed
): SdLaunchPlan {
    if (config.mode == SDMode.UPSCALE) {
        return SdLaunchPlan.ofNative(buildSdCommandArgs(config, binaryCapabilities))
    }
    val resolved = pipeline ?: resolveValidatedSdPipeline(config)
    val feature = sdImageDglFeature(config, resolved)
        ?: return SdLaunchPlan.ofNative(buildSdCommandArgs(config, resolved, binaryCapabilities))
    sdDglFeatureFamilyBlock(feature, resolved)?.let {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FAMILY_FEATURE, it)
    }
    resolved.requireValid()
    val missing = resolved.requiredExternalRoles.filter { resolved.pathForRole(it).isNullOrBlank() }
    if (missing.isNotEmpty()) throw SdMissingComponentsException(missing)
    return SdLaunchPlan.ofDgl(buildSdImageDglJob(config, resolved, binaryCapabilities, feature, seedProvider))
}
