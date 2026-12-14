package com.example.llamadroid.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdCpuRerunEstimateTest {
    private val mib = 1024L * 1024L

    @Test
    fun peakMathMatchesFormula() {
        // 4000 MiB * 1.15 = 4600; + 2500 floor; + 0.0005 * 33 * 480 * 832 (= 6589.4) -> 13689
        val peak = SdCpuRerunEstimator.estimatePeakMiB(4000L * mib, 33, 480, 832)
        assertEquals(13689L, peak)
    }

    @Test
    fun floorAppliesWithNoComponents() {
        assertEquals(2500L, SdCpuRerunEstimator.estimatePeakMiB(0L, 0, 0, 0))
    }

    @Test
    fun fitsUsesEightyFivePercentAndUnknownRamNeverFits() {
        val est = SdCpuRerunEstimate(8500L, SdCpuRerunTimeClass.HOURS)
        assertTrue(SdCpuRerunEstimator.fits(est, 10010L))
        assertFalse(SdCpuRerunEstimator.fits(est, 9990L))
        assertFalse(SdCpuRerunEstimator.fits(est, null))
    }

    @Test
    fun timeClassHoursForHeavyJobs() {
        assertEquals(SdCpuRerunTimeClass.HOURS, SdCpuRerunEstimator.timeClass(33, 480, 832, 18))
        assertEquals(SdCpuRerunTimeClass.MANY_MINUTES, SdCpuRerunEstimator.timeClass(1, 256, 256, 4))
    }

    @Test
    fun estimateSumsDistinctComponentFiles() {
        val config = VideoGenerationConfig(
            mode = VideoGenerationMode.TXT2VID, prompt = "p", diffusionModelPath = "/m/d.gguf",
            outputAviPath = "/o.avi", outputMp4Path = "/o.mp4", metadataPath = "/o.json",
            useVae = true, vaePath = "/m/v.safetensors", useT5xxl = true, t5xxlPath = "/m/t.gguf",
            videoFrames = 8, width = 480, height = 832
        )
        val sizes = mapOf("/m/d.gguf" to 1000L * mib, "/m/v.safetensors" to 200L * mib, "/m/t.gguf" to 800L * mib)
        val offer = SdCpuRerunEstimator.buildOffer(config, availableMiB = 16000L, cpuRetryAvailable = true) { sizes[it] ?: 0L }
        // 2000 * 1.15 = 2300 + 2500 + 0.0005*8*480*832 (1597.4) = 6397
        assertEquals(6397L, offer.cpuRetryEstimate.peakMiB)
        assertTrue(offer.cpuRetryFits)
        assertTrue(offer.cpuRetryAvailable)
        val tight = SdCpuRerunEstimator.buildOffer(config, availableMiB = 7000L, cpuRetryAvailable = true) { sizes[it] ?: 0L }
        assertFalse(tight.cpuRetryFits)
    }

    @Test
    fun acceleratorFailureBeforeCheckpointOffersInsteadOfRerunning() {
        assertEquals(
            VideoAcceleratorFailureAction.OFFER_CPU_RERUN,
            SdCpuRerunEstimator.decide(false, false, false, acceleratorBinary = true, cpuRerunEligible = true)
        )
    }

    @Test
    fun cancelDecodeRetryHelperLossOrIneligibleRethrow() {
        val r = VideoAcceleratorFailureAction.RETHROW
        assertEquals(r, SdCpuRerunEstimator.decide(true, false, false, true, true))
        assertEquals(r, SdCpuRerunEstimator.decide(false, true, false, true, true))
        assertEquals(r, SdCpuRerunEstimator.decide(false, false, true, true, true))
        assertEquals(r, SdCpuRerunEstimator.decide(false, false, false, false, true))
        assertEquals(r, SdCpuRerunEstimator.decide(false, false, false, true, false))
    }

    @Test
    fun decodeStageFailureWithLatentStillRetriesAutomatically() {
        val latent = File.createTempFile("latent", ".bin").apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }
        assertTrue(SdDecodeRetry.shouldRetry(1, false, true, latent, listOf("vae decode failed")))
        // Before the checkpoint there is nothing to decode: no automatic retry.
        assertFalse(SdDecodeRetry.shouldRetry(1, false, false, latent, listOf("oom")))
    }
}
