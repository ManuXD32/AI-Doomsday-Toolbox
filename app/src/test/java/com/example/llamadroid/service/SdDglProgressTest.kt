package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Master (`-M dgl`) log samples shaped like the upstream `LOG_INFO` strings and `pretty_progress` bar. */
class SdDglProgressTest {
    private fun bar(step: Int, steps: Int) =
        "\r|========>           | %2d/%d -   2.50s/it - ETA 00:12".format(step, steps)

    @Test
    fun `wan high low split reports pass 1 of 2 then pass 2 of 2 without moving progress backwards`() {
        val tracker = SdProgressTracker(totalStepsHint = 18, startedAtMs = 0L, isDgl = true, expectedSamplingPasses = 2)
        var now = 0L
        val seen = mutableListOf<SdProgressSnapshot>()
        fun feed(line: String) {
            now += 1000
            tracker.update(line, now)?.let { seen += it }
        }
        feed("[INFO ] model_loader.cpp:1191 - loading 686/1131 tensors from /data/models/Wan2.2-T2V-A14B-LowNoise-Q8_0.gguf")
        feed("[INFO ] model_loader.cpp:1191 - loading 242/242 tensors from /data/models/umt5-xxl-encoder-Q8_0.gguf")
        feed("[INFO ] model_loader.cpp:1191 - loading 194/194 tensors from /data/models/wan_2.1_vae.safetensors")
        assertEquals(SdProgressPhase.LOADING_MODEL, seen[0].phase)
        assertEquals(SdProgressPhase.LOADING_TEXT_ENCODERS, seen[1].phase)
        assertEquals(SdProgressPhase.LOADING_VAE, seen[2].phase)

        feed("[INFO ] sampling.cpp:60 - sampling started: method=euler, steps=8")
        assertEquals(0, seen.last().detailPassIndex)
        assertEquals(2, seen.last().detailPassCount)
        assertEquals(8, seen.last().totalSteps)
        feed(bar(4, 8))
        assertEquals(4, seen.last().currentStep)
        feed(bar(8, 8))
        feed("[INFO ] sampling.cpp:99 - sampling completed, taking 20.10s")
        val endOfFirst = seen.last().progress

        feed("[INFO ] sampling.cpp:60 - sampling started: method=euler, steps=10")
        assertEquals(1, seen.last().detailPassIndex)
        assertEquals(2, seen.last().detailPassCount)
        assertEquals(10, seen.last().totalSteps)
        assertTrue(seen.last().progress >= endOfFirst)
        feed(bar(5, 10))
        assertEquals(1, seen.last().detailPassIndex)
        feed(bar(10, 10))
        feed("[INFO ] sampling.cpp:99 - sampling completed, taking 25.00s")
        assertTrue(seen.zipWithNext().all { (a, b) -> b.progress >= a.progress })
        assertTrue(seen.last().progress < 1f)
    }

    @Test
    fun `adetailer on an existing image counts one pass per detected region`() {
        val tracker = SdProgressTracker(totalStepsHint = 20, startedAtMs = 0L, isDgl = true)
        tracker.update("[INFO ] detail_detector.cpp:357 - ADetailer detected 2 object(s), taking 0.31s", 1000)
        val first = tracker.update("[INFO ] sampling.cpp:60 - sampling started: method=euler_a, steps=8", 2000)!!
        assertEquals(2, first.detailPassCount)
        assertEquals(0, first.detailPassIndex)
        tracker.update("[INFO ] sampling.cpp:99 - sampling completed, taking 4.00s", 3000)
        val second = tracker.update("[INFO ] sampling.cpp:60 - sampling started: method=euler_a, steps=8", 4000)!!
        assertEquals(2, second.detailPassCount)
        assertEquals(1, second.detailPassIndex)
    }

    @Test
    fun `adetailer on a generated image adds the generation pass to the regions`() {
        val tracker = SdProgressTracker(totalStepsHint = 20, startedAtMs = 0L, isDgl = true)
        val generation = tracker.update("[INFO ] sampling.cpp:60 - sampling started: method=euler_a, steps=20", 1000)!!
        assertEquals(1, generation.detailPassCount)
        tracker.update("[INFO ] sampling.cpp:99 - sampling completed, taking 9.00s", 2000)
        tracker.update("[INFO ] detail_detector.cpp:357 - ADetailer detected 3 object(s), taking 0.40s", 3000)
        val region = tracker.update("[INFO ] sampling.cpp:60 - sampling started: method=euler_a, steps=8", 4000)!!
        assertEquals(4, region.detailPassCount)
        assertEquals(1, region.detailPassIndex)
    }

    @Test
    fun `tensor loading lines are classified by file name and conditioning is recognized`() {
        val tracker = SdProgressTracker(totalStepsHint = 20, startedAtMs = 0L, isDgl = true)
        assertEquals(
            SdProgressPhase.LOADING_LORAS,
            tracker.update("[INFO ] model_loader.cpp:1191 - loading 3/3 tensors from /loras/style_lora.safetensors", 1)!!.phase
        )
        assertEquals(
            SdProgressPhase.CONDITIONING,
            tracker.update("[INFO ] llm_conditioner.cpp:1389 - computing condition graph completed, taking 120 ms", 2)!!.phase
        )
        assertEquals(
            SdProgressPhase.SAVING,
            tracker.update("[INFO ] main.cpp:456 - save result image 0 to '/out/a.png' (success)", 3)!!.phase
        )
    }

    @Test
    fun `native runs keep their single pass behaviour`() {
        val tracker = SdProgressTracker(totalStepsHint = 20, startedAtMs = 0L)
        val snapshot = tracker.update("|=====>    | 5/20 -   1.50s/it", 5000)!!
        assertEquals(1, snapshot.detailPassCount)
        assertEquals(5, snapshot.currentStep)
    }
}
