package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import com.example.llamadroid.sd.dgl.SdDglFeature
import com.example.llamadroid.sd.dgl.SdDglRequiredException
import com.example.llamadroid.sd.dgl.planSdLaunch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SdPhaseCCliSupportTest {
    @Test fun `sd1 inpaint emits source and mask without unsupported image cfg`() {
        val model = File.createTempFile("sd-v1-5", ".gguf")
        val source = File.createTempFile("source", ".png")
        val mask = File.createTempFile("mask", ".png")
        try {
            val args = buildSdCommandArgs(
                SDConfig(
                    modelPath = model.absolutePath,
                    prompt = "repair",
                    outputPath = File(model.parentFile, "out.png").absolutePath,
                    mode = SDMode.IMG2IMG,
                    initImage = source.absolutePath,
                    maskImage = mask.absolutePath,
                    strength = 0.75f,
                    imgCfgScale = 1.5f
                ),
                SdBinaryCapabilities.ALLOW_ALL
            )
            assertEquals(mask.absolutePath, args[args.indexOf("--mask") + 1])
            assertFalse(args.contains("--img-cfg-scale"))
        } finally {
            model.delete(); source.delete(); mask.delete()
        }
    }

    @Test fun `explicit editing model capability emits image cfg`() {
        val model = File.createTempFile("instruct-pix2pix", ".gguf")
        val source = File.createTempFile("source", ".png")
        try {
            val args = buildSdCommandArgs(
                SDConfig(
                    modelPath = model.absolutePath,
                    modelFamily = "checkpoint",
                    modelVariant = "instruct_pix2pix",
                    prompt = "repair",
                    outputPath = File(model.parentFile, "out.png").absolutePath,
                    mode = SDMode.IMG2IMG,
                    initImage = source.absolutePath,
                    imgCfgScale = 1.5f
                ),
                SdBinaryCapabilities.ALLOW_ALL
            )
            assertEquals("1.5", args[args.indexOf("--img-cfg-scale") + 1])
        } finally {
            model.delete(); source.delete()
        }
    }

    @Test fun `adetailer is native-free and routes to a deterministic DGL script`() {
        val model = File.createTempFile("sd-v1-5", ".gguf")
        val detector = compatibleDetectorFile()
        try {
            val base = SDConfig(
                modelPath = model.absolutePath,
                prompt = "portrait",
                outputPath = File(model.parentFile, "out.png").absolutePath,
                seed = 7
            )
            val disabled = buildSdCommandArgs(base, SdBinaryCapabilities.ALLOW_ALL)
            assertFalse(disabled.contains("--ad-model"))
            assertEquals("img_gen", disabled[disabled.indexOf("-M") + 1])

            val enabledConfig = base.copy(
                adetailer = SdADetailerConfig(
                    modelPath = detector.absolutePath,
                    prompt = "detailed face",
                    confidence = 0.35f
                )
            )
            assertThrows(SdDglRequiredException::class.java) {
                buildSdCommandArgs(enabledConfig, SdBinaryCapabilities.ALLOW_ALL)
            }
            val plan = planSdLaunch(enabledConfig, null, SdBinaryCapabilities.ALLOW_ALL)
            val job = requireNotNull(plan.dglJob)
            assertEquals(SdDglFeature.ADETAILER, job.feature)
            assertTrue(job.script.contains("confidence = 0.35"))
            assertTrue(job.script.contains("padding = 32"))
            assertTrue(job.script.contains("detail_prompt = \"detailed face\""))
            assertTrue(job.script.contains("generate_canvas("))
            assertTrue(job.script.contains("seed = 7"))
            val args = job.runArgs("/tmp/script.dgl")
            assertEquals(listOf("-M", "dgl", "--script", "/tmp/script.dgl"), args.take(4))
            assertFalse(args.contains("--ad-model"))
        } finally {
            model.delete(); detector.delete()
        }
    }

    @Test fun `existing image ADetailer loads the input image and uses its denoising strength`() {
        val model = File.createTempFile("sd-v1-5", ".gguf")
        val detector = compatibleDetectorFile()
        val source = File.createTempFile("source", ".png")
        try {
            val job = requireNotNull(
                planSdLaunch(
                    SDConfig(
                        mode = SDMode.ADETAILER,
                        modelPath = model.absolutePath,
                        prompt = "portrait",
                        outputPath = File(model.parentFile, "out.png").absolutePath,
                        initImage = source.absolutePath,
                        width = 512,
                        height = 512,
                        strength = 0.75f,
                        adetailer = SdADetailerConfig(
                            modelPath = detector.absolutePath,
                            denoisingStrength = 0.35f
                        )
                    ),
                    null,
                    SdBinaryCapabilities.ALLOW_ALL
                ).dglJob
            )
            assertTrue(job.script.contains("input_path = \"${source.absolutePath}\""))
            assertTrue(job.script.contains("image = image::load(input_path)"))
            assertTrue(job.script.contains("strength = 0.35"))
            assertFalse(job.script.contains("generate_canvas"))
            assertFalse(job.script.contains("tensor::interpolate(image::load"))
        } finally {
            model.delete(); detector.delete(); source.delete()
        }
    }

    @Test fun `dedicated ADetailer resizes the source only on explicit request`() {
        val model = File.createTempFile("sd-v1-5", ".gguf")
        val detector = compatibleDetectorFile()
        val source = File.createTempFile("source", ".png")
        try {
            val config = SDConfig(
                mode = SDMode.ADETAILER,
                modelPath = model.absolutePath,
                prompt = "portrait",
                outputPath = File(model.parentFile, "out.png").absolutePath,
                initImage = source.absolutePath,
                width = 768,
                height = 512,
                adetailerResizeInput = true,
                adetailer = SdADetailerConfig(modelPath = detector.absolutePath)
            )
            val resized = requireNotNull(planSdLaunch(config, null, SdBinaryCapabilities.ALLOW_ALL).dglJob)
            assertTrue(resized.script.contains("size = [768, 512], axes = [1, 2])"))
            val plain = requireNotNull(
                planSdLaunch(config.copy(adetailerResizeInput = false), null, SdBinaryCapabilities.ALLOW_ALL).dglJob
            )
            assertFalse(plain.script.contains("size = [768, 512], axes"))
        } finally {
            model.delete(); detector.delete(); source.delete()
        }
    }

    @Test fun `unknown advanced ADetailer arguments are rejected for DGL`() {
        val model = File.createTempFile("sd-v1-5", ".gguf")
        val detector = compatibleDetectorFile()
        try {
            val error = assertThrows(SdADetailerConfigurationException::class.java) {
                planSdLaunch(
                    SDConfig(
                        modelPath = model.absolutePath,
                        prompt = "portrait",
                        outputPath = File(model.parentFile, "out.png").absolutePath,
                        adetailer = SdADetailerConfig(modelPath = detector.absolutePath, advancedArgs = "nms=0.5,scheduler=karras,ad_foo=1")
                    ),
                    null,
                    SdBinaryCapabilities.ALLOW_ALL
                )
            }
            assertEquals(SdADetailerConfigurationIssue.INVALID_ADVANCED_ARGUMENTS, error.issue)
            assertTrue(error.message.orEmpty().contains("ad_foo"))
        } finally {
            model.delete(); detector.delete()
        }
    }

    private fun compatibleDetectorFile(): File {
        val detector = File.createTempFile("detector", ".safetensors")
        val header = """{"__metadata__":{"yolov8.variant":"detect"},"model.0.conv.weight":{},"model.22.cv2.0.2.weight":{},"model.22.cv3.0.2.weight":{}}"""
        detector.outputStream().use { output ->
            output.write(
                ByteBuffer.allocate(Long.SIZE_BYTES)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putLong(header.toByteArray().size.toLong())
                    .array()
            )
            output.write(header.toByteArray())
            output.write(byteArrayOf(0, 0))
        }
        return detector
    }
}
