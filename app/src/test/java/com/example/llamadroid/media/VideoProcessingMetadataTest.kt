package com.example.llamadroid.media

import com.example.llamadroid.service.SDConfig
import com.example.llamadroid.service.SdGeneratedImageMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VideoProcessingMetadataTest {
    @Test
    fun `sidecar round trips and fills size`() {
        val dir = createTempDir("vpm")
        try {
            val video = File(dir, "out.mp4").apply { writeBytes(ByteArray(2048)) }
            VideoProcessingMetadata.write(
                video,
                VideoProcessingMetadata(
                    operation = "upscale", width = 1920, height = 1080, fps = 24.0, frames = 120,
                    modelName = "RealCUGAN Pro 2x", backend = "Vulkan", processingTimeMs = 20_000L
                )
            )
            val back = VideoProcessingMetadata.read(video)!!
            assertEquals("upscale", back.operation)
            assertEquals(2048L, back.sizeBytes)
            assertEquals("1920 x 1080", back.resolutionText())
            assertEquals(24.0, back.fps!!, 0.0)
            assertNull(back.fallbackReason)
            assertNull(VideoProcessingMetadata.read(File(dir, "none.mp4")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `image engine and fallback reason are recorded into the sidecar`() {
        val dir = createTempDir("sdm")
        try {
            val png = File(dir, "a.png").apply { writeBytes(ByteArray(8)) }
            val config = SDConfig(modelPath = "/m.safetensors", modelFamily = "checkpoint", modelVariant = "sd1", prompt = "p", outputPath = png.absolutePath)
            SdGeneratedImageMetadata.fromConfig(config, png, 5L).writeToFile()
            SdGeneratedImageMetadata.recordEngine(png, "libsd_snapdragon_opencl.so", "opencl", "blank image")
            val md = SdGeneratedImageMetadata.fromFile(SdGeneratedImageMetadata.metadataFileForImage(png))!!
            assertEquals("libsd_snapdragon_opencl.so", md.sdEngineBinary)
            assertEquals("blank image", md.sdEngineFallbackReason)
            assertTrue(md.generationDurationMs == 5L)
        } finally {
            dir.deleteRecursively()
        }
    }
}
